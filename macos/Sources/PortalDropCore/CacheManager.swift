import Foundation

public final class CacheManager: @unchecked Sendable {
    public let cacheDirectory: URL
    public let maxAgeSeconds: TimeInterval

    public init(cacheDirectory: URL? = nil, maxAgeSeconds: TimeInterval = 24 * 60 * 60) {
        let dir = cacheDirectory ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first!
            .appendingPathComponent("PortalDrop", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.cacheDirectory = dir
        self.maxAgeSeconds = maxAgeSeconds
    }

    public func saveImage(data: Data, id: String, mimeType: String?) throws -> URL {
        let ext: String
        switch mimeType?.lowercased() {
        case "image/jpeg", "image/jpg": ext = "jpg"
        case "image/webp": ext = "webp"
        default: ext = "png"
        }
        let target = cacheDirectory.appendingPathComponent("\(id).\(ext)")
        try data.write(to: target, options: .atomic)
        return target
    }

    @discardableResult
    public func pruneExpired(now: Date = Date(), preservingPaths: Set<String> = []) -> Int {
        let normalizedPreserved = Set(preservingPaths.map { URL(fileURLWithPath: $0).resolvingSymlinksInPath().path })
        guard let urls = try? FileManager.default.contentsOfDirectory(
            at: cacheDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey],
            options: .skipsHiddenFiles
        ) else {
            return 0
        }
        var removed = 0
        for url in urls {
            let resolvedPath = url.resolvingSymlinksInPath().path
            if normalizedPreserved.contains(resolvedPath) { continue }
            let modDate = (try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? now
            if now.timeIntervalSince(modDate) > maxAgeSeconds {
                try? FileManager.default.removeItem(at: url)
                removed += 1
            }
        }
        return removed
    }
}
