import Foundation
import Observation

struct Playlist: Codable, Identifiable, Hashable {
    var id = UUID()
    var name: String
    var tracks: [Track] = []
    /// Set when the playlist was added from a YouTube link.
    var youtubeID: String?
    /// Its name on Spotify, when it came from there.
    var spotifyName: String?
}

@MainActor @Observable
final class Library {
    struct Match: Codable { let wanted: Track; var found: Track }

    private struct Contents: Codable {
        var liked: [Track] = [], history: [Track] = [], playlists: [Playlist] = []
        // Optional, so libraries saved before these existed still open.
        var addedAt: [String: Date]?
        var plays: [TasteModel.Event]?, skips: [TasteModel.Event]?
        var taste: Taste?
        /// What was asked for, and the video chosen for it. Remembered for the next import and for "Wrong Song?".
        var matches: [String: Match]?
        var past: TasteModel.Past?
        /// Seconds between a video and the song its lyrics were timed for, set by the listener.
        var lyricOffsets: [String: Double]?
        /// Names typed by the listener.
        var names: [String: Names.Name]?
    }

    private var contents = Contents() {
        didSet {
            save()
            if contents.playlists != oldValue.playlists { compareNames() }
        }
    }
    private let file: URL
    private(set) var saveError: String?

    var liked: [Track] { get { contents.liked } set { contents.liked = newValue } }
    var history: [Track] { contents.history }
    var playlists: [Playlist] { get { contents.playlists } set { contents.playlists = newValue } }

    init(file: URL = .applicationSupportDirectory.appending(path: "library.json")) {
        self.file = file
        guard let data = try? Data(contentsOf: file) else { return }
        do { contents = try JSONDecoder().decode(Contents.self, from: data) } catch {
            // Never overwrite a library that couldn't be read.
            let backup = file.deletingLastPathComponent().appending(path: "library-unreadable-\(Int(Date.now.timeIntervalSince1970)).json")
            try? FileManager.default.moveItem(at: file, to: backup)
        }
        Names.shared.byHand = contents.names ?? [:]
        compareNames()
    }

    func lyricOffset(of track: Track) -> Double? { contents.lyricOffsets?[track.id] }
    func setLyricOffset(_ seconds: Double?, of track: Track) {
        var offsets = contents.lyricOffsets ?? [:]
        offsets[track.id] = seconds
        contents.lyricOffsets = offsets
    }

    // MARK: Names

    func isRenamed(_ track: Track) -> Bool { contents.names?[track.id] != nil }

    /// Without a name, Hum's own is used again.
    func rename(_ track: Track, to name: Names.Name?) {
        var names = contents.names ?? [:]
        names[track.id] = name
        contents.names = names
        Names.shared.byHand = names
    }

    private func compareNames() {
        let lists = contents.playlists.map(\.tracks)
        comparing?.cancel()
        comparing = Task.detached(priority: .utility) {
            let found = Names.compare(lists)
            if !Task.isCancelled, found != Names.shared.fromLists { await MainActor.run { Names.shared.fromLists = found } }
        }
    }
    @ObservationIgnored private var comparing: Task<Void, Never>?

    // MARK: Taste

    var taste: Taste { get { contents.taste ?? Taste() } set { contents.taste = newValue } }
    var model: TasteModel { TasteModel(taste: taste, plays: contents.plays ?? [], skips: contents.skips ?? [], liked: liked, past: contents.past) }

    /// Without anything marked "Not for me".
    func visible(_ tracks: [Track]) -> [Track] {
        guard !taste.hiddenArtists.isEmpty || !taste.hiddenTracks.isEmpty else { return tracks }
        let model = model
        return tracks.filter { !model.isHidden($0) }
    }

    // MARK: Songs from Spotify

    /// Which song this video was chosen for, if it came from Spotify.
    func wanted(for track: Track) -> Track? { track.needsMatch ? track : contents.matches?.values.first { $0.found.id == track.id }?.wanted }

    /// Puts the video in place of the song everywhere it's saved.
    func match(_ wanted: Track, with found: Track) {
        let old: Set = [wanted.id, contents.matches?[wanted.id]?.found.id ?? wanted.id]
        var new = contents
        new.matches = (new.matches ?? [:]).merging([wanted.id: Match(wanted: wanted, found: found)]) { $1 }
        func swap(_ tracks: [Track]) -> [Track] {
            guard tracks.contains(where: { old.contains($0.id) }) else { return tracks }
            var seen: Set<String> = []
            return tracks.map { old.contains($0.id) ? found : $0 }.filter { seen.insert($0.id).inserted }
        }
        new.liked = swap(new.liked)
        new.history = swap(new.history)
        for i in new.playlists.indices { new.playlists[i].tracks = swap(new.playlists[i].tracks) }
        if let date = new.addedAt?[wanted.id] { new.addedAt?[found.id] = date }
        contents = new
    }

    /// Brings in the chosen parts of a Spotify download. Doing it again updates the playlists instead of doubling them.
    func move(_ archive: SpotifyArchive, playlists chosen: Set<Int>, liked wantsLiked: Bool, history wantsHistory: Bool, leavingOut: Set<String>) {
        var new = contents
        func track(_ song: SpotifyArchive.Song) -> Track {
            let wanted = Track(wanted: song.title, by: song.artist, duration: archive.lengths[song] ?? 0)
            return new.matches?[wanted.id]?.found ?? wanted
        }
        var dates = new.addedAt ?? [:]
        for (i, list) in archive.playlists.enumerated().reversed() where chosen.contains(i) {
            var seen: Set<String> = []
            let tracks = list.songs.map(track).filter { seen.insert($0.id).inserted }
            if let old = new.playlists.firstIndex(where: { $0.spotifyName == list.name }) { new.playlists[old].tracks = tracks; continue }
            let playlist = Playlist(name: list.name, tracks: tracks, spotifyName: list.name)
            new.playlists.insert(playlist, at: 0)
            dates[playlist.id.uuidString] = .now
        }
        if wantsLiked {
            var have = Set(new.liked.map(\.id))
            new.liked += archive.liked.map(track).filter { have.insert($0.id).inserted }
        }
        if wantsHistory {
            let kept = archive.artists.filter { !leavingOut.contains($0.name) && !TitleCleaner.isLabel($0.name) }.prefix(60), top = kept.first?.score ?? 1
            new.past = .init(made: .now, artists: kept.map { .init(name: $0.name, strength: $0.score / top) })
            var taste = new.taste ?? Taste()
            let known = Set(taste.artists.map(Taste.key))
            taste.artists += kept.prefix(10).map(\.name).filter { !known.contains(Taste.key($0)) }
            new.taste = taste
        }
        new.addedAt = dates
        contents = new
    }

    // MARK: Browsing

    enum Item: Identifiable {
        case playlist(Playlist), track(Track)
        var id: String { switch self { case .playlist(let p): p.id.uuidString; case .track(let t): t.id } }
    }

    var recentlyAdded: [Item] {
        let items = playlists.map(Item.playlist) + liked.map(Item.track)
        let dates = contents.addedAt ?? [:]
        return items.enumerated().sorted { a, b in
            let (x, y) = (dates[a.element.id] ?? .distantPast, dates[b.element.id] ?? .distantPast)
            return x == y ? a.offset < b.offset : x > y
        }.map(\.element)
    }

    private var saved: [Track] {
        var seen: Set<String> = []
        return (liked + playlists.flatMap(\.tracks)).filter { seen.insert($0.id).inserted }
    }
    var songs: [Track] { saved.filter { $0.tag != "Podcast" }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending } }
    var podcasts: [Track] { saved.filter { $0.tag == "Podcast" } }
    var artists: [(name: String, tracks: [Track])] {
        Dictionary(grouping: songs, by: \.by).map { ($0.key, $0.value) }
            .sorted { $0.0.localizedStandardCompare($1.0) == .orderedAscending }
    }

    /// Most played songs of the last 30 days. Empty until there's enough to be worth showing.
    var onRepeat: [(track: Track, plays: Int)] {
        let songs = (contents.plays ?? []).map(\.track).filter { !$0.isSpoken }
        var counts: [String: (track: Track, plays: Int)] = [:]
        for track in songs { counts[track.id, default: (track, 0)].plays += 1 }
        let top = counts.values.filter { $0.plays > 1 }.sorted { ($0.plays, $1.track.name) > ($1.plays, $0.track.name) }
        return top.count < 4 ? [] : Array(top.prefix(20))
    }

    /// Artists by how much they're played and liked, with a song of theirs.
    var topArtists: [(name: String, track: Track)] {
        let tracks = ((contents.plays ?? []).map(\.track) + history + liked)
            .filter { !$0.isSpoken && $0.duration < TitleCleaner.longTrack && !TitleCleaner.isLabel($0.leadArtist) }
        return Dictionary(grouping: tracks, by: \.leadArtist).sorted { ($0.value.count, $1.key) > ($1.value.count, $0.key) }
            .prefix(10).map { ($0.key, $0.value[0]) }
    }

    func tracks(in collection: TrackSource) -> [Track] {
        switch collection {
        case .liked: liked
        case .history: history
        case .songs: songs
        case .podcasts: podcasts
        case .playlist(let id): playlists.first { $0.id == id }?.tracks ?? []
        case .artist(let name): songs.filter { $0.by == name }
        case .mix, .search, .daily, .fresh, .top, .online: []
        }
    }

    func title(of collection: TrackSource) -> String {
        switch collection {
        case .liked: "Liked Songs"
        case .history: "Recently Played"
        case .songs: "Songs"
        case .podcasts: "Podcasts"
        case .daily: "Daily Mix"
        case .fresh: "New for You"
        case .playlist(let id): playlists.first { $0.id == id }?.name ?? "Playlist"
        case .artist(let name), .mix(let name, _), .search(let name, _, _), .top(let name): name
        case .online(let list): list.name
        }
    }

    // MARK: Changes

    private func stamp(_ id: String) { contents.addedAt = (contents.addedAt ?? [:]).merging([id: .now]) { $1 } }

    /// Adds a YouTube playlist, or refreshes it if it's already here.
    @discardableResult
    func importPlaylist(_ youtubeID: String) async throws -> Playlist {
        let (name, tracks) = try await YouTubeAPI.playlist(youtubeID)
        if let i = playlists.firstIndex(where: { $0.youtubeID == youtubeID }) {
            playlists[i].tracks = tracks
            return playlists[i]
        }
        let new = Playlist(name: name, tracks: tracks, youtubeID: youtubeID)
        playlists.insert(new, at: 0)
        stamp(new.id.uuidString)
        return new
    }

    func isSaved(_ list: OnlinePlaylist) -> Bool { playlists.contains { $0.youtubeID == list.id } }

    func save(_ list: OnlinePlaylist, tracks: [Track]) {
        guard !isSaved(list) else { return }
        let new = Playlist(name: list.name, tracks: tracks, youtubeID: list.id)
        playlists.insert(new, at: 0)
        stamp(new.id.uuidString)
    }

    func isLiked(_ track: Track) -> Bool { liked.contains { $0.id == track.id } }

    func toggleLike(_ track: Track) {
        if isLiked(track) { liked.removeAll { $0.id == track.id } } else { liked.insert(track, at: 0); stamp(track.id) }
    }

    func played(_ track: Track) {
        contents.history = Array(([track] + history.filter { $0.id != track.id }).prefix(100))
    }

    /// Called once a track has really been listened to, not just started.
    func counted(_ track: Track, at date: Date = .now) {
        let month = date.addingTimeInterval(-30 * 86400)
        contents.plays = ((contents.plays ?? []) + [.init(track: track, at: date)]).filter { $0.at > month }.suffix(1000)
    }

    /// The last play of `track` went all the way to the end.
    func finished(_ track: Track) {
        if let i = contents.plays?.lastIndex(where: { $0.track.id == track.id }) { contents.plays?[i].finished = true }
    }

    func skipped(_ track: Track, at date: Date = .now) {
        let month = date.addingTimeInterval(-30 * 86400)
        contents.skips = ((contents.skips ?? []) + [.init(track: track, at: date)]).filter { $0.at > month }.suffix(500)
    }

    func add(_ track: Track, to playlist: Playlist.ID) {
        guard let i = playlists.firstIndex(where: { $0.id == playlist }),
              !playlists[i].tracks.contains(where: { $0.id == track.id }) else { return }
        playlists[i].tracks.append(track)
    }

    func createPlaylist(named name: String, with track: Track? = nil) {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let new = Playlist(name: name.isEmpty ? "My Playlist" : name, tracks: track.map { [$0] } ?? [])
        playlists.insert(new, at: 0)
        stamp(new.id.uuidString)
    }

    private func save() {
        do {
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(contents).write(to: file, options: .atomic)
            saveError = nil
        } catch { saveError = error.localizedDescription }
    }
}
