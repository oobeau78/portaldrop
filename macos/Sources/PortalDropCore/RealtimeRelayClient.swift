import Foundation

/// Parses Firebase RTDB Server-Sent Events (`put` / `patch`) and relays encrypted envelopes
/// using native `URLSession` with zero third-party SDK dependencies.
public enum RTDBEventParser {
    public static func parseEnvelopes(eventType: String, jsonData: Data) -> [WireEnvelope] {
        guard eventType == "put" || eventType == "patch" else { return [] }
        guard let root = try? JSONSerialization.jsonObject(with: jsonData) as? [String: Any],
              let path = root["path"] as? String else {
            return []
        }
        guard let dataObj = root["data"], !(dataObj is NSNull) else {
            return []
        }

        let decoder = JSONDecoder()
        if path == "/" {
            // Map of msgId -> WireEnvelope
            guard let dict = dataObj as? [String: Any] else { return [] }
            var results: [WireEnvelope] = []
            for (_, value) in dict {
                if let serialized = try? JSONSerialization.data(withJSONObject: value),
                   let env = try? decoder.decode(WireEnvelope.self, from: serialized) {
                    results.append(env)
                }
            }
            return results.sorted { $0.createdAtMs < $1.createdAtMs }
        } else {
            // Single message written to /{msgId}
            if let serialized = try? JSONSerialization.data(withJSONObject: dataObj),
               let env = try? decoder.decode(WireEnvelope.self, from: serialized) {
                return [env]
            }
            return []
        }
    }

    public static func isStale(createdAtMs: Int64, nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000), maxAgeMs: Int64 = 600_000) -> Bool {
        (nowMs - createdAtMs) > maxAgeMs
    }
}

public actor RealtimeRelayClient {
    private let config: PairingConfig
    private let authClient: FirebaseAuthClient
    private let urlSession: URLSession
    private var streamTask: Task<Void, Never>?

    public init(config: PairingConfig, urlSession: URLSession = .shared) {
        self.config = config
        self.authClient = FirebaseAuthClient(apiKey: config.firebaseApiKey, urlSession: urlSession)
        self.urlSession = urlSession
    }

    public func registerMembership() async throws {
        let session = try await authClient.validSession()
        let base = config.rtdbUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let url = URL(string: "\(base)/pairs/\(config.pairId)/members/\(session.localId).json?auth=\(session.idToken)")!
        var req = URLRequest(url: url)
        req.httpMethod = "PUT"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = Data("true".utf8)
        let (_, resp) = try await urlSession.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
    }

    public func startListening(
        onStatusChange: @escaping @Sendable (Bool) -> Void,
        onEnvelope: @escaping @Sendable (WireEnvelope) -> Void
    ) {
        stopListening()
        streamTask = Task {
            while !Task.isCancelled {
                do {
                    try await registerMembership()
                    let session = try await authClient.validSession()
                    let base = config.rtdbUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    let url = URL(string: "\(base)/pairs/\(config.pairId)/inbox/mac.json?auth=\(session.idToken)")!
                    var req = URLRequest(url: url)
                    req.setValue("text/event-stream", forHTTPHeaderField: "Accept")
                    req.timeoutInterval = 300

                    let (bytes, response) = try await urlSession.bytes(for: req)
                    guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
                        onStatusChange(false)
                        try await Task.sleep(for: .seconds(5))
                        continue
                    }

                    onStatusChange(true)
                    var currentEvent = ""
                    for try await line in bytes.lines {
                        if Task.isCancelled { break }
                        if line.hasPrefix("event:") {
                            currentEvent = line.dropFirst(6).trimmingCharacters(in: .whitespaces)
                        } else if line.hasPrefix("data:") {
                            let payloadStr = line.dropFirst(5).trimmingCharacters(in: .whitespaces)
                            if let data = payloadStr.data(using: .utf8) {
                                let envelopes = RTDBEventParser.parseEnvelopes(eventType: currentEvent, jsonData: data)
                                for env in envelopes {
                                    if !RTDBEventParser.isStale(createdAtMs: env.createdAtMs) {
                                        onEnvelope(env)
                                    }
                                    await deleteMacInboxMessage(id: env.id)
                                }
                            }
                        }
                    }
                } catch {
                    onStatusChange(false)
                    try? await Task.sleep(for: .seconds(5))
                }
            }
        }
    }

    public func stopListening() {
        streamTask?.cancel()
        streamTask = nil
    }

    public func deleteMacInboxMessage(id: String) async {
        guard let session = try? await authClient.validSession() else { return }
        let base = config.rtdbUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/pairs/\(config.pairId)/inbox/mac/\(id).json?auth=\(session.idToken)") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "DELETE"
        _ = try? await urlSession.data(for: req)
    }

    public func sendToAndroid(kind: HandoffKind, plaintext: Data) async throws {
        guard let key = config.keyData else { throw CryptoBoxError.invalidKeyLength }
        let encrypted = try CryptoBox.encrypt(plaintext: plaintext, key: key)
        let envelope = WireEnvelope(
            kind: kind,
            senderId: config.macId,
            nonceB64: encrypted.nonceB64,
            ciphertextB64: encrypted.ciphertextB64
        )
        try await registerMembership()
        let session = try await authClient.validSession()
        let base = config.rtdbUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let url = URL(string: "\(base)/pairs/\(config.pairId)/inbox/android/\(envelope.id).json?auth=\(session.idToken)")!
        var req = URLRequest(url: url)
        req.httpMethod = "PUT"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONEncoder().encode(envelope)

        let (_, resp) = try await urlSession.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
    }
}
