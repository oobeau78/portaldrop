import Foundation

public enum ConnectionStatus: String, Sendable, Equatable {
    case unpaired = "Not Paired"
    case localReady = "Local Wi-Fi"
    case cloudRelay = "Cloud Relay"
    case offline = "Waiting"
}

@MainActor
public final class HandoffCoordinator: ObservableObject {
    @Published public private(set) var config: PairingConfig?
    @Published public private(set) var connectionStatus: ConnectionStatus = .unpaired
    @Published public private(set) var recentItems: [HandoffItem] = []
    @Published public var autoCopyToClipboard: Bool = true
    @Published public var hudDurationSeconds: Double = 6.0

    public var onItemArrived: ((HandoffItem) -> Void)?

    private let pairingStore: PairingStore
    private let cacheManager: CacheManager
    private var localReceiver: LocalReceiver?
    private var relayClient: RealtimeRelayClient?
    private var seenMessageIDs: Set<String> = []
    private var seenMessageOrder: [String] = []
    private let defaultRtdbUrl: String
    private let defaultFirebaseApiKey: String

    public init(
        pairingStore: PairingStore = PairingStore(),
        cacheManager: CacheManager = CacheManager(),
        defaultRtdbUrl: String = "https://portaldrop-relay-default-rtdb.firebaseio.com",
        defaultFirebaseApiKey: String = "AIzaSyAtDabKgUfaW3ux8QruQSvmAlaxqAd0Dvk"
    ) {
        self.pairingStore = pairingStore
        self.cacheManager = cacheManager
        self.defaultRtdbUrl = defaultRtdbUrl
        self.defaultFirebaseApiKey = defaultFirebaseApiKey

        if let existing = pairingStore.load() {
            self.config = existing
            startServices(with: existing)
        } else {
            let fresh = PairingConfig(rtdbUrl: defaultRtdbUrl, firebaseApiKey: defaultFirebaseApiKey)
            try? pairingStore.save(fresh)
            self.config = fresh
            startServices(with: fresh)
        }
        cacheManager.pruneExpired()
    }

    public func regeneratePairing() {
        let fresh = PairingConfig(rtdbUrl: defaultRtdbUrl, firebaseApiKey: defaultFirebaseApiKey)
        try? pairingStore.save(fresh)
        self.config = fresh
        self.seenMessageIDs.removeAll()
        self.seenMessageOrder.removeAll()
        startServices(with: fresh)
    }

    public func unpair() {
        localReceiver?.stop()
        if let relayClient {
            Task { await relayClient.stopListening() }
        }
        pairingStore.clear()
        config = nil
        connectionStatus = .unpaired
    }

    public func startServices(with cfg: PairingConfig) {
        localReceiver?.stop()
        if let relayClient {
            Task { await relayClient.stopListening() }
        }

        let receiver = LocalReceiver { [weak self] envelope in
            Task { @MainActor [weak self] in
                self?.handleIncoming(envelope: envelope, channel: .localWifi)
            }
        }
        try? receiver.start(pairHash: cfg.pairHash, macName: cfg.macName)
        self.localReceiver = receiver
        self.connectionStatus = .localReady

        let relay = RealtimeRelayClient(config: cfg)
        self.relayClient = relay
        Task { [weak self] in
            await relay.startListening(
                onStatusChange: { [weak self] connected in
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        if connected && self.connectionStatus != .localReady {
                            self.connectionStatus = .cloudRelay
                        }
                    }
                },
                onEnvelope: { [weak self] envelope in
                    Task { @MainActor [weak self] in
                        self?.handleIncoming(envelope: envelope, channel: .cloudRelay)
                    }
                }
            )
        }
    }

    @discardableResult
    public func handleIncoming(envelope: WireEnvelope, channel: TransportChannel) -> HandoffItem? {
        guard !seenMessageIDs.contains(envelope.id) else { return nil }
        seenMessageIDs.insert(envelope.id)
        seenMessageOrder.append(envelope.id)
        if seenMessageOrder.count > 200 {
            let oldest = seenMessageOrder.removeFirst()
            seenMessageIDs.remove(oldest)
        }

        guard let cfg = config, let key = cfg.keyData else { return nil }
        guard let plaintext = try? CryptoBox.decrypt(
            nonceB64: envelope.nonceB64,
            ciphertextB64: envelope.ciphertextB64,
            key: key
        ) else {
            return nil
        }

        if envelope.kind == .ping {
            if let phoneName = String(data: plaintext, encoding: .utf8), !phoneName.isEmpty {
                var updated = cfg
                updated.pairedPhoneName = phoneName
                self.config = updated
                try? pairingStore.save(updated)
            }
            connectionStatus = (channel == .localWifi) ? .localReady : .cloudRelay
            return nil
        }

        let item: HandoffItem
        switch envelope.kind {
        case .screenshot, .photo:
            guard let fileURL = try? cacheManager.saveImage(data: plaintext, id: envelope.id, mimeType: envelope.mimeType) else {
                return nil
            }
            item = HandoffItem(
                id: envelope.id,
                kind: envelope.kind,
                channel: channel,
                localFilePath: fileURL.path,
                mimeType: envelope.mimeType,
                filename: envelope.filename ?? fileURL.lastPathComponent
            )
            if autoCopyToClipboard {
                ClipboardService.copyImage(fileURL: fileURL)
            }
        case .link, .text, .otp:
            let text = String(data: plaintext, encoding: .utf8) ?? ""
            item = HandoffItem(
                id: envelope.id,
                kind: envelope.kind,
                channel: channel,
                text: text
            )
            if autoCopyToClipboard && !text.isEmpty {
                ClipboardService.copyText(text)
            }
        case .ping, .pong:
            return nil
        }

        connectionStatus = (channel == .localWifi) ? .localReady : .cloudRelay
        recentItems.insert(item, at: 0)
        if recentItems.count > 15 {
            recentItems = Array(recentItems.prefix(15))
        }
        let activePaths = Set(recentItems.compactMap(\.localFilePath))
        cacheManager.pruneExpired(preservingPaths: activePaths)
        onItemArrived?(item)
        return item
    }

    public func sendClipboardToPhone() async throws -> String {
        guard let text = ClipboardService.readCurrentText(), !text.isEmpty else {
            throw NSError(domain: "PortalDrop", code: 1, userInfo: [NSLocalizedDescriptionKey: "Mac clipboard has no text or link."])
        }
        guard let relayClient else {
            throw NSError(domain: "PortalDrop", code: 2, userInfo: [NSLocalizedDescriptionKey: "Not paired yet."])
        }
        let kind: HandoffKind = (text.hasPrefix("http://") || text.hasPrefix("https://")) ? .link : .text
        try await relayClient.sendToAndroid(kind: kind, plaintext: Data(text.utf8))
        return text
    }

    public func removeItem(_ item: HandoffItem) {
        recentItems.removeAll { $0.id == item.id }
    }
}
