import Foundation
import Observation

/// A song in the results, with its live, slowed, lyric… uploads behind it.
struct SongGroup: Identifiable, Equatable {
    var main: Track, others: [Track] = []
    var id: String { main.id }

    /// Uploads of the same song become one entry, at the place of the first. The plain version stands for the rest.
    static func make(from tracks: [Track]) -> [SongGroup] {
        var groups: [SongGroup] = [], places: [String: [Int]] = [:]
        for track in tracks {
            let song = TasteModel.song(track)
            if !song.isEmpty, !track.isSpoken, track.tag != "Mix", track.duration < TitleCleaner.longTrack,
               let i = places[song]?.first(where: { isSameSong(groups[$0].main, track) }) {
                if groups[i].main.tag != nil, track.tag == nil { groups[i].others.insert(groups[i].main, at: 0); groups[i].main = track } else { groups[i].others.append(track) }
            } else {
                places[song, default: []].append(groups.count)
                groups.append(SongGroup(main: track))
            }
        }
        return groups
    }

    /// Two known artists can have songs of the same name. A label or a tagged upload doesn't say who sings.
    private static func isSameSong(_ a: Track, _ b: Track) -> Bool {
        func matches(_ x: Track, _ y: Track) -> Bool { Taste.key(x.by).contains(Taste.key(y.leadArtist)) }
        return a.tag != nil || b.tag != nil || TitleCleaner.isLabel(a.by) || TitleCleaner.isLabel(b.by) || matches(a, b) || matches(b, a)
    }
}

/// A playlist found on YouTube, not saved yet.
struct OnlinePlaylist: Hashable, Identifiable, Sendable {
    let id: String, name: String, by: String, count: Int
    /// Its first video, for the picture.
    let cover: Track?
    var note: String { [count > 0 ? "\(count) songs" : nil, by.isEmpty ? nil : by].compactMap(\.self).joined(separator: ", ") }
}

/// What a search has found so far. The next page comes when the listener gets near the end.
@MainActor @Observable
final class SearchSession {
    private(set) var term = ""
    private(set) var groups: [SongGroup] = []
    private(set) var artist: String?
    private(set) var artists: [String] = []
    private(set) var playlists: [OnlinePlaylist] = []
    private(set) var isLoading = false
    private(set) var error: String?
    private var tracks: [Track] = [] { didSet { groups = SongGroup.make(from: tracks) } }
    private var next: String?
    /// Also tells the end of the list that a page has arrived, even one without new songs.
    private(set) var pages = 0
    private var isGettingMore = false
    /// YouTube refuses apps that ask for too much. This many pages are about 200 results.
    private static let mostPages = 10
    var hasMore: Bool { next != nil && pages < Self.mostPages && !groups.isEmpty }

    func start(_ new: String) async {
        (term, tracks, artist, artists, playlists, next, pages, error, isLoading) = (new, [], nil, [], [], nil, 0, nil, true)
        guard !new.isEmpty else { isLoading = false; return }
        do {
            let page = try await YouTubeAPI.searchPage(new)
            guard term == new else { return }
            (tracks, next, pages, isLoading) = (page.tracks, page.next, 1, false)
        } catch {
            if term == new { (self.error, isLoading) = (error.localizedDescription, false) }
            return
        }
        // Nobody waits for these: the songs are there already.
        await Gate.$isOptional.withValue(true) {
            async let channels = try? YouTubeAPI.channels(new), lists = try? YouTubeAPI.playlists(new)
            let (found, all) = await (channels ?? [], lists ?? [])
            guard term == new else { return }
            await Catalog.shared.remember(found)
            (artist, artists) = Self.artists(for: new, in: found)
            playlists = all
        }
    }

    func more() async {
        guard hasMore, !isLoading, !isGettingMore, let token = next else { return }
        isGettingMore = true
        defer { isGettingMore = false }
        let current = term
        guard let page = try? await YouTubeAPI.more(token), term == current else { if term == current { next = nil }; return }
        let known = Set(tracks.map(\.id))
        (next, pages) = (page.next, pages + 1)
        tracks += page.tracks.filter { !known.contains($0.id) }
    }

    /// The artist the search is about, if it is about one, and others worth showing.
    nonisolated static func artists(for term: String, in channels: [YouTubeAPI.Channel]) -> (String?, [String]) {
        let key = Taste.key(term)
        func fits(_ name: String) -> Bool { let name = Taste.key(name); return name.count > 2 && key.count > 2 && (key.hasPrefix(name) || name.hasPrefix(key)) }
        // Channels are often written "ImagineDragons".
        func spelled(_ name: String) -> String {
            let same = Taste.key(name)
            return ArtistGuide.matching(name).first { Taste.key($0) == same } ?? (key == same && term.contains(" ") && !name.contains(" ") ? term.capitalized : name)
        }
        let real = channels.filter(\.isArtist).map { spelled($0.name) }
        let main = real.first(where: fits) ?? ArtistGuide.matching(term).first(where: fits)
        var seen: Set<String> = [], names = [main].compactMap(\.self) + real
        if let main { names += ArtistGuide.similar(to: main, excluding: names, count: 8) }
        return (main, names.filter { seen.insert(Taste.key($0)).inserted })
    }
}

/// What the artist page shows.
struct ArtistInfo: Sendable {
    var top: [Track] = [], newest: [(track: Track, age: String)] = [], playlists: [OnlinePlaylist] = []

    static func load(_ name: String) async throws -> ArtistInfo {
        async let popular = YouTubeAPI.dated(name, order: .views), recent = YouTubeAPI.dated(name + " new song", order: .thisYear), lists = YouTubeAPI.playlists(name)
        let top = SongGroup.make(from: try await popular.map(\.track).filter { belongs($0, to: name) }).map(\.main)
        let known = Set(top.map(TasteModel.song))
        let new = ((try? await recent) ?? []).filter { belongs($0.track, to: name) && !known.contains(TasteModel.song($0.track)) }.sorted { days($0.age) < days($1.age) }
        let shown = Set(SongGroup.make(from: new.map(\.track)).map(\.id))
        return ArtistInfo(top: top, newest: new.filter { shown.contains($0.track.id) }, playlists: (try? await lists) ?? [])
    }

    /// Songs of this artist, without mixes and talks about them.
    static func belongs(_ track: Track, to name: String) -> Bool {
        Taste.key(track.title + track.artist).contains(Taste.key(name)) && !track.isSpoken && 60...900 ~= track.duration && !["Mix", "Mashup", "Karaoke"].contains(track.tag)
    }

    /// "3 weeks ago" → 21
    static func days(_ age: String) -> Int {
        let words = age.split(separator: " ")
        guard let i = words.firstIndex(where: { Int($0) != nil }), i + 1 < words.count, let n = Int(words[i]) else { return .max }
        return n * (["day": 1, "week": 7, "month": 30, "year": 365].first { words[i + 1].hasPrefix($0.key) }?.value ?? 0)
    }
}
