import Foundation

/// The music in a Spotify data download. Files with anything else (address, payments, messages) are never opened.
struct SpotifyArchive: Sendable {
    struct Song: Hashable, Sendable { let title, artist: String }
    struct Artist: Identifiable, Sendable { let name: String; let plays: Int; let score: Double; var id: String { name } }
    struct Top: Identifiable, Sendable { let song: Song; let plays: Int; var id: Song { song } }

    private(set) var playlists: [(name: String, songs: [Song])] = []
    private(set) var liked: [Song] = []
    private(set) var artists: [Artist] = []
    private(set) var top: [Top] = []
    private(set) var years: ClosedRange<Int>?
    /// How long songs last, learned from plays that ran to the end.
    private(set) var lengths: [Song: Double] = [:]

    var hasHistory: Bool { !artists.isEmpty }

    enum Failure: LocalizedError {
        case noMusic
        var errorDescription: String? { "There are no playlists, liked songs or listening history in this file. Choose the ZIP you got from Spotify's “Download your data”." }
    }

    /// The names Spotify gives the files Hum needs.
    static func isMusic(_ path: String) -> Bool {
        let name = (path as NSString).lastPathComponent.lowercased()
        guard name.hasSuffix(".json"), !path.contains("__MACOSX"), !["podcast", "audiobook", "video"].contains(where: name.contains) else { return false }
        return name.hasPrefix("playlist") || name.hasPrefix("yourlibrary") || name.hasPrefix("streaminghistory") || name.hasPrefix("streaming_history")
    }

    init(files: [URL], now: Date = .now) throws {
        var documents: [(name: String, data: Data)] = []
        for file in files {
            let isScoped = file.startAccessingSecurityScopedResource()
            defer { if isScoped { file.stopAccessingSecurityScopedResource() } }
            var result: Result<Data, Error> = .failure(CocoaError(.fileReadUnknown)), problem: NSError?
            NSFileCoordinator().coordinate(readingItemAt: file, error: &problem) { url in result = Result { try Data(contentsOf: url, options: .mappedIfSafe) } }
            if let problem { throw problem }
            let data = try result.get()
            if file.pathExtension.lowercased() == "json" {
                if Self.isMusic(file.lastPathComponent) { documents.append((file.lastPathComponent, data)) }
            } else {
                let zip = try ZipArchive(data)
                for entry in zip.entries where Self.isMusic(entry.name) { documents.append(((entry.name as NSString).lastPathComponent, try zip.contents(of: entry))) }
            }
        }
        var plays: [Play] = [], recent: [Play] = []
        for (name, data) in documents {
            // Spotify doesn't document the layout, so a file that looks different is skipped, not fatal.
            guard let json = try? JSONSerialization.jsonObject(with: data) else { continue }
            let kind = name.lowercased()
            if kind.hasPrefix("playlist") { playlists += Self.playlists(in: json) }
            else if kind.hasPrefix("yourlibrary") { liked += Self.liked(in: json) }
            else if kind.hasPrefix("streaming_history") { plays += Self.plays(in: json) }
            else { recent += Self.plays(in: json) }
        }
        var seen: Set<Song> = []
        liked = liked.filter { seen.insert($0).inserted }
        // The short history covers the same months as the full one.
        summarise(plays.isEmpty ? recent : plays, now: now)
        if playlists.isEmpty, liked.isEmpty, artists.isEmpty { throw Failure.noMusic }
    }

    // MARK: Reading

    private struct Play { let song: Song; let end: Date; let seconds: Double; let finished: Bool?; let skipped: Bool }

    private static func text(_ object: [String: Any], _ keys: String...) -> String? {
        keys.lazy.compactMap { object[$0] as? String }.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.first { !$0.isEmpty }
    }

    private static func song(_ object: [String: Any]) -> Song? {
        guard let title = text(object, "trackName", "master_metadata_track_name", "track", "name"),
              let artist = text(object, "artistName", "master_metadata_album_artist_name", "artist") else { return nil }
        return Song(title: tidy(title), artist: artist)
    }

    private static func playlists(in json: Any) -> [(name: String, songs: [Song])] {
        let lists = (json as? [String: Any])?["playlists"] as? [[String: Any]] ?? json as? [[String: Any]] ?? []
        return lists.compactMap { list in
            var seen: Set<Song> = []
            let songs = (list["items"] as? [[String: Any]] ?? []).compactMap { ($0["track"] as? [String: Any]).flatMap(song) }.filter { seen.insert($0).inserted }
            return songs.isEmpty ? nil : (text(list, "name") ?? "Spotify Playlist", songs)
        }
    }

    private static func liked(in json: Any) -> [Song] { ((json as? [String: Any])?["tracks"] as? [[String: Any]] ?? []).compactMap(song) }

    private static func plays(in json: Any) -> [Play] {
        let full = ISO8601DateFormatter(), short = DateFormatter()
        (short.locale, short.timeZone, short.dateFormat) = (Locale(identifier: "en_US_POSIX"), .gmt, "yyyy-MM-dd HH:mm")
        return (json as? [[String: Any]] ?? []).compactMap { row in
            // Podcasts and entries that lost their names have no song.
            guard let song = song(row), let ms = (row["ms_played"] ?? row["msPlayed"]) as? NSNumber,
                  let end = text(row, "ts").flatMap(full.date) ?? text(row, "endTime").flatMap(short.date) else { return nil }
            let seconds = ms.doubleValue / 1000, reason = text(row, "reason_end")
            return Play(song: song, end: end, seconds: seconds, finished: reason.map { $0 == "trackdone" },
                        skipped: (row["skipped"] as? Bool == true || reason == "fwdbtn") && seconds < 20)
        }
    }

    /// "Kesariya - From "Brahmastra"" → "Kesariya", "Yellow - Live in Paris" → "Yellow (Live)"
    static func tidy(_ title: String) -> String {
        var name = title.replacing(#/\s*[\(\[]\s*(?:feat\.?|ft\.?|with|from)\s[^\)\]]*[\)\]]/#.ignoresCase(), with: "")
        name = name.replacing(#/\s+-\s+(?:from\s.*|(?:\d{4}\s+)?(?:digital\s+)?remaster(?:ed)?.*|single version|radio edit|original mix|bonus track)$/#.ignoresCase(), with: "")
        for (pattern, tag) in [("live", "Live"), ("remix", "Remix"), ("acoustic", "Acoustic"), ("lo-?fi", "Lofi"), ("slowed", "Slowed")] {
            if let range = name.range(of: "\\s+-\\s+[^-]*\\b\(pattern)\\b[^-]*$", options: [.regularExpression, .caseInsensitive]) { name = name[..<range.lowerBound] + " (\(tag))"; break }
        }
        return name.isEmpty ? title : name
    }

    private mutating func summarise(_ plays: [Play], now: Date) {
        guard !plays.isEmpty else { return }
        var perArtist: [String: (plays: Int, score: Double)] = [:], perSong: [Song: Int] = [:], ends: [Song: [Double]] = [:]
        for play in plays {
            // A year ago counts half as much as today.
            let age = pow(0.5, max(0, now.timeIntervalSince(play.end)) / (365 * 86400))
            if play.skipped { perArtist[play.song.artist, default: (0, 0)].score -= 1.5 * age }
            guard play.seconds >= 30 else { continue }
            perArtist[play.song.artist, default: (0, 0)].plays += 1
            perArtist[play.song.artist]!.score += age
            perSong[play.song, default: 0] += 1
            if play.finished == true { ends[play.song, default: []].append(play.seconds) }
        }
        artists = perArtist.filter { $0.value.plays > 0 && $0.value.score > 0 }.map { Artist(name: $0.key, plays: $0.value.plays, score: $0.value.score) }
            .sorted { ($0.score, $1.name) > ($1.score, $0.name) }
        top = perSong.sorted { ($0.value, $1.key.title) > ($1.value, $0.key.title) }.prefix(5).map { Top(song: $0.key, plays: $0.value) }
        lengths = ends.mapValues { $0.sorted()[$0.count / 2] }
        let all = plays.map { Calendar.current.component(.year, from: $0.end) }
        years = all.min()!...all.max()!
    }
}
