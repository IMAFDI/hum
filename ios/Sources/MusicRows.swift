import Foundation

/// The rows of the Music tab. Titles stay, the songs under them change every six hours.
enum MusicRows {
    /// Changes four times a day.
    static func slot(_ date: Date = .now) -> Int { Int(date.timeIntervalSince1970 / 21600) }

    static func rows(languages: [String], on date: Date = .now) -> [TrackSource] {
        let chosen = languages.isEmpty ? ["Hindi", "Punjabi", "English"] : languages, slot = slot(date)
        let year = date.formatted(.dateTime.year().locale(Locale(identifier: "en_US"))), month = date.formatted(.dateTime.month(.wide).locale(Locale(identifier: "en_US")))
        // The mood rows take turns between the listener's languages.
        let l = chosen[slot % chosen.count]
        func language(_ name: String) -> (String, [String]) {
            switch name {
            case "Hindi": ("Bollywood", ["bollywood hit songs", "new bollywood songs \(year)", "bollywood romantic songs", "bollywood dance songs", "bollywood 2000s songs"])
            case "English": ("English pop", ["english pop hit songs", "new english songs \(year)", "english love songs", "english dance hits", "2010s pop songs"])
            case "Urdu": ("Urdu", ["urdu songs", "coke studio pakistan songs", "pakistani drama ost songs", "urdu ghazal", "new pakistani songs \(year)"])
            default: (name, ["\(name) hit songs", "new \(name) songs \(year)", "\(name) love songs", "\(name) party songs", "\(name) sad songs"])
            }
        }
        let others = ["Hindi", "Punjabi", "English"].filter { !chosen.contains($0) }
        let all: [(String, [String])] = [
            ("Trending songs", ["trending songs official video", "top songs this week", "viral songs \(year)", "most popular songs \(year)"]),
            ("New this month", ["new songs \(month) \(year)", "new \(l) songs \(month) \(year)", "latest \(l) songs", "new official video \(month) \(year)"]),
        ] + chosen.map(language) + [
            ("Romantic", ["\(l) romantic songs", "\(l) love songs", "new \(l) love songs", "\(l) wedding songs"]),
            ("Party", ["\(l) party songs", "\(l) dance songs", "\(l) dj songs", "\(l) club hits"]),
            ("Sad songs", ["\(l) sad songs", "\(l) heartbreak songs", "\(l) emotional songs", "\(l) breakup songs"]),
            ("90s hits", ["90s \(l) songs", "90s \(l) love songs", "best of 90s \(l)", "90s \(l) dance songs"]),
            ("Hip-hop", ["\(l) rap songs", "\(l) hip hop songs", "new \(l) rap \(year)", "best rap songs"]),
            ("Indie", ["\(l) indie songs", "indian indie songs", "indie pop songs", "new indie songs \(year)"]),
            ("Unplugged", ["\(l) unplugged songs", "\(l) acoustic songs", "\(l) acoustic cover", "\(l) live session"]),
        ] + others.map(language)
        return all.map { title, searches in
            // Two different searches at a time. Rows start at different places, so they don't all repeat together.
            let n = searches.count, start = slot + title.unicodeScalars.reduce(0) { $0 + Int($1.value) }, first = start % n, step = 1 + start / n % (n - 1)
            return .search(name: title, query: searches[first] + "|" + searches[(first + step) % n], songsOnly: true)
        }
    }

    /// Another order for every slot, the same until the next one.
    static func mixed(_ tracks: [Track], on date: Date = .now) -> [Track] {
        let slot = slot(date)
        func dice(_ track: Track) -> UInt64 { (String(slot) + track.id).utf8.reduce(14_695_981_039_346_656_037) { ($0 ^ UInt64($1)) &* 1_099_511_628_211 } }
        return tracks.map { ($0, dice($0)) }.sorted { $0.1 < $1.1 }.map(\.0)
    }
}
