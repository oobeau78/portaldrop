import Foundation

public struct UpdateInfo: Equatable, Sendable {
    public let version: String
    public let downloadURL: URL
    public let releaseURL: URL

    public init(version: String, downloadURL: URL, releaseURL: URL) {
        self.version = version
        self.downloadURL = downloadURL
        self.releaseURL = releaseURL
    }
}

@MainActor
public final class UpdateChecker: ObservableObject {
    public static let latestReleaseAPI = URL(string: "https://api.github.com/repos/oobeau78/portaldrop/releases/latest")!
    public static let fallbackDownloadURL = URL(string: "https://github.com/oobeau78/portaldrop/releases/latest/download/PortalDrop-macOS.dmg")!
    public static let fallbackReleaseURL = URL(string: "https://github.com/oobeau78/portaldrop/releases/latest")!

    @Published public private(set) var availableUpdate: UpdateInfo?
    public let currentVersion: String

    private var timer: Timer?
    private let session: URLSession

    public init(
        currentVersion: String = (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "1.0.0",
        session: URLSession = .shared
    ) {
        self.currentVersion = currentVersion
        self.session = session
    }

    public func startPeriodicChecks(intervalSeconds: TimeInterval = 24 * 60 * 60) {
        timer?.invalidate()
        // Slight delay so app launch stays snappy
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(3))
            await self?.checkForUpdates()
        }
        timer = Timer.scheduledTimer(withTimeInterval: intervalSeconds, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                await self?.checkForUpdates()
            }
        }
    }

    public func stop() {
        timer?.invalidate()
        timer = nil
    }

    public func checkForUpdates() async {
        var req = URLRequest(url: Self.latestReleaseAPI)
        req.timeoutInterval = 10
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("PortalDrop-macOS/\(currentVersion)", forHTTPHeaderField: "User-Agent")

        do {
            let (data, response) = try await session.data(for: req)
            guard let http = response as? HTTPURLResponse, http.statusCode == 200 else { return }
            guard let info = Self.parseReleaseJSON(data, currentVersion: currentVersion) else { return }
            self.availableUpdate = info
        } catch {
            // Silent failure: update checks should never interrupt the user
        }
    }

    public static func parseReleaseJSON(_ data: Data, currentVersion: String) -> UpdateInfo? {
        struct Asset: Decodable {
            let name: String
            let browser_download_url: String
        }
        struct Release: Decodable {
            let tag_name: String
            let html_url: String?
            let assets: [Asset]?
        }

        guard let release = try? JSONDecoder().decode(Release.self, from: data) else { return nil }
        let latest = normalizeVersion(release.tag_name)
        guard isNewer(latest: latest, than: currentVersion) else { return nil }

        let dmgURL = release.assets?
            .first(where: { $0.name.lowercased().hasSuffix(".dmg") })
            .flatMap { URL(string: $0.browser_download_url) }
            ?? fallbackDownloadURL
        let releaseURL = release.html_url.flatMap(URL.init(string:)) ?? fallbackReleaseURL

        return UpdateInfo(version: latest, downloadURL: dmgURL, releaseURL: releaseURL)
    }

    public static func normalizeVersion(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("v") || trimmed.hasPrefix("V") {
            return String(trimmed.dropFirst())
        }
        return trimmed
    }

    public static func isNewer(latest: String, than current: String) -> Bool {
        let lParts = parseNumericComponents(latest)
        let cParts = parseNumericComponents(current)
        let count = max(lParts.count, cParts.count)
        for i in 0..<count {
            let l = i < lParts.count ? lParts[i] : 0
            let c = i < cParts.count ? cParts[i] : 0
            if l != c { return l > c }
        }
        return false
    }

    private static func parseNumericComponents(_ version: String) -> [Int] {
        let base = normalizeVersion(version).split(separator: "-", maxSplits: 1).first.map(String.init) ?? ""
        return base.split(separator: ".").compactMap { Int($0) }
    }
}
