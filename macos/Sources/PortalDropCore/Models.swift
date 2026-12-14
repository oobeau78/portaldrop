import Foundation

public enum HandoffKind: String, Codable, Sendable, CaseIterable {
    case screenshot
    case photo
    case link
    case text
    case otp
    case ping
    case pong
}

public enum TransportChannel: String, Codable, Sendable {
    case localWifi = "LOCAL"
    case cloudRelay = "RELAY"
}

public struct PairingConfig: Codable, Sendable, Equatable {
    public var protocolVersion: Int
    public var pairId: String
    public var macId: String
    public var macName: String
    public var pairingKeyB64: String
    public var rtdbUrl: String
    public var firebaseApiKey: String
    public var pairedPhoneName: String?

    public init(
        protocolVersion: Int = 1,
        pairId: String = UUID().uuidString.lowercased(),
        macId: String = UUID().uuidString.lowercased(),
        macName: String = Host.current().localizedName ?? "My Mac",
        pairingKeyB64: String = CryptoBox.generateKeyB64(),
        rtdbUrl: String,
        firebaseApiKey: String,
        pairedPhoneName: String? = nil
    ) {
        self.protocolVersion = protocolVersion
        self.pairId = pairId
        self.macId = macId
        self.macName = macName
        self.pairingKeyB64 = pairingKeyB64
        self.rtdbUrl = rtdbUrl
        self.firebaseApiKey = firebaseApiKey
        self.pairedPhoneName = pairedPhoneName
    }

    public var keyData: Data? {
        Data(base64Encoded: pairingKeyB64)
    }

    public var pairHash: String {
        CryptoBox.sha256Prefix12(pairId)
    }
}

public struct WireEnvelope: Codable, Sendable, Equatable {
    public var protocolVersion: Int
    public var id: String
    public var kind: HandoffKind
    public var senderId: String
    public var createdAtMs: Int64
    public var nonceB64: String
    public var ciphertextB64: String
    public var mimeType: String?
    public var filename: String?

    public init(
        protocolVersion: Int = 1,
        id: String = UUID().uuidString.lowercased(),
        kind: HandoffKind,
        senderId: String,
        createdAtMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        nonceB64: String,
        ciphertextB64: String,
        mimeType: String? = nil,
        filename: String? = nil
    ) {
        self.protocolVersion = protocolVersion
        self.id = id
        self.kind = kind
        self.senderId = senderId
        self.createdAtMs = createdAtMs
        self.nonceB64 = nonceB64
        self.ciphertextB64 = ciphertextB64
        self.mimeType = mimeType
        self.filename = filename
    }
}

public struct HandoffItem: Identifiable, Codable, Sendable, Equatable {
    public let id: String
    public let kind: HandoffKind
    public let createdAt: Date
    public let channel: TransportChannel
    public let text: String?
    public let localFilePath: String?
    public let mimeType: String?
    public let filename: String?

    public init(
        id: String,
        kind: HandoffKind,
        createdAt: Date = Date(),
        channel: TransportChannel,
        text: String? = nil,
        localFilePath: String? = nil,
        mimeType: String? = nil,
        filename: String? = nil
    ) {
        self.id = id
        self.kind = kind
        self.createdAt = createdAt
        self.channel = channel
        self.text = text
        self.localFilePath = localFilePath
        self.mimeType = mimeType
        self.filename = filename
    }
}
