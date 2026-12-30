import Foundation
import Observation

/// Makes the Daily Mix, the weekly "New for you" and what plays when the queue ends.
@MainActor @Observable
final class Recommender {
    private struct Saved: Codable {
        struct List: Codable { var made: Date, taste: Taste, items: [Suggestion] }
        var daily: List?, fresh: List?
    }

    private let library: Library
    private let file: URL
    private var saved = Saved()
    @ObservationIgnored private var found: (made: Date, taste: Taste, pool: [TasteModel.Candidate])?
    @ObservationIgnored private var running: [String: Task<[Suggestion], Error>] = [:]

    init(library: Library, file: URL = .applicationSupportDirectory.appending(path: "suggestions.json")) {
        (self.library, self.file) = (library, file)
        // Only a cache: if it can't be read, new lists are made.
        if let data = try? Data(contentsOf: file) { saved = (try? JSONDecoder().decode(Saved.self, from: data)) ?? Saved() }
    }

    /// What's already there, without waiting.
    func ready(_ source: TrackSource) -> [Suggestion] {
        let items = (source == .daily ? saved.daily : source == .fresh ? saved.fresh : nil)?.items ?? []
        let model = library.model
        return items.filter { !model.isHidden($0.track) }
    }

    /// A new Daily Mix every day and a new "New for you" every week. Both are also remade when the listener edits their taste.
    @discardableResult
    func suggestions(for source: TrackSource) async throws -> [Suggestion] {
        let list = source == .daily ? saved.daily : saved.fresh
        let unit: Calendar.Component = source == .daily ? .day : .weekOfYear
        if let list, !list.items.isEmpty, Calendar.current.isDate(list.made, equalTo: .now, toGranularity: unit), Self.sameChoices(list.taste, library.taste) {
            return ready(source)
        }
        let id = source == .daily ? "daily" : "fresh"
        if let task = running[id] { return try await task.value }
        let task = Task {
            defer { running[id] = nil }
            let taste = library.taste
            let items = try await Gate.$isOptional.withValue(true) { source == .daily ? try await makeDaily() : try await makeFresh() }
            let list = Saved.List(made: .now, taste: taste, items: items)
            if source == .daily { saved.daily = list } else { saved.fresh = list }
            save()
            return items
        }
        running[id] = task
        do { return try await task.value } catch {
            // Offline, yesterday's list is better than none.
            let old = ready(source)
            if old.isEmpty { throw error }
            return old
        }
    }

    /// Another Daily Mix for today, with other songs than the one before. It uses what was already found, so it's quick.
    func refreshDaily() async throws {
        if let task = running["daily"] { _ = try await task.value }
        let model = library.model, old = Set((saved.daily?.items ?? []).map { TasteModel.song($0.track) }), salt = Int.random(in: 1...1_000_000)
        let pool = try await candidates(model) + model.seeds(30).map { .init(track: $0, hits: 1, reason: "One of your favourites") }
        var items = model.pick(30, from: pool, known: library.taste.balance.known, avoiding: old, salt: salt)
        // Too little left: some of the old songs in another order are better than a short list.
        if items.count < 20 { items += model.pick(30 - items.count, from: pool, known: library.taste.balance.known, avoiding: Set(items.map { TasteModel.song($0.track) }), salt: salt) }
        guard !items.isEmpty else { return }
        saved.daily = .init(made: .now, taste: library.taste, items: items)
        save()
    }

    /// Two favourite artists, others every day, and the language: "Anuv Jain soft acoustic songs|KK soft acoustic songs|Hindi soft acoustic songs"
    nonisolated static func mood(_ name: String, artists: [String], language: String?, on date: Date = .now) -> TrackSource {
        let words = moods[name] ?? "songs", day = Calendar.current.ordinality(of: .day, in: .era, for: date) ?? 0
        // The two mixes start at different places, so they don't share their artists.
        let start = day * 2 + (name == "Fast Lane" ? artists.count / 2 : 0)
        let two = artists.count < 2 ? artists : (0..<2).map { artists[(start + $0) % artists.count] }
        return .search(name: name, query: (two + [language ?? ""]).map { ($0 + " " + words).trimmingCharacters(in: .whitespaces) }.joined(separator: "|"), songsOnly: true)
    }
    nonisolated static let moods = ["Slow Morning": "soft acoustic songs", "Fast Lane": "high energy songs"]

    private static func sameChoices(_ a: Taste, _ b: Taste) -> Bool {
        (a.languages, a.artists, a.themes, a.balance.rawValue) == (b.languages, b.artists, b.themes, b.balance.rawValue) && a.forgotten == b.forgotten
    }

    private func makeDaily() async throws -> [Suggestion] {
        let model = library.model
        var pool = try await candidates(model)
        pool += model.seeds(30).map { .init(track: $0, hits: 1, reason: "One of your favourites") }
        return model.pick(30, from: pool, known: library.taste.balance.known)
    }

    private func makeFresh() async throws -> [Suggestion] {
        let model = library.model
        let known = Set((library.liked + library.history + library.playlists.flatMap(\.tracks)).map(TasteModel.song) + ready(.daily).map { TasteModel.song($0.track) })
        return model.pick(25, from: try await candidates(model), known: 3, avoiding: known)
    }

    /// What plays after `track` when the queue ends: close to that song, but chosen by taste.
    func continuation(of track: Track, avoiding queue: [Track]) async -> [Track] {
        let mix = (try? await YouTubeAPI.mix(for: track.id)) ?? []
        guard !track.isSpoken, track.duration < TitleCleaner.longTrack else {
            let known = Set(queue.map(\.id))
            return library.visible(mix).filter { !known.contains($0.id) }
        }
        let pool = mix.map { TasteModel.Candidate(track: $0, hits: 3, reason: "") } + ready(.daily).map { .init(track: $0.track, hits: 1, reason: "") }
        return library.model.pick(15, from: pool, known: library.taste.balance.known, avoiding: Set((queue + [track]).map(TasteModel.song))).map(\.track)
    }

    /// Songs from YouTube's mixes for several favourites. One that turns up in more than one is probably a good match.
    private func candidates(_ model: TasteModel) async throws -> [TasteModel.Candidate] {
        let taste = library.taste
        // Both lists come from one search round.
        if let found, found.made.timeIntervalSinceNow > -6 * 3600, Self.sameChoices(found.taste, taste) { return found.pool }
        var pool: [String: TasteModel.Candidate] = [:], failure: Error?
        func add(_ tracks: [Track], hits: Double, reason: String) {
            var once: Set<String> = []
            for track in tracks where once.insert(TasteModel.song(track)).inserted {
                pool[TasteModel.song(track), default: .init(track: track, hits: 0, reason: reason)].hits += hits
            }
        }
        // About a dozen requests a day in all. More makes YouTube refuse.
        var seeds = model.seeds(5)
        let covered = Set(seeds.map { Taste.key($0.leadArtist) }), day = Calendar.current.ordinality(of: .day, in: .era, for: .now) ?? 0
        func turn<T>(_ items: [T], _ count: Int) -> [T] { items.isEmpty ? [] : (0..<min(count, items.count)).map { items[(day * count + $0) % items.count] } }
        // Few favourites yet: start from the artists that were picked, different ones each day.
        let picked = turn((taste.artists + model.artists.prefix(20).map(\.name).filter { !taste.artists.contains($0) }).filter { !covered.contains(Taste.key($0)) }, max(1, 5 - seeds.count))
        let languages = taste.languages.sorted(), themes = turn(taste.themes.filter { $0 != "Podcasts" }, 2)
        var searches = themes.enumerated().map { i, theme in
            (query: (languages.isEmpty ? "" : languages[(day + i) % languages.count] + " ") + theme + " songs", reason: "From your \(theme) theme")
        }
        if searches.isEmpty { searches = [(query: (taste.language().map { $0 + " " } ?? "") + "hit songs", reason: "Popular right now")] }

        for (artist, result) in zip(picked, await Self.fetch(picked.map { artist in { try await YouTubeAPI.search(artist + " songs", length: .under4Minutes) } })) {
            switch result {
            case .success(let tracks):
                let own = tracks.filter { Taste.key($0.leadArtist) == Taste.key(artist) }
                add(Array(own.prefix(12)), hits: 1, reason: "Because you like \(artist)")
                if seeds.count < 5, let first = own.first { seeds.append(first) }
            case .failure(let error): failure = error
            }
        }
        for (seed, result) in zip(seeds, await Self.fetch(seeds.map { seed in { try await YouTubeAPI.mix(for: seed.id) } })) {
            switch result {
            case .success(let tracks): add(tracks, hits: 1, reason: "Goes well with \(seed.name)")
            case .failure(let error): failure = error
            }
        }
        for (search, result) in zip(searches, await Self.fetch(searches.map { search in { try await YouTubeAPI.search(search.query, length: .from4To20Minutes) } })) {
            if case .success(let tracks) = result { add(Array(tracks.prefix(20)), hits: 0.6, reason: search.reason) }
            if case .failure(let error) = result { failure = error }
        }
        if pool.isEmpty { throw failure ?? URLError(.cannotLoadFromNetwork) }
        // A half-finished round isn't worth keeping.
        if failure == nil { found = (.now, taste, Array(pool.values)) }
        return Array(pool.values)
    }

    /// Runs the downloads side by side. The results come back in the same order.
    /// Not a task group of (item, result) pairs: in optimised builds the compiler (Xcode 27.3) damages those pairs and the app crashes.
    nonisolated static func fetch(_ loads: [@Sendable () async throws -> [Track]]) async -> [Result<[Track], Error>] {
        let tasks = loads.map { load in Task { try await load() } }
        var results: [Result<[Track], Error>] = []
        for task in tasks { results.append(await task.result) }
        return results
    }

    private func save() {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? JSONEncoder().encode(saved).write(to: file, options: .atomic)
    }
}
