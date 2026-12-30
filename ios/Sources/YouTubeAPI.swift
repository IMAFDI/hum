import Foundation
import os

struct Track: Codable, Hashable, Identifiable {
    let id: String
    let title: String
    let artist: String
    let duration: Double

    /// Title, artist and tag for display. `title` and `artist` stay as YouTube sent them.
    var name: String { clean.name }
    var by: String { clean.artist }
    var tag: String? { clean.tag }
    /// "Ali Sethi x Shae Gill" → "Ali Sethi"
    var leadArtist: String { by.split(separator: #/\s*[,&]\s*|\s+[xX]\s+|\s+and\s+(?!the\b)/#.ignoresCase(), maxSplits: 1).first.map(String.init) ?? by }

    private static let cleaned = OSAllocatedUnfairLock<[Track: CleanTitle]>(initialState: [:])
    /// Talk of any kind, not music.
    var isSpoken: Bool { tag == "Podcast" || clean.isSpoken }

    private var clean: CleanTitle {
        var clean = cleanedTitle
        if let better = Names.shared[id] { (clean.name, clean.artist) = (better.name, better.artist) }
        return clean
    }
    private var cleanedTitle: CleanTitle {
        if let hit = Self.cleaned.withLock({ $0[self] }) { return hit }
        let result = TitleCleaner.clean(title: title, channel: artist, duration: duration)
        Self.cleaned.withLock { $0[self] = result }
        return result
    }

    /// Songs from Spotify have no video until they're first played.
    init(wanted title: String, by artist: String, duration: Double = 0) {
        self.init(id: Self.unmatched + Taste.key(title) + "|" + Taste.key(artist), title: title, artist: artist, duration: duration)
    }
    init(id: String, title: String, artist: String, duration: Double) { (self.id, self.title, self.artist, self.duration) = (id, title, artist, duration) }
    private static let unmatched = "find:"
    var needsMatch: Bool { id.hasPrefix(Self.unmatched) }

    var thumbnail: URL { URL(string: "https://i.ytimg.com/vi/\(id)/mqdefault.jpg")! }
    var artwork: URL { URL(string: "https://i.ytimg.com/vi/\(id)/hq720.jpg")! }
    var link: URL { URL(string: "https://youtu.be/\(id)")! }
}

/// The JSON API youtube.com itself uses. No key or account needed.
enum YouTubeAPI {
    /// Search filters, in YouTube's own encoding. All of them return only videos.
    enum Length: String { case any = "EgIQAQ==", under4Minutes = "EgQQARgB", from4To20Minutes = "EgQQARgD" }

    static func search(_ query: String, length: Length = .any) async throws -> [Track] {
        tracks(in: try await post("search", ["query": query, "params": length.rawValue]), renderer: "videoRenderer")
    }

    /// Single songs, without Shorts and hour-long compilations.
    static func songs(_ query: String) async throws -> [Track] {
        async let short = search(query, length: .under4Minutes), long = search(query, length: .from4To20Minutes)
        let (a, b) = try await (short.filter { $0.duration >= 90 }, long.filter { $0.duration <= 480 })
        return (0..<max(a.count, b.count)).flatMap { i in [a, b].compactMap { i < $0.count ? $0[i] : nil } }
    }

    /// YouTube's endless mix for a video, used for autoplay. Starts with the video itself.
    static func mix(for id: String) async throws -> [Track] {
        tracks(in: try await post("next", ["videoId": id, "playlistId": "RD\(id)"]), renderer: "playlistPanelVideoRenderer")
    }

    /// The video itself, for a pasted link.
    static func video(_ id: String) async throws -> Track? { try await search(id).first { $0.id == id } }

    /// A public or unlisted playlist, up to 2000 tracks.
    static func playlist(_ id: String) async throws -> (name: String, tracks: [Track]) {
        var json = try await post("browse", ["browseId": "VL" + id])
        let name = all("playlistMetadataRenderer", in: json).compactMap { $0["title"] as? String }.first ?? "YouTube Playlist"
        var tracks: [Track] = [], seen: Set<String> = []
        // Pages can also carry recommendations. Only items that link into this playlist belong to it.
        func members(of page: Any) -> [[String: Any]] {
            all("lockupViewModel", in: page).filter { item in
                all("watchEndpoint", in: item["rendererContext"] ?? [:]).contains { $0["playlistId"] as? String == id }
            }
        }
        pages: for _ in 0..<20 {
            tracks += members(of: json).compactMap(track(fromLockup:)).filter { seen.insert($0.id).inserted }
            // A page has several continuations: one for the playlist, others for recommendations.
            for token in Set(all("continuationCommand", in: json).compactMap { $0["token"] as? String }) {
                let next = try await post("browse", ["continuation": token])
                if !members(of: next).isEmpty { json = next; continue pages }
            }
            break
        }
        guard !tracks.isEmpty else { throw PlaylistError.unavailable }
        return (name, tracks)
    }

    enum PlaylistError: LocalizedError {
        case unavailable, notALink
        var errorDescription: String? {
            switch self {
            case .unavailable: "Hum can't open this playlist. Check that it's public or unlisted on YouTube."
            case .notALink: "That isn't a YouTube playlist link. In YouTube, open the playlist, tap Share, then Copy link."
            }
        }
    }

    struct Channel: Sendable { let name: String, photo: URL?, isArtist: Bool }

    /// Channels for a name. `isArtist` is YouTube's own music badge.
    static func channels(_ query: String) async throws -> [Channel] {
        all("channelRenderer", in: try await post("search", ["query": query, "params": "EgIQAg=="])).compactMap { channel in // only channels
            guard let name = text(channel["title"]) else { return nil }
            let sizes = (channel["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]
            let badges = all("metadataBadgeRenderer", in: channel["ownerBadges"] ?? []).compactMap { $0["style"] as? String }
            return Channel(name: TitleCleaner.cleanChannel(name),
                           photo: (sizes?.last?["url"] as? String).flatMap { URL(string: $0.hasPrefix("//") ? "https:" + $0 : $0) },
                           isArtist: badges.contains("BADGE_STYLE_TYPE_VERIFIED_ARTIST"))
        }
    }

    /// The picture of the artist's own channel.
    static func artistPhoto(_ name: String) async throws -> URL? {
        let matches = try await channels(name).filter { Taste.key($0.name).hasPrefix(Taste.key(name)) && !Taste.key(name).isEmpty }
        return (matches.first(where: \.isArtist) ?? matches.first)?.photo
    }

    static func suggestions(for query: String) async throws -> [String] {
        var url = URLComponents(string: "https://suggestqueries.google.com/complete/search")!
        url.queryItems = [.init(name: "client", value: "firefox"), .init(name: "ds", value: "yt"),
                          .init(name: "oe", value: "utf-8"), .init(name: "q", value: query)]
        let (data, _) = try await URLSession.shared.data(from: url.url!)
        let json = try JSONSerialization.jsonObject(with: data) as? [Any]
        return json?.dropFirst().first as? [String] ?? []
    }

    /// YouTube sometimes refuses one request and answers the next. If the listener is waiting, it's worth one more try.
    private static func post(_ endpoint: String, _ body: [String: Any]) async throws -> Any {
        do { return try await send(endpoint, body) } catch is Gate.Refusal where !Gate.isOptional {
            try await Task.sleep(for: .seconds(2))
            return try await send(endpoint, body)
        }
    }

    private static func send(_ endpoint: String, _ body: [String: Any]) async throws -> Any {
        var request = URLRequest(url: URL(string: "https://www.youtube.com/youtubei/v1/\(endpoint)?prettyPrint=false")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let client = ["clientName": "WEB", "clientVersion": "2.20250101.00.00", "hl": "en",
                      "gl": Locale.current.region?.identifier ?? "US"]
        request.httpBody = try JSONSerialization.data(
            withJSONObject: body.merging(["context": ["client": client]]) { a, _ in a })
        let (data, response): (Data, URLResponse)
        do { (data, response) = try await Gate.shared.run { [request] in try await URLSession.shared.data(for: request) } } catch {
            if !Task.isCancelled { Diary.note("\(endpoint) failed: \(error)") }
            throw error
        }
        try await Gate.shared.check((response as? HTTPURLResponse)?.statusCode, for: endpoint)
        return try JSONSerialization.jsonObject(with: data)
    }

    /// Finds every `renderer` object at any depth, so layout changes around them don't matter.
    static func tracks(in json: Any, renderer: String) -> [Track] {
        var found: [Track] = [], seen: Set<String> = []
        func walk(_ node: Any) {
            if let array = node as? [Any] { array.forEach(walk) }
            guard let object = node as? [String: Any] else { return }
            if let video = object[renderer] as? [String: Any], let track = track(from: video) {
                if seen.insert(track.id).inserted { found.append(track) }
            } else {
                object.values.forEach(walk)
            }
        }
        walk(json)
        return found
    }

    private static func all(_ key: String, in node: Any) -> [[String: Any]] {
        if let array = node as? [Any] { return array.flatMap { all(key, in: $0) } }
        guard let object = node as? [String: Any] else { return [] }
        return object.flatMap { name, value in
            // Keep going below a match: YouTube nests objects inside others of the same name.
            (name == key ? [value as? [String: Any]].compactMap(\.self) : []) + all(key, in: value)
        }
    }

    private static func track(fromLockup item: [String: Any]) -> Track? {
        guard let id = item["contentId"] as? String,
              let details = all("lockupMetadataViewModel", in: item).first,
              let title = (details["title"] as? [String: Any])?["content"] as? String,
              let length = all("thumbnailBadgeViewModel", in: item).compactMap({ $0["text"] as? String }).first(where: { $0.contains(":") })
        else { return nil }
        let rows = all("contentMetadataViewModel", in: details).first?["metadataRows"] as? [[String: Any]]
        let part = (rows?.first?["metadataParts"] as? [[String: Any]])?.first?["text"] as? [String: Any]
        return Track(id: id, title: title, artist: part?["content"] as? String ?? "", duration: seconds(length))
    }

    private static func seconds(_ clock: String) -> Double { clock.split(separator: ":").reduce(0.0) { $0 * 60 + (Double($1) ?? 0) } }

    private static func track(from video: [String: Any]) -> Track? {
        // Live streams have no length. They can't be played as audio, so they're left out.
        guard let id = video["videoId"] as? String, let title = text(video["title"]),
              let length = text(video["lengthText"]) else { return nil }
        return Track(id: id, title: title, artist: text(video["shortBylineText"]) ?? "", duration: seconds(length))
    }

    private static func text(_ node: Any?) -> String? {
        guard let node = node as? [String: Any] else { return nil }
        if let simple = node["simpleText"] as? String { return simple }
        return (node["runs"] as? [[String: Any]])?.compactMap { $0["text"] as? String }.joined()
    }
}

/// The video and playlist a pasted link points to.
struct YouTubeLink: Equatable {
    var video: String?
    var playlist: String?

    init?(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URLComponents(string: text.contains("://") ? text : "https://" + text), let host = url.host?.lowercased(),
              host == "youtu.be" || host == "youtube.com" || host.hasSuffix(".youtube.com") else { return nil }
        func item(_ name: String) -> String? { url.queryItems?.first { $0.name == name }?.value }
        let path = url.path.split(separator: "/").map(String.init)
        video = item("v") ?? (host == "youtu.be" ? path.first : ["shorts", "live", "embed"].contains(path.first) ? path.dropFirst().first : nil)
        // "RD…" lists are endless mixes, not playlists.
        playlist = item("list").flatMap { $0.hasPrefix("RD") ? nil : $0 }
        if video == nil, playlist == nil { return nil }
    }
}

/// Everything that opens as a page of tracks.
enum TrackSource: Hashable {
    case liked, history, songs, podcasts
    /// Made by the Recommender.
    case daily, fresh
    case playlist(Playlist.ID)
    case artist(String)
    case mix(name: String, seed: Track)
    case search(name: String, query: String, songsOnly: Bool)
}

/// Loads mixes and search shelves, and remembers them while the app runs.
actor Catalog {
    static let shared = Catalog()
    private var cache: [TrackSource: (tracks: [Track], loaded: Date)] = [:]
    /// The first song of a mix, for its picture. Kept for a week so that Home doesn't search for it every time.
    func cover(of source: TrackSource) async -> Track? {
        guard case .search(let name, let query, _) = source else { return nil }
        struct Cover: Codable { let query: String, made: Date, track: Track }
        let key = "cover." + name
        if let data = UserDefaults.standard.data(forKey: key), let cover = try? JSONDecoder().decode(Cover.self, from: data),
           cover.query == query, cover.made.timeIntervalSinceNow > -7 * 86400, cache[source] == nil || cache[source]?.tracks.first == cover.track { return cover.track }
        guard let first = try? await Gate.$isOptional.withValue(true, operation: { try await tracks(for: source) }).first else { return nil }
        UserDefaults.standard.set(try? JSONEncoder().encode(Cover(query: query, made: .now, track: first)), forKey: key)
        return first
    }

    /// Kept between launches, so each artist is looked up only once.
    private var photos = UserDefaults.standard.dictionary(forKey: "artistPhotos") as? [String: String] ?? [:]
    private var lookups: [String: Task<URL?, Never>] = [:]

    func photo(of artist: String) async -> URL? {
        let key = Taste.key(artist)
        if let hit = photos[key] ?? ArtistGuide.photos[key] { return URL(string: hit) }
        if let lookup = lookups[key] { return await lookup.value }
        let lookup = Task { try? await Gate.$isOptional.withValue(true) { try await YouTubeAPI.artistPhoto(artist) } }
        lookups[key] = lookup
        let url = await lookup.value
        lookups[key] = nil
        if let url { photos[key] = url.absoluteString; UserDefaults.standard.set(photos, forKey: "artistPhotos") }
        return url
    }

    func tracks(for collection: TrackSource) async throws -> [Track] {
        if let hit = cache[collection], hit.loaded.timeIntervalSinceNow > -3600 { return hit.tracks }
        let tracks: [Track]
        switch collection {
        case .mix(_, let seed): tracks = try await YouTubeAPI.mix(for: seed.id)
        case .search(_, let query, let songsOnly):
            tracks = try await songsOnly ? YouTubeAPI.songs(query) : YouTubeAPI.search(query)
        default: return []
        }
        if !tracks.isEmpty { cache[collection] = (tracks, .now) }
        return tracks
    }
}
