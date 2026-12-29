import Foundation

/// What a messy YouTube title is really called.
struct CleanTitle: Equatable {
    var name: String
    var artist: String
    var tag: String?
}

/// Turns "Channa Mereya - 8K/4K Music Video | Arijit Singh | Ranbir Kapoor" into Channa Mereya by Arijit Singh.
/// ponytail: rules, not a music database. Unsure cases fall back to YouTube's own title and channel.
enum TitleCleaner {
    static func clean(title: String, channel: String, duration: Double) -> CleanTitle {
        let channel = cleanChannel(channel)
        let tag = tag(for: title, duration: duration)
        // Fan uploads (slowed, lofi) use emoji as separators. Elsewhere they are decoration.
        let text = title.map { $0.isEmojiLike ? (tag == nil ? "" : "|") : String($0) }.joined()
            .replacing("｜", with: "|").replacing("\u{a0}", with: " ")

        var segments = text.split(separator: "|").map { trim(String($0)) }.filter { !$0.isEmpty }
        // Long recordings are talks and mixes. They have a headline, not a song and an artist.
        if duration >= longTrack || tag == "Podcast" {
            let name = stripNoise(segments.first ?? title).name
            return CleanTitle(name: name.count > 1 ? name : title, artist: channel, tag: tag)
        }

        let isSeries = segments.first?.range(of: "^(coke studio|mtv unplugged)", options: [.regularExpression, .caseInsensitive]) != nil
        if isSeries {
            let rest = segments.filter { $0.range(of: "^(coke studio|mtv unplugged|season \\d)", options: [.regularExpression, .caseInsensitive]) == nil }
            if !rest.isEmpty { segments = rest }
        }
        guard let first = segments.first else { return CleanTitle(name: title, artist: channel, tag: tag) }

        var name = first, artist: String?
        // "Guru Randhawa - Pan India - MV - Bhushan Kumar": what follows the "MV" is credits.
        var parts = first.split(separator: dash).map { trim(String($0)) }
        if parts.count > 2, let end = parts.indices.dropFirst().first(where: { isNoise(parts[$0]) }) { parts.removeSubrange(end...) }
        if parts.count == 1, let hyphen = first.firstIndex(of: "-"), isArtist(String(first[..<hyphen])) {
            parts = [trim(String(first[..<hyphen])), trim(String(first[first.index(after: hyphen)...]))]
        }
        let sides = parts.count > 2 ? [parts[0], parts.dropFirst().joined(separator: " - ")] : parts
        if sides.count >= 2, let split = splitDash(sides, channel: channel, hasSegments: segments.count > 1) {
            (name, artist) = split
        } else if let colon = first.firstIndex(of: ":"), let singer = singers.first(where: { matches(String(first[..<colon]), $0) }) {
            (name, artist) = (stripNoise(String(first[first.index(after: colon)...])).name, singer)
        } else {
            let stripped = stripNoise(first)
            (name, artist) = (stripped.name, stripped.trailing)
        }
        if artist == nil, isSeries, segments.count > 1 { artist = stripNoise(segments[1]).name }
        if artist == nil, tag != nil, segments.count > 1, isGroup(segments[1]) { artist = segments[1] }
        if artist == nil, isLabel(channel) {
            let known = singers.filter { text.localizedCaseInsensitiveContains($0) }
            if !known.isEmpty { artist = known.prefix(2).joined(separator: ", ") }
        }

        // "Afghan Jalebi (Video) Lyrics": the leftover isn't a person.
        if let found = artist, isNoise(found) || found.lowercased().hasSuffix(" cover") { artist = nil }
        name = unshout(name)
        guard name.count > 1 else { return CleanTitle(name: title, artist: channel, tag: tag) }
        return CleanTitle(name: name, artist: artist.map(unshout).flatMap { $0.isEmpty ? nil : $0 } ?? channel, tag: tag)
    }

    static let longTrack = 20.0 * 60

    // MARK: Pieces

    private static let dash = try! Regex("\\s+[-–—:]\\s+|\\s+-(?=\\S)")

    /// "Artist - Song" and "Song - Artist" are both common, so look for evidence of which side is which.
    private static func splitDash(_ sides: [String], channel: String, hasSegments: Bool) -> (String, String?)? {
        let left = stripNoise(sides[0]), right = stripNoise(sides[1])
        if left.name.isEmpty { return right.name.isEmpty ? nil : (right.name, nil) }
        if right.name.isEmpty { return (left.name, left.trailing) }
        let song = (left.name, right.name) as (String, String?), swapped = (right.name, left.name) as (String, String?)
        if matches(left.name, channel) || isArtist(left.name) { return swapped }
        if matches(right.name, channel) || isArtist(right.name) || left.removedBracket { return song }
        if isGroup(left.name) { return swapped }
        if isGroup(right.name) || singers.contains(where: { right.name.localizedCaseInsensitiveContains($0) }) { return song }
        return hasSegments ? song : swapped
    }

    private static let artists = Set((singers + ArtistGuide.groups.values.joined().joined()).map(Taste.key))
    private static func isArtist(_ name: String) -> Bool { artists.contains(Taste.key(name)) }

    private static func isGroup(_ s: String) -> Bool {
        s.range(of: ",| x | & ", options: [.regularExpression, .caseInsensitive]) != nil
    }

    private static func matches(_ name: String, _ channel: String) -> Bool {
        func key(_ s: String) -> String { s.lowercased().filter(\.isLetter) }
        let a = key(name), b = key(channel)
        return a.count > 2 && b.count > 2 && (a.contains(b) || b.contains(a))
    }

    /// Removes "(Official Video)", "Lyrics", "ft. …". `trailing` is text found after such a bracket: usually the artist.
    private static func stripNoise(_ s: String) -> (name: String, trailing: String?, removedBracket: Bool) {
        var text = s.replacing(try! Regex("(?i)^\\s*(full|official|lyrical?|new)?\\s*(video|song|audio|lyrical)\\s*:\\s*"), with: "")
            .replacing(try! Regex("['\"]?\\s*(पूरा|फुल|ऑफिशियल)?\\s*(वीडियो|ऑडियो)\\s*(गाना|सॉन्ग|सांग)?"), with: "")
            .replacing(try! Regex("(?i)[\\(\\[]\\s*from\\b[^\\)\\]]*[\\)\\]]"), with: "") // (From "Film Name")
        var trailing: String?, removed = false
        while let bracket = text.matches(of: #/[\(\[]([^\)\]]*)[\)\]]/#).first(where: { isNoise(String($0.output.1)) }) {
            let after = trim(String(text[bracket.range.upperBound...])), before = trim(String(text[..<bracket.range.lowerBound]))
            let isFeature = after.range(of: "^(ft|feat|with)\\b", options: [.regularExpression, .caseInsensitive]) != nil
            if !before.isEmpty, after.contains(where: \.isLetter), !isFeature, !after.hasPrefix("("), !after.hasPrefix("[") {
                trailing = trailing ?? after
                text = before
            } else {
                text = before.isEmpty ? after : after.isEmpty ? before : before + " " + after
            }
            removed = true
        }
        text = text.replacing(try! Regex("(?i)[\\(\\[]?\\s*\\b(ft|feat)\\b\\.?\\s.*$"), with: "")
        // Loose trailing words, but only with proof: "Love Song" stays, "Aashiqui Lyrics" doesn't.
        var words = text.split(separator: " ").map(String.init)
        let tail = words.reversed().prefix { isNoise($0) }
        if tail.contains(where: { strongNoise.contains(key($0)) }) { words.removeLast(tail.count) }
        return (trim(words.joined(separator: " ")), trailing.map { trim($0) }, removed)
    }

    private static func key(_ word: String) -> String { word.lowercased().trimmingCharacters(in: .punctuationCharacters.union(.symbols)) }

    private static func isNoise(_ s: String) -> Bool {
        let words = s.lowercased().split { !$0.isLetter && !$0.isNumber }.map(String.init)
        return words.allSatisfy { strongNoise.contains($0) || weakNoise.contains($0) || Int($0) != nil }
    }

    private static let strongNoise: Set = ["official", "video", "audio", "lyric", "lyrics", "lyrical", "visualizer", "visualiser",
                                           "4k", "8k", "hd", "hq", "eclipsa", "mv", "remaster", "remastered"]
    private static let weakNoise: Set = ["music", "full", "song", "songs", "version", "new", "latest", "original", "with", "and", "dolby", "atmos",
                                         "slowed", "reverb", "live", "remix", "lofi", "lo", "fi", "acoustic", "cover", "karaoke", "unplugged",
                                         "high", "quality", "exclusive", "out", "now", "jukebox", "mashup", "track", "film", "movie", "3d", "8d"]

    private static func tag(for title: String, duration: Double) -> String? {
        func has(_ pattern: String) -> Bool { title.range(of: pattern, options: [.regularExpression, .caseInsensitive]) != nil }
        if duration > 8 * 60, has("podcast|\\bep(isode)?\\.?\\s?#?\\d+|\\binterview\\b") { return "Podcast" }
        for (tag, pattern) in [("Slowed", "\\bslowed\\b"), ("Lofi", "\\blo-?fi\\b"), ("Remix", "\\bremix\\b"), ("Mashup", "\\bmashup\\b"),
                               ("Karaoke", "\\bkaraoke\\b|\\binstrumental\\b"), ("Acoustic", "\\bacoustic\\b|\\bunplugged\\b"),
                               ("Live", "[\\(\\[]\\s*live\\b|\\blive (at|in|from|performance|session)\\b|- live\\b"),
                               ("Cover", "[\\(\\[][^\\)\\]]*\\bcover\\b|\\bcover by\\b")] where has(pattern) {
            return tag
        }
        return duration >= longTrack && has("\\bmix\\b|jukebox|non-?\\s?stop|playlist|\\bsongs\\b") ? "Mix" : nil
    }

    static func cleanChannel(_ s: String) -> String {
        let name = trim(s.replacing(try! Regex("(?i)\\s+and \\d+ more$|\\s+-\\s+topic$|\\s*vevo$"), with: ""))
        // "Anuv Jain and Sony Music India"
        if let and = name.range(of: " and ", options: .backwards), isLabel(String(name[and.upperBound...])) { return String(name[..<and.lowerBound]) }
        return name.isEmpty ? s : name
    }

    static func isLabel(_ channel: String) -> Bool {
        channel.range(of: "series|records?\\b|music\\b|saregama|\\btips\\b|\\byrf\\b|films?\\b|productions?\\b|entertainment|studios?\\b|company|lyri|lofi|official",
                      options: [.regularExpression, .caseInsensitive]) != nil
    }

    private static func unshout(_ s: String) -> String {
        let letters = s.filter(\.isLetter)
        return letters.count > 4 && letters == letters.uppercased() && letters != letters.lowercased() ? s.capitalized : s
    }

    private static func trim(_ s: String) -> String {
        let text = s.replacing(#/\s+/#, with: " ").trimmingCharacters(in: .whitespaces.union(CharacterSet(charactersIn: "-–—|:,•♫♪\"“”~_")))
        // Quotes around the whole title go; the one in "Rockin'" stays.
        return text.count > 2 && text.hasPrefix("'") && text.hasSuffix("'") ? String(text.dropFirst().dropLast()) : text
    }

    // Film labels upload most Hindi and Punjabi songs, so the channel doesn't say who sings.
    private static let singers = ["Arijit Singh", "Shreya Ghoshal", "Atif Aslam", "Sonu Nigam", "Jubin Nautiyal", "Neha Kakkar", "Badshah",
        "Diljit Dosanjh", "Karan Aujla", "AP Dhillon", "Armaan Malik", "Darshan Raval", "Sunidhi Chauhan", "Rahat Fateh Ali Khan",
        "Kishore Kumar", "Lata Mangeshkar", "Mohammed Rafi", "Asha Bhosle", "Udit Narayan", "Alka Yagnik", "Kumar Sanu", "Mohit Chauhan",
        "A.R. Rahman", "A. R. Rahman", "Honey Singh", "Sidhu Moose Wala", "Vishal Mishra", "Anirudh Ravichander", "Sachin-Jigar", "Jasleen Royal",
        "B Praak", "Guru Randhawa", "Amrinder Gill", "Satinder Sartaaj", "Farhan Saeed", "Shankar Mahadevan", "Palak Muchhal", "Madhubanti"]
}

private extension Character {
    var isEmojiLike: Bool {
        unicodeScalars.contains { $0.properties.isEmojiPresentation || $0.value == 0xFE0F || (0x1F000...0x1FAFF).contains($0.value) }
    }
}
