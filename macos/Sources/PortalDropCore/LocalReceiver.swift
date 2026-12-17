import Foundation
import Network

/// Advertises `_portaldrop._tcp.` via Bonjour and accepts AES-256-GCM encrypted
/// `POST /handoff` JSON envelopes directly over local Wi-Fi.
public final class LocalReceiver: @unchecked Sendable {
    public static let maxRequestBytes = 10_485_760 // 10 MB safety cap against LAN memory DoS

    private var listener: NWListener?
    private let queue = DispatchQueue(label: "com.portaloneagency.portaldrop.localreceiver")
    private let onEnvelope: @Sendable (WireEnvelope) -> Void

    public private(set) var listeningPort: UInt16?

    public init(onEnvelope: @escaping @Sendable (WireEnvelope) -> Void) {
        self.onEnvelope = onEnvelope
    }

    public func start(pairHash: String, macName: String) throws {
        stop()
        let params = NWParameters.tcp
        let listener = try NWListener(using: params)

        var txt = NWTXTRecord()
        txt["pairHash"] = pairHash
        txt["macName"] = macName
        txt["v"] = "1"
        listener.service = NWListener.Service(name: macName, type: "_portaldrop._tcp", txtRecord: txt)

        listener.stateUpdateHandler = { [weak self] state in
            if case .ready = state {
                self?.listeningPort = listener.port?.rawValue
            }
        }

        listener.newConnectionHandler = { [weak self] connection in
            self?.handleConnection(connection)
        }

        listener.start(queue: queue)
        self.listener = listener
    }

    public func stop() {
        listener?.cancel()
        listener = nil
        listeningPort = nil
    }

    private func handleConnection(_ connection: NWConnection) {
        connection.start(queue: queue)
        receiveHTTPRequest(on: connection, buffer: Data())
    }

    private func receiveHTTPRequest(on connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 1_048_576) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            var acc = buffer
            if let data { acc.append(data) }

            if acc.count > Self.maxRequestBytes || Self.exceedsContentLengthCap(acc) {
                Self.sendHTTPResponse(on: connection, status: "413 Payload Too Large", body: "{\"ok\":false}")
                return
            }

            if let parsedBody = Self.extractCompleteHTTPBody(from: acc) {
                self.processBody(parsedBody, connection: connection)
                return
            }

            if isComplete || error != nil {
                Self.sendHTTPResponse(on: connection, status: "400 Bad Request", body: "{\"ok\":false}")
                return
            }

            self.receiveHTTPRequest(on: connection, buffer: acc)
        }
    }

    private func processBody(_ body: Data, connection: NWConnection) {
        do {
            let envelope = try JSONDecoder().decode(WireEnvelope.self, from: body)
            onEnvelope(envelope)
            Self.sendHTTPResponse(on: connection, status: "200 OK", body: "{\"ok\":true}")
        } catch {
            Self.sendHTTPResponse(on: connection, status: "400 Bad Request", body: "{\"ok\":false}")
        }
    }

    private static func exceedsContentLengthCap(_ raw: Data) -> Bool {
        let separator = Data("\r\n\r\n".utf8)
        guard let headerEndRange = raw.range(of: separator) else {
            return raw.count > 16_384 // Header itself should never exceed 16 KB
        }
        let headerData = raw.subdata(in: 0..<headerEndRange.lowerBound)
        guard let headerString = String(data: headerData, encoding: .utf8) else { return true }
        for line in headerString.split(separator: "\r\n") {
            let parts = line.split(separator: ":", maxSplits: 1)
            if parts.count == 2 && parts[0].trimmingCharacters(in: .whitespaces).lowercased() == "content-length" {
                let len = Int(parts[1].trimmingCharacters(in: .whitespaces)) ?? 0
                if len < 0 || len > maxRequestBytes { return true }
            }
        }
        return false
    }

    public static func extractCompleteHTTPBody(from raw: Data) -> Data? {
        let separator = Data("\r\n\r\n".utf8)
        guard let headerEndRange = raw.range(of: separator) else { return nil }
        let headerData = raw.subdata(in: 0..<headerEndRange.lowerBound)
        guard let headerString = String(data: headerData, encoding: .utf8) else { return nil }

        var contentLength = 0
        for line in headerString.split(separator: "\r\n") {
            let parts = line.split(separator: ":", maxSplits: 1)
            if parts.count == 2 && parts[0].trimmingCharacters(in: .whitespaces).lowercased() == "content-length" {
                contentLength = Int(parts[1].trimmingCharacters(in: .whitespaces)) ?? 0
            }
        }

        guard contentLength > 0, contentLength <= maxRequestBytes else { return nil }
        let bodyStart = headerEndRange.upperBound
        let availableBodyCount = raw.count - bodyStart
        guard availableBodyCount >= contentLength else { return nil }
        return raw.subdata(in: bodyStart..<(bodyStart + contentLength))
    }

    private static func sendHTTPResponse(on connection: NWConnection, status: String, body: String) {
        let bodyData = Data(body.utf8)
        let response = "HTTP/1.1 \(status)\r\nContent-Type: application/json\r\nContent-Length: \(bodyData.count)\r\nConnection: close\r\n\r\n\(body)"
        connection.send(content: Data(response.utf8), completion: .contentProcessed { _ in
            connection.cancel()
        })
    }
}
