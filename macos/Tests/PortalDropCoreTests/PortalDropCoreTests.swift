import Foundation
import Testing
@testable import PortalDropCore

@Suite("PortalDropCore Tests")
struct PortalDropCoreTests {

    @Test("Decrypts shared cross-platform AES-256-GCM test vector")
    func sharedTestVector() throws {
        let key = try #require(Data(base64Encoded: "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI="))
        let decrypted = try CryptoBox.decrypt(
            nonceB64: "AQIDBAUGBwgJCgsM",
            ciphertextB64: "gcIUdXxD4LL5eObS4lQGqBC9wmGzpg==",
            key: key
        )
        #expect(String(data: decrypted, encoding: .utf8) == "482910")
    }

    @Test("Round-trip encrypt/decrypt and tamper rejection")
    func roundTripAndTamper() throws {
        let key = try #require(Data(base64Encoded: CryptoBox.generateKeyB64()))
        let samplePNG = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03])
        let blob = try CryptoBox.encrypt(plaintext: samplePNG, key: key)
        let opened = try CryptoBox.decrypt(nonceB64: blob.nonceB64, ciphertextB64: blob.ciphertextB64, key: key)
        #expect(opened == samplePNG)

        let wrongKey = Data(repeating: 0x11, count: 32)
        #expect(throws: CryptoBoxError.authenticationFailed) {
            _ = try CryptoBox.decrypt(nonceB64: blob.nonceB64, ciphertextB64: blob.ciphertextB64, key: wrongKey)
        }
    }

    @Test("HTTP body extractor parses complete POST envelope")
    func httpBodyExtractor() {
        let body = "{\"ok\":true}"
        let raw = Data("POST /handoff HTTP/1.1\r\nHost: localhost\r\nContent-Length: \(body.utf8.count)\r\n\r\n\(body)".utf8)
        let extracted = LocalReceiver.extractCompleteHTTPBody(from: raw)
        #expect(extracted == Data(body.utf8))
    }

    @Test("RTDB SSE parser extracts put/patch envelopes and detects stale messages")
    func rtdbEventParser() {
        let json = """
        {
          "path": "/",
          "data": {
            "m1": {
              "protocolVersion": 1,
              "id": "m1",
              "kind": "otp",
              "senderId": "android-1",
              "createdAtMs": 1700000000000,
              "nonceB64": "AQIDBAUGBwgJCgsM",
              "ciphertextB64": "gcIUdXxD4LL5eObS4lQGqBC9wmGzpg=="
            }
          }
        }
        """
        let parsed = RTDBEventParser.parseEnvelopes(eventType: "put", jsonData: Data(json.utf8))
        #expect(parsed.count == 1)
        #expect(parsed.first?.id == "m1")
        #expect(RTDBEventParser.isStale(createdAtMs: 1_000, nowMs: 700_000) == true)
        #expect(RTDBEventParser.isStale(createdAtMs: 650_000, nowMs: 700_000) == false)
        #expect(RTDBEventParser.shouldReconnect(eventType: "auth_revoked") == true)
        #expect(RTDBEventParser.shouldReconnect(eventType: "cancel") == true)
        #expect(RTDBEventParser.shouldReconnect(eventType: "put") == false)
        #expect(RTDBEventParser.shouldReconnect(eventType: "patch") == false)
        #expect(RTDBEventParser.shouldReconnect(eventType: "keep-alive") == false)
    }

    @Test("CacheManager prunes files older than 24h while preserving active files")
    func cachePruning() throws {
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("pd-test-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let mgr = CacheManager(cacheDirectory: tempDir, maxAgeSeconds: 3600)
        let oldURL = try mgr.saveImage(data: Data([1, 2, 3]), id: "old", mimeType: "image/png")
        let keptURL = try mgr.saveImage(data: Data([4, 5, 6]), id: "kept", mimeType: "image/png")

        let twoHoursAgo = Date().addingTimeInterval(-7200)
        try FileManager.default.setAttributes([.modificationDate: twoHoursAgo], ofItemAtPath: oldURL.path)
        try FileManager.default.setAttributes([.modificationDate: twoHoursAgo], ofItemAtPath: keptURL.path)

        let removed = mgr.pruneExpired(preservingPaths: [keptURL.path])
        #expect(removed == 1)
        #expect(!FileManager.default.fileExists(atPath: oldURL.path))
        #expect(FileManager.default.fileExists(atPath: keptURL.path))
    }

    @Test("Coordinator deduplicates identical message IDs across local and relay paths")
    @MainActor
    func coordinatorDeduplication() throws {
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("pd-coord-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = PairingStore(directoryURL: tempDir)
        let cfg = PairingConfig(
            pairId: "pair-1",
            macId: "mac-1",
            macName: "Home Mac",
            pairingKeyB64: "QkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=",
            rtdbUrl: "https://example.firebaseio.com",
            firebaseApiKey: "fake"
        )
        try store.save(cfg)

        let coord = HandoffCoordinator(pairingStore: store, cacheManager: CacheManager(cacheDirectory: tempDir))
        coord.autoCopyToClipboard = false

        let env = WireEnvelope(
            id: "dup-1",
            kind: .otp,
            senderId: "android-1",
            nonceB64: "AQIDBAUGBwgJCgsM",
            ciphertextB64: "gcIUdXxD4LL5eObS4lQGqBC9wmGzpg=="
        )
        let first = coord.handleIncoming(envelope: env, channel: .localWifi)
        let second = coord.handleIncoming(envelope: env, channel: .cloudRelay)
        #expect(first?.text == "482910")
        #expect(second == nil)
        #expect(coord.recentItems.count == 1)
    }
}
