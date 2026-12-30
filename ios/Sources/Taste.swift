import Foundation

/// What the listener told Hum, in the setup or on the taste page.
struct Taste: Codable, Equatable {
    enum Balance: String, Codable, CaseIterable {
        case familiar, mix, new
        /// Out of ten suggested songs, how many the listener already knows or are by artists they like.
        var known: Int { switch self { case .familiar: 7; case .mix: 5; case .new: 3 } }
    }

    var languages: [String] = [], artists: [String] = [], themes: [String] = []
    var balance = Balance.familiar
    var isSetUp = false
    var hiddenArtists: [String] = [], hiddenTracks: [Track] = []
    /// Things Hum learned and was told to forget. Listening from before that date no longer counts for them.
    var forgotten: [String: Date] = [:]

    /// One of the chosen languages, a different one each day.
    func language(on date: Date = .now) -> String? {
        let songs = languages.sorted()
        return songs.isEmpty ? nil : songs[(Calendar.current.ordinality(of: .day, in: .era, for: date) ?? 0) % songs.count]
    }

    static func key(_ name: String) -> String { name.lowercased().filter { $0.isLetter || $0.isNumber } }
}

struct Suggestion: Codable, Hashable, Identifiable {
    let track: Track
    let reason: String
    var id: String { track.id }
}

/// Turns listening into preferences, and candidates into a list worth playing. Everything stays on the phone.
/// ponytail: hand-tuned weights. They live in this one type, so change them here if suggestions feel off.
struct TasteModel {
    struct Event: Codable, Hashable {
        let track: Track, at: Date
        /// Nil in libraries saved before this was recorded.
        var finished: Bool?
    }
    /// Years of listening elsewhere, as one steady weight per artist. New listening grows past it.
    struct Past: Codable {
        struct Artist: Codable { let name: String, strength: Double }
        let made: Date, artists: [Artist]
    }
    struct Candidate { let track: Track; var hits: Double; var reason: String }
    struct Fact: Identifiable, Equatable { let id: String, title: String, detail: String }

    let taste: Taste
    let now: Date
    private let plays: [Event], skips: [Event], liked: [Track]
    private(set) var weights: [String: Double] = [:]
    private var names: [String: String] = [:]
    private let hiddenArtists: Set<String>, hiddenSongs: Set<String>

    init(taste: Taste, plays: [Event], skips: [Event], liked: [Track], past: Past? = nil, now: Date = .now) {
        (self.taste, self.liked, self.now) = (taste, liked, now)
        func counts(_ e: Event) -> Bool {
            [taste.forgotten["everything"], taste.forgotten["artist:" + Taste.key(e.track.leadArtist)]].allSatisfy { $0 == nil || e.at > $0! }
        }
        self.plays = plays.filter(counts)
        self.skips = skips.filter(counts)
        hiddenArtists = Set(taste.hiddenArtists.map(Taste.key))
        hiddenSongs = Set(taste.hiddenTracks.map(Self.song))

        var weights: [String: Double] = [:], names: [String: String] = [:]
        func add(_ name: String, _ amount: Double) {
            let key = Taste.key(name)
            guard !key.isEmpty, !TitleCleaner.isLabel(name) else { return }
            weights[key, default: 0] += amount
            if names[key] == nil { names[key] = name }
        }
        for artist in taste.artists { add(artist, 3) }
        // Capped, so that a big moved library doesn't drown out everything played since.
        for (_, tracks) in Dictionary(grouping: liked, by: { Taste.key($0.leadArtist) }) { add(tracks[0].leadArtist, 2 * Double(min(tracks.count, 4))) }
        if let past, past.made > taste.forgotten["everything"] ?? .distantPast {
            for artist in past.artists where past.made > taste.forgotten["artist:" + Taste.key(artist.name)] ?? .distantPast { add(artist.name, 6 * artist.strength) }
        }
        // Three weeks ago counts half as much as today.
        func age(_ e: Event) -> Double { pow(0.5, now.timeIntervalSince(e.at) / (21 * 86400)) }
        for e in self.plays where !e.track.isSpoken { add(e.track.leadArtist, (e.finished == true ? 1.5 : 1) * age(e)) }
        for e in self.skips { add(e.track.leadArtist, -1.5 * age(e)) }
        (self.weights, self.names) = (weights, names)
    }

    /// The same song uploaded twice gives the same key.
    static func song(_ track: Track) -> String { Taste.key(track.name) }

    func isHidden(_ track: Track) -> Bool {
        hiddenArtists.contains(Taste.key(track.leadArtist)) || hiddenArtists.contains(Taste.key(track.by)) || hiddenSongs.contains(Self.song(track))
    }

    /// Artists that count for something, strongest first. `strength` is 0 to 1.
    var artists: [(name: String, strength: Double, isPicked: Bool)] {
        let picked = Set(taste.artists.map(Taste.key)), top = max(weights.values.max() ?? 1, 1)
        return weights.filter { ($0.value > 0.5 || picked.contains($0.key)) && !hiddenArtists.contains($0.key) }
            .sorted { ($0.value, $1.key) > ($1.value, $0.key) }
            .map { (names[$0.key] ?? $0.key, max(0.04, $0.value / top), picked.contains($0.key)) }
    }

    // MARK: What Hum has learned

    var facts: [Fact] {
        var facts: [Fact] = []
        let songs = plays.filter { !$0.track.isSpoken }
        let played = Dictionary(grouping: songs) { Taste.key($0.track.leadArtist) }, skipped = Dictionary(grouping: skips) { Taste.key($0.track.leadArtist) }
        for (key, name) in names.sorted(by: { (weights[$0.key] ?? 0, $1.key) > (weights[$1.key] ?? 0, $0.key) }) {
            let p = played[key] ?? [], s = skipped[key] ?? [], all = p.count + s.count, finished = p.filter { $0.finished == true }.count
            if all >= 5, finished * 10 >= all * 7 { facts.append(.init(id: "artist:" + key, title: "You finish most \(name) songs", detail: "\(finished) of your last \(all)")) }
            if s.count >= 4, s.count * 10 >= all * 6 { facts.append(.init(id: "artist:" + key, title: "You often skip \(name)", detail: "\(s.count) of the last \(all)")) }
        }
        for (tag, plural) in Self.tags.sorted(by: { $0.key < $1.key }) {
            let (p, s) = tagCounts(tag)
            if p + s >= 5, s * 10 >= (p + s) * 6 { facts.append(.init(id: "tag:" + tag, title: "You skip \(plural) early", detail: "\(s) of the last \(p + s)")) }
            if p >= 6, p * 4 >= songs.count { facts.append(.init(id: "tag:" + tag, title: "You enjoy \(plural)", detail: "\(p) of your last \(songs.count) songs")) }
        }
        let night = songs.filter { [22, 23, 0, 1, 2, 3].contains(Calendar.current.component(.hour, from: $0.at)) && $0.at > taste.forgotten["night"] ?? .distantPast }
        if let (key, events) = Dictionary(grouping: night, by: { Taste.key($0.track.leadArtist) }).max(by: { ($0.value.count, $1.key) < ($1.value.count, $0.key) }),
           events.count >= 5, events.count * 5 >= night.count * 2, let name = names[key] {
            facts.append(.init(id: "night", title: "You play \(name) late at night", detail: "\(events.count) of \(night.count) songs after 10 pm"))
        }
        return Array(facts.prefix(6))
    }

    static let tags = ["Remix": "remixes", "Slowed": "slowed songs", "Lofi": "lofi versions", "Live": "live versions", "Cover": "covers",
                       "Mashup": "mashups", "Acoustic": "acoustic versions", "Karaoke": "karaoke tracks"]

    private func tagCounts(_ tag: String) -> (plays: Int, skips: Int) {
        let since = taste.forgotten["tag:" + tag] ?? .distantPast
        func count(_ events: [Event]) -> Int { events.filter { $0.track.tag == tag && $0.at > since }.count }
        return (count(plays), count(skips))
    }

    // MARK: Choosing songs

    /// Favourites to look for similar songs with: liked, finished, recent, and played around this time of day.
    func seeds(_ count: Int) -> [Track] {
        let hour = Calendar.current.component(.hour, from: now)
        var scores: [String: (track: Track, score: Double)] = [:]
        for track in liked where !track.isSpoken && !track.needsMatch { scores[track.id, default: (track, 0)].score += 2 }
        for e in plays where !e.track.isSpoken && e.track.duration < TitleCleaner.longTrack {
            let apart = abs(Calendar.current.component(.hour, from: e.at) - hour), sameTime = min(apart, 24 - apart) <= 2
            let useNight = taste.forgotten["night"].map { e.at > $0 } ?? true
            scores[e.track.id, default: (e.track, 0)].score += (e.finished == true ? 1.5 : 1) * (sameTime && useNight ? 1.5 : 1) * pow(0.5, now.timeIntervalSince(e.at) / (21 * 86400))
        }
        for e in skips { scores[e.track.id]?.score -= 1.5 }
        var perArtist: [String: Int] = [:]
        return scores.values.filter { $0.score > 0 && !isHidden($0.track) }.sorted { ($0.score, $1.track.id) > ($1.score, $0.track.id) }.map(\.track).filter {
            perArtist[Taste.key($0.leadArtist), default: 0] += 1
            return perArtist[Taste.key($0.leadArtist)]! <= 2
        }.prefix(count).map(\.self)
    }

    /// The best `count` candidates: `known` of every ten familiar, no artist more than twice in any ten, no song twice.
    func pick(_ count: Int, from candidates: [Candidate], known: Int, avoiding: Set<String> = [], salt: Int = 0) -> [Suggestion] {
        let day = Int(now.timeIntervalSinceReferenceDate / 86400)
        let recent = Set(plays.filter { $0.at > now.addingTimeInterval(-2 * 86400) }.map { Self.song($0.track) })
        let skipped = Set(skips.map { Self.song($0.track) }), owned = Set((liked + plays.map(\.track)).map(Self.song))

        func score(_ c: Candidate) -> Double {
            let weight = weights[Taste.key(c.track.leadArtist)] ?? 0, song = Self.song(c.track)
            var score = min(c.hits, 4) * 0.8 + 3 * weight / (abs(weight) + 4)
            if let tag = c.track.tag {
                let (p, s) = tagCounts(tag)
                if p + s >= 5 { score += 2 * Double(p - s) / Double(p + s) }
                if tag == "Karaoke" { score -= 2 }
            }
            if recent.contains(song) { score -= 3 }
            if skipped.contains(song) { score -= 4 }
            // A little chance, the same all day, so that tomorrow's list differs.
            let dice = (c.track.id + String(day + salt)).utf8.reduce(UInt64(14_695_981_039_346_656_037)) { ($0 ^ UInt64($1)) &* 1_099_511_628_211 }
            // Asked for another list: more chance, or the same favourites come out on top again.
            return score + Double(dice % 1000) / 1000 * (salt == 0 ? 1 : 3)
        }
        var seen = avoiding
        let ranked = candidates.filter { !$0.track.needsMatch && 60...600 ~= $0.track.duration && !$0.track.isSpoken && !isHidden($0.track) }
            .map { ($0, score($0)) }.sorted { ($0.1, $1.0.track.id) > ($1.1, $0.0.track.id) }.map(\.0)
            .filter { seen.insert(Self.song($0.track)).inserted }
        func isKnown(_ c: Candidate) -> Bool { (weights[Taste.key(c.track.leadArtist)] ?? 0) > 0.5 || owned.contains(Self.song(c.track)) }

        var pools = [ranked.filter(isKnown), ranked.filter { !isKnown($0) }], result: [Candidate] = []
        while result.count < count, !(pools[0].isEmpty && pools[1].isEmpty) {
            let n = result.count % 10
            // Spreads the new songs evenly instead of putting them all at the end.
            let order = (n + 1) * known / 10 > n * known / 10 ? [0, 1] : [1, 0]
            let lastNine = result.suffix(9).map { Taste.key($0.track.leadArtist) }
            func next(_ pool: Int) -> Int? { pools[pool].firstIndex { c in lastNine.filter { $0 == Taste.key(c.track.leadArtist) }.count < 2 } }
            guard let pool = order.first(where: { next($0) != nil }), let i = next(pool) else {
                // Only repeats of the same few artists are left.
                guard let pool = order.first(where: { !pools[$0].isEmpty }) else { break }
                result.append(pools[pool].removeFirst())
                continue
            }
            result.append(pools[pool].remove(at: i))
        }
        return result.map { c in
            let key = Taste.key(c.track.leadArtist)
            return Suggestion(track: c.track, reason: (weights[key] ?? 0) > 0.5 ? "Because you like \(names[key] ?? c.track.leadArtist)" : c.reason)
        }
    }
}
