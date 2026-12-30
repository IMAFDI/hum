import Foundation

struct Lyrics: Equatable {
    struct Line: Identifiable, Equatable {
        let id: Int
        let time: Double
        let text: String
    }
    let lines: [Line]
    /// The times surely fit this video. Otherwise they are the best guess, and the listener can line them up.
    var isTimed: Bool
    /// The lines have times, so they follow the song.
    var hasTimes = true

    fileprivate var firstLine: Double { lines.first { $0.text != "♪" }?.time ?? 0 }

    func index(at position: Double) -> Int? { lines.lastIndex { $0.time <= position } }

    /// Reads LRC: "[01:12.40] Golden hour drive". A line can carry several times.
    static func parse(_ text: String) -> Lyrics? {
        var lines: [(Double, String)] = []
        for row in text.split(whereSeparator: \.isNewline) {
            var rest = Substring(row), times: [Double] = []
            while let stamp = rest.prefixMatch(of: #/\s*\[(\d+):(\d+(?:\.\d+)?)\]/#) {
                times.append((Double(stamp.1) ?? 0) * 60 + (Double(stamp.2) ?? 0))
                rest = rest[stamp.range.upperBound...]
            }
            let words = rest.trimmingCharacters(in: .whitespaces)
            lines += times.map { ($0, words.isEmpty ? "♪" : words) }
        }
        guard lines.count > 3 else { return nil }
        return Lyrics(lines: lines.sorted { $0.0 < $1.0 }.enumerated().map { Line(id: $0, time: $1.0, text: $1.1) }, isTimed: true)
    }
}

/// Lyrics from lrclib.net, a free community database. Only the song name and artist are sent.
actor LyricsStore {
    static let shared = LyricsStore()
    private var cache: [String: Lyrics?] = [:]

    struct Hit: Decodable {
        var trackName: String?, duration: Double?, plainLyrics: String?, syncedLyrics: String?
    }

    func lyrics(for track: Track) async -> Lyrics? {
        let key = [track.id, track.name, track.by].joined(separator: "|") // another name finds other lyrics
        if let hit = cache[key] { return hit }
        guard !track.needsMatch, !track.isSpoken, track.duration < TitleCleaner.longTrack else { return nil }
        do {
            var found = Self.best(try await search(["track_name": track.name, "artist_name": track.leadArtist]), for: track, sameArtist: true)
            // The channel is often a film label, not the singer. Then the length has to prove it's the same song.
            if found?.isTimed != true { found = Self.best(try await search(["q": track.name]), for: track, sameArtist: false) ?? found }
            cache[key] = .some(found)
            return found
        } catch { return nil } // Not remembered, so it's tried again next time.
    }

    static func best(_ hits: [Hit], for track: Track, sameArtist: Bool) -> Lyrics? {
        let name = key(track.name)
        let hits = hits.filter { hit in
            let other = key(hit.trackName ?? "")
            return !name.isEmpty && (other == name || sameArtist && !other.isEmpty && (other.contains(name) || name.contains(other)))
        }
        func gap(_ hit: Hit) -> Double { abs((hit.duration ?? .infinity) - track.duration) }
        // A remix or slowed version only follows lyrics made for one.
        let timed = hits.compactMap { hit in hit.duration.flatMap { length in hit.syncedLyrics.flatMap(Lyrics.parse).map { (hit: hit, length: length, lyrics: $0) } } }
            .filter { track.tag == nil || ($0.hit.trackName ?? "").localizedCaseInsensitiveContains(track.tag!) }
        let near = timed.filter { gap($0.hit) <= (sameArtist ? 3 : 2) }
        // The length most entries agree on is the song itself. A music video with an intro or a scene in it is longer.
        func agreeing(_ length: Double) -> Int { timed.count { abs($0.length - length) <= 2 } }
        let song = timed.max { (agreeing($0.length), -gap($0.hit)) < (agreeing($1.length), -gap($1.hit)) }?.length
        var trusted = near
        if let song, abs(song - track.duration) > 3 {
            // Many entries carry a video's length but the song's times. Only believe those that were timed anew.
            let others = timed.filter { gap($0.hit) > 3 }.map(\.lyrics.firstLine)
            trusted = near.filter { entry in others.allSatisfy { abs($0 - entry.lyrics.firstLine) > 1 } }
        }
        // The same lines listed for a clearly shorter recording too: this may be the video of that song, so don't guess.
        trusted = trusted.filter { entry in
            func same(_ e: Lyrics) -> Bool { abs(e.firstLine - entry.lyrics.firstLine) <= 1 }
            let shorter = timed.count { $0.length < track.duration - 3 && same($0.lyrics) }
            return shorter == 0 || shorter * 3 < near.count { same($0.lyrics) }
        }
        // Entries disagree now and then. The start most of them share wins, then the closest length.
        func support(_ entry: Lyrics) -> Int { trusted.count { abs($0.lyrics.firstLine - entry.firstLine) <= 1 } }
        if let best = trusted.max(by: { (support($0.lyrics), -gap($0.hit).rounded()) < (support($1.lyrics), -gap($1.hit).rounded()) }) { return best.lyrics }
        guard sameArtist || !near.isEmpty else { return nil }
        if var loose = timed.max(by: { agreeing($0.length) < agreeing($1.length) })?.lyrics {
            loose.isTimed = false
            return loose
        }
        guard sameArtist, let plain = hits.lazy.compactMap(\.plainLyrics).first(where: { !$0.isEmpty }) else { return nil }
        let lines = plain.split(omittingEmptySubsequences: false, whereSeparator: \.isNewline).enumerated()
        return Lyrics(lines: lines.map { .init(id: $0, time: 0, text: $1.trimmingCharacters(in: .whitespaces)) }, isTimed: false, hasTimes: false)
    }

    private static func key(_ s: String) -> String {
        s.replacing(#/[\(\[].*?[\)\]]/#, with: "").lowercased().filter(\.isLetter)
    }

    private func search(_ query: [String: String]) async throws -> [Hit] {
        var url = URLComponents(string: "https://lrclib.net/api/search")!
        url.queryItems = query.map { URLQueryItem(name: $0, value: $1) }
        let (data, response) = try await URLSession.shared.data(from: url.url!)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return try JSONDecoder().decode([Hit].self, from: data)
    }
}
