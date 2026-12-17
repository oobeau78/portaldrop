import Foundation

public struct FirebaseAuthSession: Codable, Sendable {
    public let idToken: String
    public let refreshToken: String
    public let localId: String
    public let expiresAt: Date
}

public actor FirebaseAuthClient {
    private let apiKey: String
    private var session: FirebaseAuthSession?
    private let urlSession: URLSession
    private let storageURL: URL?

    public init(apiKey: String, urlSession: URLSession = .shared, storageDirectoryURL: URL? = nil) {
        self.apiKey = apiKey
        self.urlSession = urlSession
        let base = storageDirectoryURL ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("PortalDrop", isDirectory: true)
        if let base {
            try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
            let hash = CryptoBox.sha256Prefix12(apiKey)
            let file = base.appendingPathComponent("auth-\(hash).json")
            self.storageURL = file
            if let data = try? Data(contentsOf: file),
               let loaded = try? JSONDecoder().decode(FirebaseAuthSession.self, from: data) {
                self.session = loaded
            }
        } else {
            self.storageURL = nil
        }
    }

    public func validSession(forceRefresh: Bool = false) async throws -> FirebaseAuthSession {
        if !forceRefresh, let session, session.expiresAt.timeIntervalSinceNow > 120 {
            return session
        }
        if let existingRefresh = session?.refreshToken, !existingRefresh.isEmpty {
            if let refreshed = try? await refreshSession(refreshToken: existingRefresh) {
                persist(refreshed)
                return refreshed
            }
        }
        let fresh = try await signInAnonymously()
        persist(fresh)
        return fresh
    }

    public func invalidateTokenOnly() {
        if let current = session, !current.refreshToken.isEmpty {
            // Force refresh on next validSession() while preserving refreshToken & anonymous UID
            let expired = FirebaseAuthSession(
                idToken: current.idToken,
                refreshToken: current.refreshToken,
                localId: current.localId,
                expiresAt: .distantPast
            )
            persist(expired)
        } else {
            self.session = nil
        }
    }

    public func invalidateSession() {
        invalidateTokenOnly()
    }

    private func persist(_ newSession: FirebaseAuthSession) {
        self.session = newSession
        guard let storageURL, let data = try? JSONEncoder().encode(newSession) else { return }
        try? data.write(to: storageURL, options: .atomic)
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: storageURL.path)
    }

    private func refreshSession(refreshToken: String) async throws -> FirebaseAuthSession {
        let url = URL(string: "https://securetoken.googleapis.com/v1/token?key=\(apiKey)")!
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var allowed = CharacterSet.urlQueryAllowed
        allowed.remove(charactersIn: "+&=")
        let encoded = refreshToken.addingPercentEncoding(withAllowedCharacters: allowed) ?? refreshToken
        req.httpBody = Data("grant_type=refresh_token&refresh_token=\(encoded)".utf8)

        let (data, response) = try await urlSession.data(for: req)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.userAuthenticationRequired)
        }

        struct RefreshResp: Decodable {
            let id_token: String
            let refresh_token: String
            let user_id: String
            let expires_in: String
        }
        let decoded = try JSONDecoder().decode(RefreshResp.self, from: data)
        let ttl = Double(decoded.expires_in) ?? 3600
        return FirebaseAuthSession(
            idToken: decoded.id_token,
            refreshToken: decoded.refresh_token,
            localId: decoded.user_id,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }

    private func signInAnonymously() async throws -> FirebaseAuthSession {
        let url = URL(string: "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=\(apiKey)")!
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = Data("{\"returnSecureToken\":true}".utf8)

        let (data, response) = try await urlSession.data(for: req)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.userAuthenticationRequired)
        }

        struct Resp: Decodable {
            let idToken: String
            let refreshToken: String
            let localId: String
            let expiresIn: String
        }
        let decoded = try JSONDecoder().decode(Resp.self, from: data)
        let ttl = Double(decoded.expiresIn) ?? 3600
        return FirebaseAuthSession(
            idToken: decoded.idToken,
            refreshToken: decoded.refreshToken,
            localId: decoded.localId,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }
}
