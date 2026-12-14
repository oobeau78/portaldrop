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

    public init(apiKey: String, urlSession: URLSession = .shared) {
        self.apiKey = apiKey
        self.urlSession = urlSession
    }

    public func validSession() async throws -> FirebaseAuthSession {
        if let session, session.expiresAt.timeIntervalSinceNow > 120 {
            return session
        }
        return try await signInAnonymously()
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
        let newSession = FirebaseAuthSession(
            idToken: decoded.idToken,
            refreshToken: decoded.refreshToken,
            localId: decoded.localId,
            expiresAt: Date().addingTimeInterval(ttl)
        )
        self.session = newSession
        return newSession
    }
}
