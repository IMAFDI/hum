import Foundation

/// Finds the YouTube video for a song that came from Spotify.
enum Matcher {
    enum Failure: LocalizedError {
        case notFound(String)
        var errorDescription: String? { if case .notFound(let name) = self { "Hum couldn't find “\(name)” on YouTube." } else { nil } }
    }

    static func candidates(for wanted: Track, query: String? = nil) async throws -> [Track] {
        let found = try await YouTubeAPI.search(query ?? "\(wanted.title) \(wanted.artist)")
        // Someone who searches by hand knows better what fits.
        return query == nil ? rank(found, for: wanted).map(\.track) : found
    }

    static func find(_ wanted: Track) async throws -> Track {
        guard let best = rank(try await YouTubeAPI.search("\(wanted.title) \(wanted.artist)"), for: wanted).first, best.score >= 4 else {
            throw Failure.notFound(wanted.name)
        }
        return named(best.track, like: wanted)
    }

    /// Plays the video but keeps Spotify's names, which are cleaner than YouTube's.
    static func named(_ video: Track, like wanted: Track) -> Track {
        Track(id: video.id, title: wanted.title, artist: wanted.artist, duration: video.duration)
    }

    static func rank(_ found: [Track], for wanted: Track) -> [(track: Track, score: Double)] {
        let title = Taste.key(wanted.name.replacing(#/\(.*?\)/#, with: "")), artist = Taste.key(wanted.leadArtist)
        return found.enumerated().map { place, track in
            var score = -0.1 * Double(place)
            let name = Taste.key(track.name), all = Taste.key(track.title), by = Taste.key(track.artist)
            if name == title { score += 3 } else if all.contains(title) { score += 2 }
            if by.contains(artist) || Taste.key(track.by).contains(artist) { score += 3 } else if all.contains(artist) { score += 2 }
            if wanted.duration > 0 {
                let gap = abs(track.duration - wanted.duration)
                score += gap <= 3 ? 3 : gap <= 12 ? 1.5 : gap > 60 ? -3 : 0
            } else if track.duration > 600 { score -= 3 }
            // A remix or live version only when that's what was asked for.
            let tag = wantedTag(wanted)
            if track.tag != tag { score -= track.tag == nil ? 1 : 3 }
            return (track, score)
        }.sorted { $0.score > $1.score }
    }

    private static func wantedTag(_ track: Track) -> String? { TitleCleaner.clean(title: track.title, channel: track.artist, duration: 200).tag }
}
