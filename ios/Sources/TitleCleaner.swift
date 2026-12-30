import Foundation

/// What a messy YouTube title is really called.
struct CleanTitle: Equatable {
    var name: String
    var artist: String
    var tag: String?
    /// Spoken recordings. YouTube has no mixes for them, and they say nothing about taste in music.
    var isSpoken = false
}

/// Turns "Channa Mereya - 8K/4K Music Video | Arijit Singh | Ranbir Kapoor" into Channa Mereya by Arijit Singh.
/// ponytail: rules, not a music database. Unsure cases fall back to YouTube's own title and channel.
enum TitleCleaner {
    static func clean(title: String, channel: String, duration: Double) -> CleanTitle {
        let channel = cleanChannel(channel)
        let tag = tag(for: title, duration: duration)
        // Fan uploads (slowed, lofi) use emoji as separators. Elsewhere they are decoration.
        let text = title.map { $0.isEmojiLike ? (tag == nil ? "" : "|") : String($0) }.joined()
            .replacing("｜", with: "|").replacing("\u{a0}", with: " ").replacing(title.contains("@") ? "\0" : "_", with: " ")
            .replacing(try! Regex("#\\p{L}\\w*"), with: "")
            .replacing(try! Regex("(?i)\\s(8k/4k|4k|8k)\\s+(full\\s+)?(music\\s+)?video\\b[^|(\\-:]*"), with: " ")

        var segments = text.split(separator: "|").map { trim(String($0)) }.filter { !$0.isEmpty }
        if isSpoken(title, segments) { return spoken(segments, title: title, channel: channel, tag: tag) }
        // Long recordings are talks and mixes. They have a headline, not a song and an artist.
        if duration >= longTrack || tag == "Podcast" {
            let headline = segments.first ?? title, sides = headline.split(separator: dash).map { trim(String($0)) }
            let name = sides.count == 2 && isNoise(sides[1]) ? sides[0] : stripNoise(headline).name
            return CleanTitle(name: name.count > 1 ? name : title, artist: channel, tag: tag)
        }

        let isSeries = segments.contains { $0.range(of: "^(coke studio|mtv unplugged)", options: [.regularExpression, .caseInsensitive]) != nil }
        if isSeries {
            let rest = segments.filter { $0.range(of: "^(coke studio|mtv unplugged|season \\d)", options: [.regularExpression, .caseInsensitive]) == nil }
            if !rest.isEmpty { segments = rest }
        }
        guard var first = segments.first else { return CleanTitle(name: title, artist: channel, tag: tag) }

        var name = first, artist: String?
        // "Guru Randhawa - Pan India - MV - Bhushan Kumar": what follows the "MV" is credits.
        var parts = first.split(separator: dash).map { trim(String($0)) }
        if parts.count > 2, let end = parts.indices.dropFirst().first(where: { isNoise(parts[$0]) }) { parts.removeSubrange(end...) }
        if parts.count == 1, first.contains(dash) { first = parts[0] }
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
        if artist == nil, tag != nil, tag != "Mashup", segments.count > 1, isGroup(segments[1]) { artist = segments[1] }
        if let found = artist, found.range(of: "(?i)\\b(songs?|lofi|video|audio)\\b", options: .regularExpression) != nil { artist = nil }
        // A label's "Shayad - Love Aaj Kal | … | Arijit Singh": the film or an actor stands where the singer is expected.
        let isUnsure = artist.map { found in !isGroup(found) && !singers.contains { found.localizedCaseInsensitiveContains($0) } && !isArtist(found) } ?? true
        if isUnsure, isLabel(channel) {
            let known = singers.filter { text.localizedCaseInsensitiveContains($0) }
            if !known.isEmpty { artist = known.prefix(2).joined(separator: ", ") }
            // "Khaab | Akhil | Parmish Verma | Punjabi Song 2025": Punjabi labels name the singer second.
            else if artist == nil, segments.count > 2, text.range(of: "(?i)punjabi songs?\\b", options: .regularExpression) != nil, segments[1].count < 40,
                    segments[1].range(of: "(?i)punjabi|\\bsongs?\\b|\\d", options: .regularExpression) == nil { artist = segments[1] }
        }

        // "Afghan Jalebi (Video) Lyrics": the leftover isn't a person.
        if let found = artist, isNoise(found) || found.lowercased().hasSuffix(" cover") { artist = nil }
        name = unshout(name)
        guard name.count > 1 else { return CleanTitle(name: title, artist: channel, tag: tag) }
        return CleanTitle(name: name, artist: artist.map(unshout).flatMap { $0.isEmpty ? nil : $0 } ?? channel, tag: tag)
    }

    static let longTrack = 20.0 * 60

    // MARK: Spoken recordings

    private static func has(_ s: String, _ pattern: String) -> Bool { s.range(of: "(?i)" + pattern, options: .regularExpression) != nil }
    private static let topic = "\\b(qur'?a+n|sura[ht]?|tafs[ei]+r|tilawat|hadees|hadith|khutbah?|sermon|lecture|audiobook)\\b|سورة|القرآن|تفسير"
    private static let date = try! Regex("\\s*(\\d{1,2}[/.]\\d{1,2}[/.]\\d{2,4}|\\d{1,2} \\d{1,2} \\d{4})\\s*$")
    private static let surah = "\\bsura[ht]?\\b|سورة"
    private static let honorific = "(sheikh|shaykh|shaikh|shk|sh\\.|qari|maulana|molana|mufti|hafiz|allama|ustadha?|ustadah|shiakh|shekh|shaih)"
    private static let number = "^\\(?(dars|part|pt|lecture|lec|episode|ep|class|lesson|day|juz|para|chapter|session|bayan)\\W*\\d+"

    /// Where a speaker's name can stand: at the start of a piece, after "by" or a dash, or after Arabic text. Not in the middle of a sentence.
    private static func speaker(in s: String, isFirst: Bool, titles: String = honorific) -> (before: String, name: String)? {
        let lead = isFirst ? "(?:\\bby\\s+|[\\p{Arabic})]\\s*|\\s[-–—:]+\\s*)" : "(?:^\\W*(?:by\\s+)?|\\bby\\s+|[\\p{Arabic})]\\s*|\\s[-–—:]+\\s*)"
        // "001 A Good Topic Sheikh Omar Al Harun": without a sign in between, only capitalised words up to the end are a name.
        let loose = try! Regex("^(\\S+\\s+\\S.*?)\\s+((?i:" + titles + ")\\.?(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}'’.\\-]*|ul|ur|al|bin|ibn|ud|un)){2,8})$")
        if isFirst, let match = s.firstMatch(of: loose), let before = match.output[1].substring.map(String.init), let name = match.output[2].substring.map(String.init) {
            return (trim(before.replacing(try! Regex("(?i)\\s+(by|[-–—:]+)$"), with: "")), unshout(trim(name.replacing(try! Regex("(?i)\\s+hafi[zd].*$"), with: ""))))
        }
        guard let found = s.range(of: "(?i)" + lead + titles + "\\.?\\s+\\p{L}.*$", options: .regularExpression) else { return nil }
        var name = String(s[found]).replacing(try! Regex("(?i)^.*?(?=" + titles + "\\.?\\s)"), with: "")
        name = latin(name).replacing(try! Regex("(?i)\\s+(-|\\||\\(|\\[|\\d|mp[34]|hafi[zd]|tafs|qur|sura|emotional|bayan|explan|full|speech|for\\b|from\\b|in\\b|k[aei]\\b|kay\\b).*$"), with: "")
        name = trim(name)
        guard (2...7).contains(name.split(separator: " ").count) else { return nil }
        return (trim(String(s[..<found.lowerBound]) + (s[found].first.map { ")".contains($0) || $0.unicodeScalars.contains { (0x600...0x6FF).contains($0.value) } ? String($0) : "" } ?? "")), unshout(name))
    }

    private static func isSpoken(_ title: String, _ segments: [String]) -> Bool {
        has(title, topic) || segments.enumerated().contains { speaker(in: $1.replacing(date, with: ""), isFirst: $0 == 0) != nil }
    }

    /// A spoken recording has a headline, often a number, and a speaker.
    private static func spoken(_ all: [String], title: String, channel: String, tag: String?) -> CleanTitle {
        // What it comes with isn't its name.
        var segments = all.map { trim($0.replacing(date, with: "").replacing(try! Regex("(?i)[\\s\\-–—:(\\[]*\\b(with|in)\\s+(\\w+\\s+(and|&)\\s+)?(english|urdu|hindi|arabic|bangla|bengali)\\s+(translations?|subtitles?|tarjuma)\\b.*$"), with: "")) }.filter { !$0.isEmpty }
        guard let headline = segments.first else { return CleanTitle(name: title, artist: channel, tag: tag, isSpoken: true) }
        var person: String?
        let sides = headline.split(separator: dash).map { trim(String($0)) }
        if sides.count == 2, has(sides[0], surah) != has(sides[1], surah), !(has(sides[0], topic) && has(sides[1], topic)) {
            // "Speaker - Chapter": the side with the chapter is the name.
            let (name, other) = has(sides[0], surah) ? (sides[0], sides[1]) : (sides[1], sides[0])
            // "Chapter 1 - The Opening": only a number, so the rest belongs to the name.
            if !has(name, "sura[ht]?\\W*\\d+$"), other.split(separator: " ").count <= 5, !isNoise(other), !has(other, "\\d|voice|recitation|beautiful|translat") { (segments[0], person) = (name, other) }
        }
        for i in segments.indices where person == nil {
            guard let found = speaker(in: segments[i], isFirst: i == 0, titles: has(title, topic) ? honorific.dropLast() + "|ustad|dr\\.?|imam)" : honorific) else { continue }
            person = found.name
            if i == 0 { segments[0] = found.before }
        }
        var name = has(segments[0], surah) ? latin(segments[0]) : segments[0]
        guard name.count > 1 else { return CleanTitle(name: title, artist: channel, tag: tag, isSpoken: true) }
        if let part = segments.dropFirst().first(where: { has($0, number) }), let end = part.range(of: "\\d+", options: .regularExpression) { name += ", " + part[..<end.upperBound] }
        return CleanTitle(name: unshout(name), artist: person ?? channel, tag: tag, isSpoken: true)
    }

    /// A title in two scripts says it twice. Both don't fit on a phone, and the full title is in the menu.
    private static func latin(_ s: String) -> String {
        let short = trim(s.replacing(try! Regex("[\\p{Arabic}\\p{Devanagari}ـ&&[^ﷺﷻ]]+"), with: " ").replacing(try! Regex("\\(\\s*\\)|\\[\\s*\\]"), with: ""))
        return short.filter(\.isLetter).count > 3 ? short : s
    }

    // MARK: A whole list

    /// In a playlist, what repeats in many titles isn't the name. What changes is.
    static func clean(list: [(title: String, channel: String, duration: Double)]) -> [CleanTitle] {
        var result = list.map { clean(title: $0.title, channel: $0.channel, duration: $0.duration) }
        guard list.count >= 5 else { return result }
        func pieces(_ t: String) -> [String] { t.split(separator: "|").flatMap { $0.split(separator: dash) }.map { trim(String($0)) }.filter { $0.count > 3 } }
        var seen: [String: Set<String>] = [:]
        for item in list { for piece in pieces(item.title) { seen[Taste.key(piece), default: []].insert(item.title) } }
        func repeats(_ s: String) -> Bool { (seen[Taste.key(s)]?.count ?? 0) >= 3 }
        for (i, item) in list.enumerated() where !isLabel(item.channel) && result[i].tag != "Mix" {
            let own = pieces(item.title)
            if repeats(result[i].name), !repeats(result[i].artist), let other = own.first, Taste.key(other) == Taste.key(result[i].artist) {
                (result[i].name, result[i].artist) = (result[i].artist, result[i].name)
            } else if result[i].artist == cleanChannel(item.channel), own.count > 1, let last = own.last, repeats(last), (2...5).contains(last.split(separator: " ").count),
                      !isNoise(last), !has(last, topic + "|\\d|\\b(songs?|music|naat|playlist|hits|video)\\b"), Taste.key(last) != Taste.key(result[i].name) {
                result[i].artist = last
            }
        }
        // "Name of the series / Chapter 1 - …" on all of them: only what follows tells them apart.
        for group in Dictionary(grouping: list.indices, by: { list[$0].channel }).values where group.count >= 5 {
            let heads = Dictionary(grouping: group) { i in result[i].name.range(of: " / | \\| | [-–—:] ", options: .regularExpression).map { String(result[i].name[..<$0.upperBound]) } ?? "" }
            for (head, items) in heads where !head.isEmpty && items.count * 5 >= group.count * 4 && head.split(separator: " ").count >= 3 {
                for i in items { let rest = String(result[i].name.dropFirst(head.count)); if rest.filter(\.isLetter).count > 3 { result[i].name = rest } }
            }
        }
        return result
    }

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
        if has(left.name, "\\bsongs?\\b"), !has(right.name, "\\bsongs?\\b") { return song }
        if isGroup(left.name) { return swapped }
        if isGroup(right.name) || right.name.range(of: "(?i)\\bprod\\b", options: .regularExpression) != nil || singers.contains(where: { right.name.localizedCaseInsensitiveContains($0) }) { return song }
        return hasSegments ? song : swapped
    }

    /// Channels are often written "ImagineDragons".
    private static let spellings = Dictionary((ArtistGuide.groups.values.joined().joined() + singers).map { (Taste.key($0), $0) }) { a, _ in a }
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
                                         "high", "quality", "exclusive", "out", "now", "jukebox", "mashup", "track", "film", "movie", "3d", "8d", "animated"]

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
        return name.isEmpty ? s : spellings[Taste.key(name)] ?? name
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
        "B Praak", "Guru Randhawa", "Amrinder Gill", "Satinder Sartaaj", "Farhan Saeed", "Shankar Mahadevan", "Palak Muchhal", "Madhubanti", "Aastha Gill"]
}

private extension Character {
    var isEmojiLike: Bool {
        unicodeScalars.contains { $0.properties.isEmojiPresentation || $0.value == 0xFE0F || (0x1F000...0x1FAFF).contains($0.value) || (0x2600...0x27BF).contains($0.value) || (0x2B00...0x2BFF).contains($0.value) }
    }
}
