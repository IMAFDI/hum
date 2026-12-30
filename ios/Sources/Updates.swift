import Foundation
import Observation

/// Looks for a newer Hum on GitHub, once a day. iOS doesn't let an app install its own update, so this only tells.
@MainActor @Observable
final class Updates {
    struct Release: Codable, Equatable {
        let tag: String, page: URL
        enum CodingKeys: String, CodingKey { case tag = "tag_name", page = "html_url" }
        var version: String { tag.hasPrefix("v") ? String(tag.dropFirst()) : tag }
    }

    static let current = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    private let store: UserDefaults
    private var found: Release? { didSet { store.set(try? JSONEncoder().encode(found), forKey: "updateFound") } }
    private var dismissed: String? { didSet { store.set(dismissed, forKey: "updateDismissed") } }
    var isOn: Bool { didSet { store.set(!isOn, forKey: "updatesOff"); if isOn { Task { await check() } } } }

    /// The release to tell about, if any.
    var available: Release? {
        guard isOn, let found, found.version != dismissed, Self.isNewer(found.version, than: Self.current) else { return nil }
        return found
    }

    init(store: UserDefaults = .standard) {
        self.store = store
        found = store.data(forKey: "updateFound").flatMap { try? JSONDecoder().decode(Release.self, from: $0) }
        dismissed = store.string(forKey: "updateDismissed")
        isOn = !store.bool(forKey: "updatesOff")
    }

    func dismiss() { dismissed = found?.version }

    func check() async {
        let last = store.object(forKey: "updateChecked") as? Date ?? .distantPast
        guard isOn, last.timeIntervalSinceNow < -20 * 3600,
              let (data, response) = try? await URLSession.shared.data(from: URL(string: "https://api.github.com/repos/IMAFDI/hum/releases/latest")!),
              (response as? HTTPURLResponse)?.statusCode == 200, let release = try? JSONDecoder().decode(Release.self, from: data) else { return }
        store.set(Date.now, forKey: "updateChecked")
        found = release
    }

    nonisolated static func isNewer(_ a: String, than b: String) -> Bool { a.compare(b, options: .numeric) == .orderedDescending }
}
