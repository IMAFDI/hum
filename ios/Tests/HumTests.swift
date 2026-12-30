import XCTest
@testable import Hum

final class HumTests: XCTestCase {
    private func be(_ value: Int, _ count: Int = 4) -> [UInt8] {
        (0..<count).reversed().map { UInt8(truncatingIfNeeded: value >> ($0 * 8)) }
    }
    private func box(_ type: String, _ body: [UInt8]) -> [UInt8] { be(body.count + 8) + Array(type.utf8) + body }

    func testSegmentIndex() throws {
        let header = box("ftyp", [0, 0, 0, 0]) + box("moov", [1, 2, 3])
        let sidx = box("sidx", be(0) + be(1) + be(1000) + be(0) + be(5) + be(0, 2) + be(2, 2)
            + be(100) + be(10_000) + be(0) + be(50) + be(3_500) + be(0))
        let file = Data(header + sidx)

        let index = try SegmentIndex(parsing: file)
        let first = file.count + 5
        XCTAssertEqual(index.initLength, header.count)
        XCTAssertEqual(index.segments, [.init(offset: first, length: 100, duration: 10),
                                        .init(offset: first + 100, length: 50, duration: 3.5)])
        XCTAssertTrue(index.playlist(for: URL(string: "https://x.test/a")!).contains("#EXT-X-BYTERANGE:50@\(first + 100)"))

        XCTAssertThrowsError(try SegmentIndex(parsing: file.prefix(file.count - 1))) {
            XCTAssertEqual($0 as? SegmentIndex.ParseError, .needsMoreData(file.count))
        }
        XCTAssertThrowsError(try SegmentIndex(parsing: Data(header + box("mdat", [0])))) {
            XCTAssertEqual($0 as? SegmentIndex.ParseError, .notFragmented)
        }
    }

    private func tracks(_ ids: String) -> [Track] { ids.map { Track(id: "\($0)", title: "", artist: "", duration: 1) } }
    private func order(_ q: PlayQueue) -> String { q.entries.map(\.track.id).joined() }

    func testQueue() {
        var q = PlayQueue()
        q.start(tracks("abcd"), at: 1)
        q.playNext(tracks("x")[0])
        XCTAssertEqual(order(q), "abxcd")
        q.moveUpcoming(IndexSet(integer: 0), to: 3)
        XCTAssertEqual(order(q), "abcdx")
        q.removeUpcoming(IndexSet(integer: 2))
        XCTAssertEqual(order(q), "abcd")

        q.toggleShuffle()
        XCTAssertEqual(q.current?.id, "b")
        XCTAssertEqual(q.upcoming.count, 3)
        q.toggleShuffle()
        XCTAssertEqual(order(q), "abcd")
        XCTAssertEqual(q.current?.id, "b")

        XCTAssertTrue(q.advance(automatically: true))
        XCTAssertTrue(q.advance(automatically: true))
        XCTAssertFalse(q.advance(automatically: true))
        q.repeatMode = .one
        XCTAssertEqual(q.following?.id, "d")
        XCTAssertTrue(q.advance(automatically: true))
        XCTAssertEqual(q.current?.id, "d")
        q.repeatMode = .all
        XCTAssertTrue(q.advance(automatically: false))
        XCTAssertEqual(q.current?.id, "a")
    }

    func testParsingSkipsLiveStreams() {
        func video(_ id: String, _ length: String?) -> [String: Any] {
            var v: [String: Any] = ["videoId": id, "title": ["runs": [["text": "T"]]], "shortBylineText": ["simpleText": "A"]]
            v["lengthText"] = length.map { ["simpleText": $0] }
            return ["videoRenderer": v]
        }
        let found = YouTubeAPI.tracks(in: ["x": [video("a", "1:02:03"), video("live", nil)]], renderer: "videoRenderer")
        XCTAssertEqual(found, [Track(id: "a", title: "T", artist: "A", duration: 3723)])
    }

    @MainActor func testLibraryPersists() throws {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json")
        let library = Library(file: file), track = tracks("a")[0]
        library.toggleLike(track)
        library.createPlaylist(named: " Trip ", with: track)
        library.played(track)
        let reloaded = Library(file: file)
        XCTAssertEqual(reloaded.liked, [track])
        XCTAssertEqual(reloaded.playlists.first?.name, "Trip")
        XCTAssertEqual(reloaded.history, [track])
    }

    func testCleanTitles() {
        func check(_ title: String, _ channel: String, _ name: String, _ artist: String, _ tag: String? = nil, duration: Double = 240, line: UInt = #line) {
            XCTAssertEqual(TitleCleaner.clean(title: title, channel: channel, duration: duration), CleanTitle(name: name, artist: artist, tag: tag), line: line)
        }
        check("Rick Astley - Never Gonna Give You Up (Official Video) (4K Remaster)", "Rick Astley", "Never Gonna Give You Up", "Rick Astley")
        check("Channa Mereya - 8K/4K Music Video | Arijit Singh | Ranbir Kapoor", "Sony Music India", "Channa Mereya", "Arijit Singh")
        check("Ae Ajnabee (Official Music Video) - Aditya Rikhari, Ravator | Coke Studio Bharat", "Coke Studio India and 3 more", "Ae Ajnabee", "Aditya Rikhari, Ravator")
        check("Coke Studio | Season 14 | Pasoori | Ali Sethi x Shae Gill", "Coke Studio Pakistan", "Pasoori", "Ali Sethi x Shae Gill")
        check("CALIFORNIA LOVE (Official Video) Cheema Y | Gur Sidhu", "Brown Town Music", "California Love", "Cheema Y")
        check("Thodi Der 🎧 | Farhan Saeed & Shreya Ghoshal | Slowed & Reverb", "Musicvx4", "Thodi Der", "Farhan Saeed & Shreya Ghoshal", "Slowed")
        check("Love Song", "Adele - Topic", "Love Song", "Adele")
        check("Best Of Dance Hits 8K (Video Jukebox) | Non Stop Songs", "T-Series", "Best Of Dance Hits", "T-Series", "Mix", duration: 4200)
        check("Son's Abuse, Ram vs Krishna | Podcast", "Hindi Rush", "Son's Abuse, Ram vs Krishna", "Hindi Rush", "Podcast", duration: 5200)
        check("Guru Randhawa: High Rated Gabru (Official Video)", "T-Series", "High Rated Gabru", "Guru Randhawa")
        check("नशे सी चढ़ गई पूरा वीडियो गाना | बेफिक्रे", "YRF", "नशे सी चढ़ गई", "YRF")
        check("The Humma Song (From \"OK Jaanu\")", "A. R. Rahman", "The Humma Song", "A. R. Rahman")
        check("AFGHAN JALEBI (FILM VERSION)", "Akhtar Chanal Zahri", "Afghan Jalebi", "Akhtar Chanal Zahri")
        check("Afghan Jalebi (Video) Lyrics", "Some Uploader", "Afghan Jalebi", "Some Uploader")
        check("GURU RANDHAWA - PAN INDIA - MV - BHUSHAN KUMAR", "T-Series", "Pan India", "Guru Randhawa")
        check("Kya Baat Ay | Harrdy Sandhu", "Anuv Jain and Sony Music India", "Kya Baat Ay", "Anuv Jain")
        check("Harrdy Sandhu - Kya Baat Ay | Jaani", "Sony Music", "Kya Baat Ay", "Harrdy Sandhu")
        check("GURU RANDHAWA-PAN INDIA Full Video Song | Husn Rakane Tera Pan India", "Hitesh Agarwal", "Pan India", "Guru Randhawa")
        check("(Official Video)", "X", "(Official Video)", "X") // nothing left: keep YouTube's title
    }

    /// Real titles. These were wrong in 1.0.
    func testBetterNames() {
        func check(_ title: String, _ channel: String, _ name: String, _ artist: String, duration: Double = 240) {
            let clean = TitleCleaner.clean(title: title, channel: channel, duration: duration)
            XCTAssertEqual([clean.name, clean.artist], [name, artist], title)
        }
        for minutes in [10.0, 40] {
            check("Quran 13   Surah Ar Ra'd سورة الرعد   Sheikh Omar Al Harun - With English Translation", "Some Channel", "Quran 13 Surah Ar Ra'd", "Sheikh Omar Al Harun", duration: minutes * 60)
        }
        check("Tafseer Surah An Naba | سورة النبأ | Dars-2 | Shaykh Omar Al Harun حفظه الله", "Some Channel", "Tafseer Surah An Naba, Dars-2", "Shaykh Omar Al Harun", duration: 5700)
        check("Omar Al Harun - Surah Ar Rahman", "The Word", "Surah Ar Rahman", "Omar Al Harun")
        check("Imagine Dragons - Birds (Animated Video)", "ImagineDragonsVEVO", "Birds", "Imagine Dragons")
        check("Surah 36 - Yasin", "The Word", "Surah 36 - Yasin", "The Word")
        check("What is patience? - Hafiz Omar Harun", "Some Channel", "What is patience?", "Hafiz Omar Harun")
        check("001 A Good Topic Shaikh Omar Al Harun Hafizahullah 03/05/2020", "Some Channel", "001 A Good Topic", "Shaikh Omar Al Harun")
        check("\"Good Manners\" Shaikh Omar Al Harun Hafizahullah 24/08/2020", "Some Channel", "Good Manners", "Shaikh Omar Al Harun")
        check("Aastha Gill - Buzz feat Badshah | Priyank Sharma | Official Music Video", "Sony Music India", "Buzz", "Aastha Gill")
        XCTAssertFalse(Track(id: "u", title: "Tumhe Dillagi | Ustad Nusrat Fateh Ali Khan", artist: "OSA", duration: 500).isSpoken)
        // A name in the middle of a sentence isn't the speaker, and ﷺ is never dropped.
        check("Can Maulana Omar give a lecture here | Someone", "Answers", "Can Maulana Omar give a lecture here", "Answers")
        XCTAssertTrue(TitleCleaner.clean(title: "The Prophet ﷺ on patience by Shaikh Omar Harun", channel: "X", duration: 300).name.contains("ﷺ"))
        check("Twilight - Chapter 1: First Sight (Audiobook)", "Jae Reads", "Twilight - Chapter 1: First Sight (Audiobook)", "Jae Reads")
        check("Shayad - Love Aaj Kal | Kartik | Sara | Arushi | Pritam | Arijit Singh", "Sony Music India", "Shayad", "Arijit Singh")
        check("Jhol | Coke Studio Pakistan | Season 15 | Maanu x Annural Khalid", "Coke Studio Pakistan", "Jhol", "Maanu x Annural Khalid")
        check("KHAAB | AKHIL | PARMISH VERMA |  PUNJABI SONG 2025 | CROWN RECORDS", "Crown Records", "Khaab", "Akhil")
        check("Tu Hi Haqeeqat - Slowed + Reverb + Lofi - AkduWave", "AkduWave", "Tu Hi Haqeeqat", "AkduWave")
        check("Joe Rogan Experience #2506 - Michelle Thaller", "PowerfulJRE", "Joe Rogan Experience #2506 - Michelle Thaller", "PowerfulJRE", duration: 9452)
        XCTAssertTrue(Track(id: "q", title: "Quran 1 Surah Al Faatiha", artist: "X", duration: 44).isSpoken)
        XCTAssertFalse(Track(id: "s", title: "Ed Sheeran - Perfect", artist: "Ed Sheeran", duration: 280).isSpoken)
    }

    /// What repeats in a playlist isn't the name.
    func testNamesFromAPlaylist() {
        func names(_ titles: [String], _ channel: String) -> [String] {
            TitleCleaner.clean(list: titles.map { (title: $0, channel: channel, duration: 300) }).map { $0.name + " / " + $0.artist }
        }
        XCTAssertEqual(names(["Al-Fatiha (The Opening)", "Al-Baqarah (The Cow)", "Al-'Imran", "An-Nisa'", "Al-Ma'idah"].enumerated().map { "Quran with Urdu Translate / Surah 00\($0 + 1) - \($1)" }, "Islam").first,
                       "Surah 001 - Al-Fatiha (The Opening) / Islam")
        XCTAssertEqual(names(["Beard Is Beautiful", "Patience", "Lying about People", "Good Manners", "Fajr"].map { $0 + " - Omar Ibn Harun" }, "Some Channel")[1], "Patience / Omar Ibn Harun")
    }

    @MainActor func testRenaming() async throws {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json"), track = Track(id: "rename-me", title: "Warning (Official Video)", artist: "Gem Tunes", duration: 200)
        Library(file: file).rename(track, to: .init(name: "Warning", artist: "Masoom Sharma"))
        XCTAssertEqual([track.name, track.by], ["Warning", "Masoom Sharma"])
        let library = Library(file: file) // reopened
        XCTAssertTrue(library.isRenamed(track))
        XCTAssertEqual(track.by, "Masoom Sharma")
        library.rename(track, to: nil)
        XCTAssertEqual(track.by, "Gem Tunes")
        // A playlist's names arrive on their own.
        library.playlists = [Playlist(name: "Talks", tracks: (1...5).map { Track(id: "talk\($0)", title: "Topic \($0) day - Omar Ibn Harun", artist: "Some Channel", duration: 300) })]
        for _ in 0..<50 where Names.shared["talk1"] == nil { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(library.playlists[0].tracks[0].name, "Topic 1 day")
    }

    @MainActor func testUpdates() throws {
        XCTAssertTrue(Updates.isNewer("1.10.0", than: "1.9.2"))
        XCTAssertFalse(Updates.isNewer("1.1.0", than: "1.1.0"))
        XCTAssertFalse(Updates.isNewer("1.0.0", than: "1.1.0"))
        let store = try XCTUnwrap(UserDefaults(suiteName: "updates-\(UUID())"))
        store.set(Data(#"{"tag_name":"v99.0.0","html_url":"https://example.com/new"}"#.utf8), forKey: "updateFound")
        let updates = Updates(store: store)
        XCTAssertEqual(updates.available?.version, "99.0.0")
        updates.dismiss()
        XCTAssertNil(Updates(store: store).available)
    }

    func testVersionsOfASong() {
        func song(_ id: String, _ title: String, _ artist: String) -> Track { Track(id: id, title: title, artist: artist, duration: 200) }
        let groups = SongGroup.make(from: [song("1", "Sahiba (Live)", "Meera Sol"), song("2", "Kites", "Anvi K"), song("3", "Meera Sol - Sahiba (Official Video)", "Meera Sol"),
                                           song("4", "Sahiba (Slowed)", "Night Uploads"), song("5", "Sahiba", "Another Singer"), song("6", "Sahiba", "Some Records")])
        // The plain version stands for the others. A second artist with a song of that name stays apart.
        XCTAssertEqual(groups.map { [$0.main.id] + $0.others.map(\.id) }, [["3", "1", "4", "6"], ["2"], ["5"]])
    }

    func testArtistOfASearch() {
        func channel(_ name: String, _ isArtist: Bool) -> YouTubeAPI.Channel { .init(name: name, photo: nil, isArtist: isArtist) }
        let channels = [channel("Meera Sol Fans", false), channel("Meera Sol", true), channel("Meera", true)]
        XCTAssertEqual(SearchSession.artists(for: "meera sol songs", in: channels).0, "Meera Sol")
        XCTAssertEqual(SearchSession.artists(for: "imagine dragons", in: [channel("ImagineDragons", true)]).0, "Imagine Dragons")
        XCTAssertNil(SearchSession.artists(for: "rainy day playlist", in: channels).0)
        XCTAssertEqual(SearchSession.artists(for: "arijit singh", in: []).0, "Arijit Singh") // from the guide
        XCTAssertEqual(["3 weeks ago", "1 day ago", "2 years ago", "Streamed 5 months ago"].map(ArtistInfo.days), [21, 1, 730, 150])
    }

    func testPlaylistsInASearch() throws {
        let json = #"{"a":[{"lockupViewModel":{"contentId":"PL123","contentImage":{"thumbnailViewModel":{"image":{"sources":[{"url":"https://i.ytimg.com/vi/qyzam8okDi8/hq720.jpg?x"}]}},"b":{"thumbnailBadgeViewModel":{"text":"1,203 videos"}}},"metadata":{"lockupMetadataViewModel":{"title":{"content":"Best of"},"metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"Sol Fans"}}]}]}}}}}},{"lockupViewModel":{"contentId":"RDxyz","metadata":{"lockupMetadataViewModel":{"title":{"content":"Mix"}}}}}]}"#
        let lists = YouTubeAPI.playlists(in: try JSONSerialization.jsonObject(with: Data(json.utf8)))
        XCTAssertEqual(lists.map(\.id), ["PL123"])
        XCTAssertEqual(lists.first?.note, "1203 songs, Sol Fans")
        XCTAssertEqual(lists.first?.cover?.id, "qyzam8okDi8")
    }

    func testMoodMixesChangeDaily() {
        let artists = ["A", "B", "C", "D", "E", "F"], today = Date(timeIntervalSince1970: 1_800_000_000)
        func query(_ name: String, _ date: Date, _ from: [String]) -> String { if case .search(_, let q, _) = Recommender.mood(name, artists: from, language: "Hindi", on: date) { q } else { "" } }
        XCTAssertNotEqual(query("Slow Morning", today, artists), query("Slow Morning", today + 86400, artists))
        XCTAssertEqual(Catalog.parts(query("Slow Morning", today, artists)).count, 3)
        XCTAssertTrue(Set(Catalog.parts(query("Slow Morning", today, artists)).prefix(2).map { $0.prefix(1) }).isDisjoint(with: Catalog.parts(query("Fast Lane", today, artists)).prefix(2).map { $0.prefix(1) }))
        XCTAssertEqual(query("Fast Lane", today, []), "Hindi high energy songs")
    }

    func testMusicRows() {
        let now = Date(timeIntervalSince1970: 1_800_000_000), rows = MusicRows.rows(languages: ["Urdu", "Hindi"], on: now), later = MusicRows.rows(languages: ["Urdu", "Hindi"], on: now + 6 * 3600)
        func parts(_ s: TrackSource) -> (String, [String]) { if case .search(let name, let query, _) = s { (name, Catalog.parts(query)) } else { ("", []) } }
        // The titles stay, the listener's languages come first, and every row searches for something else.
        XCTAssertEqual(rows.map { parts($0).0 }, later.map { parts($0).0 })
        XCTAssertEqual(rows.prefix(4).map { parts($0).0 }, ["Trending songs", "New this month", "Urdu", "Bollywood"])
        XCTAssertGreaterThan(rows.count, 12)
        for (a, b) in zip(rows, later) { XCTAssertEqual(Set(parts(a).1).count, 2); XCTAssertNotEqual(parts(a).1, parts(b).1) }
        XCTAssertFalse(YouTubeAPI.isSingleSong(Track(id: "c", title: "Most Streamed Indian Songs 2026 | Top 50", artist: "Music Styles", duration: 300)))
        XCTAssertTrue(YouTubeAPI.isSingleSong(Track(id: "d", title: "Amber (Official Video) | Latest Punjabi Songs 2026", artist: "Dreams", duration: 200)))
        let songs = (0..<20).map { Track(id: "\($0)", title: "S\($0)", artist: "A", duration: 200) }
        XCTAssertEqual(MusicRows.mixed(songs, on: now), MusicRows.mixed(songs, on: now + 60))
        XCTAssertNotEqual(MusicRows.mixed(songs, on: now), MusicRows.mixed(songs, on: now + 6 * 3600))
    }

    func testAnotherDailyMix() {
        let pool = (0..<120).map { TasteModel.Candidate(track: Track(id: "\($0)", title: "Song \($0) x", artist: "Artist \($0 % 20)", duration: 200), hits: 1, reason: "") }
        let model = TasteModel(taste: Taste(), plays: [], skips: [], liked: [])
        let first = Set(model.pick(30, from: pool, known: 7).map(\.id)), again = model.pick(30, from: pool, known: 7, avoiding: Set(pool.filter { first.contains($0.track.id) }.map { TasteModel.song($0.track) }), salt: 5)
        XCTAssertEqual(again.count, 30)
        XCTAssertTrue(first.isDisjoint(with: again.map(\.id)))
    }

    func testLinks() {
        XCTAssertEqual(YouTubeLink("https://youtu.be/dQw4w9WgXcQ?si=abc")?.video, "dQw4w9WgXcQ")
        XCTAssertEqual(YouTubeLink("https://music.youtube.com/playlist?list=PLabc&si=x")?.playlist, "PLabc")
        XCTAssertEqual(YouTubeLink("m.youtube.com/watch?v=abc&list=PL1")?.playlist, "PL1")
        XCTAssertNil(YouTubeLink("https://www.youtube.com/watch?v=abc&list=RDabc")?.playlist)
        XCTAssertNil(YouTubeLink("https://example.com/watch?v=abc"))
        XCTAssertNil(YouTubeLink("https://notyoutube.com/watch?v=abc"))
        XCTAssertNil(YouTubeLink("arijit singh songs"))
    }

    /// The format saved by the first version of the app.
    @MainActor func testOpensOldLibrary() throws {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json")
        let track = #"{"id":"a","title":"Paper Boats","artist":"Kabir","duration":200}"#
        try Data(#"{"liked":[\#(track)],"history":[\#(track)],"playlists":[{"id":"\#(UUID())","name":"Trip","tracks":[\#(track)]}]}"#.utf8).write(to: file)
        let library = Library(file: file)
        XCTAssertEqual(library.liked.count, 1)
        XCTAssertEqual(library.playlists.first?.name, "Trip")
        library.createPlaylist(named: "New")
        XCTAssertEqual(library.recentlyAdded.map(\.id), library.playlists.map(\.id.uuidString) + ["a"])
        XCTAssertEqual(library.artists.map(\.name), ["Kabir"])
    }

    func testLyrics() throws {
        let lrc = "[ar:Someone]\n[00:12.00] One\n[00:20.50]Two\n[00:30.00][01:00.00] Again\n[00:40.00]\n"
        let lyrics = try XCTUnwrap(Lyrics.parse(lrc))
        XCTAssertEqual(lyrics.lines.map(\.text), ["One", "Two", "Again", "♪", "Again"])
        XCTAssertNil(lyrics.index(at: 5))
        XCTAssertEqual(lyrics.index(at: 25), 1)
        XCTAssertEqual(lyrics.index(at: 500), 4)

        let track = Track(id: "a", title: "Sahiba", artist: "Aditya Rikhari", duration: 184)
        func hit(_ name: String, _ duration: Double) -> LyricsStore.Hit { .init(trackName: name, duration: duration, plainLyrics: "Words", syncedLyrics: lrc) }
        XCTAssertEqual(LyricsStore.best([hit("Sahiba", 185)], for: track, sameArtist: true)?.isTimed, true)
        // A video with a long intro: right words, wrong timing.
        XCTAssertEqual(LyricsStore.best([hit("Sahiba", 160)], for: track, sameArtist: true)?.isTimed, false)
        XCTAssertNil(LyricsStore.best([hit("Sahiba", 160)], for: track, sameArtist: false))
        XCTAssertNil(LyricsStore.best([hit("Another Song", 184)], for: track, sameArtist: true))
    }

    @MainActor func testOnRepeatAndArtists() {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json")
        let library = Library(file: file)
        func song(_ id: String, _ artist: String) -> Track { Track(id: id, title: "Song \(id)", artist: artist, duration: 200) }
        for _ in 0..<9 { library.counted(song("old", "Old Singer"), at: .now.addingTimeInterval(-40 * 86400)) }
        for (id, plays) in [("a", 2), ("b", 5), ("c", 3)] { for _ in 0..<plays { library.counted(song(id, "Kabir")) } }
        XCTAssertTrue(library.onRepeat.isEmpty) // three songs are too few to show
        for _ in 0..<4 { library.counted(song("d", "T-Series")) }
        library.counted(song("once", "Meera"))
        XCTAssertEqual(library.onRepeat.map(\.track.id), ["b", "d", "c", "a"])
        XCTAssertEqual(library.topArtists.map(\.name), ["Kabir", "Meera"]) // a film label is not an artist
        XCTAssertEqual(Library(file: file).onRepeat.first?.plays, 5)
        XCTAssertEqual(song("x", "Ali Sethi x Shae Gill").leadArtist, "Ali Sethi")
        XCTAssertEqual(song("x", "Xavi").leadArtist, "Xavi")
        XCTAssertEqual(song("x", "Daddy Yankee and Diljit Dosanjh").leadArtist, "Daddy Yankee")
        XCTAssertEqual(song("x", "Florence and the Machine").leadArtist, "Florence and the Machine")
    }

    func testMoments() {
        XCTAssertEqual([4, 5, 11, 17, 21, 0].map(RightForNow.Moment.init(hour:)), [.night, .morning, .day, .evening, .night, .night])
    }

    private func song(_ id: String, _ title: String, _ artist: String) -> Track { Track(id: id, title: title, artist: artist, duration: 200) }

    func testSuggestionsFollowTaste() {
        let now = Date.now
        var taste = Taste(artists: ["Meera Sol", "Kabir Rao", "Isha Dey", "Arjun Vale"])
        func model(plays: [TasteModel.Event] = [], skips: [TasteModel.Event] = []) -> TasteModel { TasteModel(taste: taste, plays: plays, skips: skips, liked: [], now: now) }
        var pool: [TasteModel.Candidate] = []
        for (a, artist) in taste.artists.enumerated() { for n in 0..<10 { pool.append(.init(track: song("k\(a)-\(n)", "Known \(a) \(n)", artist), hits: 1, reason: "")) } }
        for n in 0..<40 { pool.append(.init(track: song("n\(n)", "Fresh \(n)", "Newcomer \(n)"), hits: 1, reason: "Goes well with X")) }

        for balance in Taste.Balance.allCases {
            let list = model().pick(20, from: pool, known: balance.known)
            XCTAssertEqual(list.count, 20)
            XCTAssertEqual(list.filter { $0.track.id.hasPrefix("k") }.count, balance.known * 2, "\(balance)")
            for start in 0...10 { // no artist more than twice in any ten
                XCTAssertLessThanOrEqual(Dictionary(grouping: list[start..<start + 10], by: \.track.by).values.map(\.count).max()!, 2)
            }
        }
        XCTAssertEqual(model().pick(20, from: pool, known: 7), model().pick(20, from: pool, known: 7)) // the same all day
        XCTAssertEqual(model().pick(5, from: pool, known: 10).first?.reason.hasPrefix("Because you like"), true)

        // One song, uploaded twice.
        let twice = [song("1", "Sahiba", "Meera Sol"), song("2", "Sahiba (Lyrics)", "Meera Sol")].map { TasteModel.Candidate(track: $0, hits: 1, reason: "") }
        XCTAssertEqual(model().pick(5, from: twice, known: 7).count, 1)

        // "Not for me"
        taste.hiddenArtists = ["Kabir Rao"]; taste.hiddenTracks = [song("x", "Fresh 3", "Newcomer 3")]
        let shown = model().pick(100, from: pool, known: 5).map(\.track)
        XCTAssertFalse(shown.contains { $0.by == "Kabir Rao" || $0.id == "n3" })
        XCTAssertTrue(shown.contains { $0.id == "n4" })
    }

    func testLearning() {
        let now = Calendar.current.startOfDay(for: .now).addingTimeInterval(12 * 3600) // noon, so nothing counts as late at night
        func events(_ track: Track, _ count: Int, finished: Bool? = nil, daysAgo: Double = 1) -> [TasteModel.Event] {
            (0..<count).map { .init(track: track, at: now.addingTimeInterval(-daysAgo * 86400 - Double($0)), finished: finished) }
        }
        let loved = song("a", "Paper Boats", "Kabir Rao"), picked = song("b", "Rooftop", "Meera Sol"), remix = song("c", "Neon (Remix)", "Tape Delay")
        var taste = Taste(artists: ["Meera Sol"])
        let plays = events(loved, 8, finished: true), skips = events(picked, 6) + events(remix, 5)
        var model = TasteModel(taste: taste, plays: plays, skips: skips, liked: [], now: now)
        // Listening overtakes what was picked in the setup.
        XCTAssertEqual(model.artists.first?.name, "Kabir Rao")
        XCTAssertLessThan(model.weights["meerasol"]!, 0)
        XCTAssertEqual(model.seeds(8), [loved])
        XCTAssertEqual(Set(model.facts.map(\.title)), ["You finish most Kabir Rao songs", "You often skip Meera Sol", "You often skip Tape Delay", "You skip remixes early"])
        // Forgetting one thing leaves the rest.
        taste.forgotten["artist:meerasol"] = now
        model = TasteModel(taste: taste, plays: plays, skips: skips, liked: [], now: now)
        XCTAssertEqual(model.weights["meerasol"], 3)
        XCTAssertEqual(model.facts.count, 3)
        taste.forgotten["everything"] = now
        model = TasteModel(taste: taste, plays: plays, skips: skips, liked: [], now: now)
        XCTAssertTrue(model.facts.isEmpty && model.seeds(8).isEmpty)
        // Old listening counts less.
        let old = TasteModel(taste: Taste(), plays: events(loved, 4, daysAgo: 22) + events(picked, 4), skips: [], liked: [], now: now)
        XCTAssertEqual(old.weights["kabirrao"]! * 2, old.weights["meerasol"]!, accuracy: 0.01)
    }

    @MainActor func testTasteIsSaved() {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json"), library = Library(file: file), track = song("a", "Paper Boats", "Kabir Rao")
        XCTAssertFalse(library.taste.isSetUp)
        library.taste.languages = ["Hindi"]; library.taste.hiddenArtists = ["Kabir Rao"]
        library.counted(track); library.finished(track); library.skipped(track)
        XCTAssertEqual(Library(file: file).taste, library.taste)
        XCTAssertTrue(library.visible([track]).isEmpty)
        library.taste.hiddenArtists = []
        XCTAssertEqual(library.visible([track]), [track])
    }

    func testArtistGuide() {
        let start = ArtistGuide.start(for: ["Hindi", "Punjabi"])
        XCTAssertEqual(start.prefix(2), ["Arijit Singh", "Diljit Dosanjh"])
        XCTAssertEqual(Set(start).count, 15)
        XCTAssertEqual(ArtistGuide.similar(to: "Diljit Dosanjh", excluding: ["Karan Aujla"]), ["AP Dhillon", "Shubh"])
        XCTAssertTrue(ArtistGuide.languages.allSatisfy { ArtistGuide.groups[$0.name] != nil })
        XCTAssertTrue(ArtistGuide.matching("shreya").contains("Shreya Ghoshal"))
    }

    /// Crashed in optimised builds. Run this suite with -configuration Release too.
    func testParallelDownloads() async {
        for round in 0..<100 {
            let seeds = (0..<5).map { song("\(round)-\($0)", "A title long enough to live on the heap \($0)", "An artist long enough too \($0)") }
            let results = await Recommender.fetch(seeds.map { seed in {
                try await Task.sleep(for: .microseconds(Int.random(in: 1...500)))
                if seed.id.hasSuffix("3") { throw URLError(.timedOut) }
                return Array(repeating: seed, count: 25)
            } })
            for (seed, result) in zip(seeds, results) { XCTAssertEqual((try? result.get())?.first, seed.id.hasSuffix("3") ? nil : seed) }
        }
    }

    func testGate() async throws {
        actor Counter { var now = 0, most = 0; func enter() { now += 1; most = max(most, now) }; func leave() { now -= 1 } }
        let gate = Gate(limit: 3, store: nil), counter = Counter()
        try await withThrowingTaskGroup(of: Void.self) { group in
            for _ in 0..<12 { group.addTask { try await gate.run { await counter.enter(); try await Task.sleep(for: .milliseconds(10)); await counter.leave() } } }
            try await group.waitForAll()
        }
        let most = await counter.most
        XCTAssertEqual(most, 3)

        do { try await gate.check(403); XCTFail() } catch { XCTAssertTrue(error is Gate.Refusal) }
        let wait = await gate.pausedUntil.timeIntervalSinceNow
        XCTAssertEqual(wait, 600, accuracy: 5)
        // Optional work stops. What the listener asks for is still tried.
        do { try await Gate.$isOptional.withValue(true) { try await gate.run {} }; XCTFail() } catch { XCTAssertTrue(error is Gate.Refusal) }
        try await gate.run {}
        try await gate.check(200)
        let isPaused = await gate.isPaused
        XCTAssertFalse(isPaused)
    }

    private var spotify: URL { Bundle(for: Self.self).url(forResource: "spotify", withExtension: "zip")! }

    func testSpotifyArchive() throws {
        let archive = try SpotifyArchive(files: [spotify])
        XCTAssertEqual(archive.playlists.map(\.name), ["Road Trip", "रात के गाने"])
        XCTAssertEqual(archive.playlists[0].songs, [.init(title: "Never Gonna Give You Up", artist: "Rick Astley"), .init(title: "Channa Mereya", artist: "Arijit Singh")])
        XCTAssertEqual(archive.liked.map(\.title), ["Together Forever", "Husn"])
        // Twelve plays in 2019 count less than nine this year. The short history repeats the long one, so it's ignored.
        XCTAssertEqual(archive.artists.map(\.name), ["Rick Astley", "Arijit Singh"])
        XCTAssertEqual(archive.artists.map(\.plays), [9, 12])
        XCTAssertEqual(archive.top.first?.song.title, "Tum Hi Ho")
        XCTAssertEqual(archive.years, 2019...2026)
        XCTAssertEqual(archive.lengths[.init(title: "Tum Hi Ho", artist: "Arijit Singh")], 262)

        // Only files with music are ever opened.
        XCTAssertEqual(try ZipArchive(Data(contentsOf: spotify)).entries.filter { SpotifyArchive.isMusic($0.name) }.count, 4)
        for name in ["Payments.json", "Identity.json", "StreamingHistory_podcast_0.json", "__MACOSX/Playlist1.json", "Playlist1.txt"] { XCTAssertFalse(SpotifyArchive.isMusic(name)) }

        for (title, tidy) in [("Yellow - Live in Paris", "Yellow (Live)"), ("Kesariya - From \"Brahmastra\"", "Kesariya"), ("Peaches (feat. Daniel Caesar)", "Peaches"), ("Jean-Luc - Song", "Jean-Luc - Song"), ("Halo", "Halo")] {
            XCTAssertEqual(SpotifyArchive.tidy(title), tidy)
        }
    }

    func testBrokenArchives() throws {
        let whole = try Data(contentsOf: spotify)
        func open(_ data: Data) throws -> SpotifyArchive {
            let file = URL.temporaryDirectory.appending(path: "\(UUID()).zip")
            try data.write(to: file)
            return try SpotifyArchive(files: [file])
        }
        XCTAssertThrowsError(try open(Data("not a zip at all, only some words here".utf8)))
        XCTAssertThrowsError(try open(Data()))
        XCTAssertThrowsError(try open(whole.prefix(whole.count / 2)))
        // Damage anywhere may give an error or less music, but never a crash.
        for i in stride(from: 0, to: whole.count, by: 7) { var data = whole; data[i] ^= 0xff; _ = try? open(data) }
    }

    @MainActor func testMoving() throws {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json"), library = Library(file: file), archive = try SpotifyArchive(files: [spotify])
        library.move(archive, playlists: [0, 1], liked: true, history: true, leavingOut: ["Arijit Singh"])
        XCTAssertEqual(library.playlists.map(\.name), ["Road Trip", "रात के गाने"])
        XCTAssertEqual(library.liked.count, 2)
        XCTAssertTrue(library.liked.allSatisfy(\.needsMatch))
        XCTAssertEqual(library.taste.artists, ["Rick Astley"])
        XCTAssertGreaterThan(library.model.weights["rickastley"]!, 6)
        XCTAssertNil(library.model.weights["arijitsingh"])
        XCTAssertTrue(library.onRepeat.isEmpty && library.history.isEmpty)
        XCTAssertTrue(library.model.seeds(8).isEmpty) // nothing with a video yet

        // Playing a song gives it its video everywhere, and a second import keeps it.
        let wanted = library.playlists[0].tracks[0], video = Track(id: "dQw4w9WgXcQ", title: wanted.title, artist: wanted.artist, duration: 213)
        library.match(wanted, with: video)
        XCTAssertEqual(library.playlists[0].tracks.first, video)
        XCTAssertEqual(library.wanted(for: video), wanted)
        library.move(archive, playlists: [0], liked: true, history: false, leavingOut: [])
        XCTAssertEqual(library.playlists.count, 2)
        XCTAssertEqual(library.playlists[0].tracks.first, video)
        XCTAssertEqual(library.liked.count, 2)
        // "Wrong Song?"
        let other = Track(id: "other", title: wanted.title, artist: wanted.artist, duration: 200)
        library.match(wanted, with: other)
        XCTAssertEqual(Library(file: file).playlists[0].tracks.first, other)
        XCTAssertEqual(library.wanted(for: other), wanted)

        library.taste.forgotten["everything"] = .now
        XCTAssertEqual(library.model.weights["rickastley"], 5) // the pick and one liked song, not the history
    }

    func testMatching() {
        let wanted = Track(wanted: "Channa Mereya", by: "Arijit Singh", duration: 289)
        func video(_ id: String, _ title: String, _ channel: String, _ duration: Double) -> Track { Track(id: id, title: title, artist: channel, duration: duration) }
        let found = [video("lofi", "Channa Mereya (Lofi) | Arijit Singh", "Lofi World", 289), video("other", "Channa Mereya", "Cover Kid", 200),
                     video("mix", "Arijit Singh Jukebox | Channa Mereya and more", "Hits", 3600), video("right", "Channa Mereya - Full Video | Arijit Singh | Ranbir", "Sony Music India", 290),
                     video("wrong", "Something Else", "Nobody", 289)]
        let ranked = Matcher.rank(found, for: wanted)
        XCTAssertEqual(ranked.first?.track.id, "right")
        XCTAssertGreaterThanOrEqual(ranked.first!.score, 4)
        XCTAssertLessThan(Matcher.rank([found[4]], for: wanted)[0].score, 4)
        // A live version is right when that's what was in the playlist.
        let live = Track(wanted: "Channa Mereya (Live)", by: "Arijit Singh")
        XCTAssertEqual(Matcher.rank(found + [video("live", "Channa Mereya (Live) - Arijit Singh", "MTV", 320)], for: live).first?.track.id, "live")
    }

    /// Timings as they really are on lrclib.net for the song (233 s) and its music video (264 s).
    func testLyricsForMusicVideos() {
        func hit(_ length: Double, from first: Double, _ name: String = "Shape of You") -> LyricsStore.Hit {
            .init(trackName: name, duration: length, plainLyrics: "Words", syncedLyrics: (0..<8).map { String(format: "[00:%05.2f] Line %d", first + Double($0) * 4, $0) }.joined(separator: "\n"))
        }
        func track(_ title: String, _ length: Double) -> Track { Track(id: "a", title: title, artist: "Ed Sheeran", duration: length) }
        let song = [hit(233, from: 9.9), hit(234, from: 9.7), hit(234, from: 9.8), hit(234, from: 9.9)]
        let video = track("Shape of You", 264)

        // The right recording: follow along.
        XCTAssertEqual(LyricsStore.best(song, for: track("Shape of You", 233), sameArtist: true)?.isTimed, true)
        // An entry with the video's length but the song's times would run ahead of the video.
        let labelled = LyricsStore.best(song + [hit(264, from: 9.9), hit(264, from: 9.9)], for: video, sameArtist: true)
        XCTAssertEqual(labelled?.isTimed, false)
        XCTAssertEqual(labelled?.hasTimes, true) // can be lined up by hand
        // One that was really timed for the video is used.
        let retimed = LyricsStore.best(song + [hit(264, from: 9.9), hit(263, from: 15.8)], for: video, sameArtist: true)
        XCTAssertEqual(retimed?.isTimed, true)
        XCTAssertEqual(retimed?.lines.first?.time, 15.8)
        // As many entries for the shorter song as for the video: no way to tell, so it's left to the listener.
        XCTAssertEqual(LyricsStore.best([hit(253, from: 7.1), hit(253, from: 7.1), hit(264, from: 7.1), hit(264, from: 7.1)], for: video, sameArtist: true)?.isTimed, false)
        // Where entries disagree, the majority wins.
        XCTAssertEqual(LyricsStore.best(song + [hit(233, from: 21)], for: track("Shape of You", 233), sameArtist: true)?.lines.first?.time, 9.9)
        // Same length by chance, other tempo.
        XCTAssertEqual(LyricsStore.best(song, for: track("Shape of You (Slowed)", 233), sameArtist: true)?.isTimed, false)
        XCTAssertEqual(LyricsStore.best(song + [hit(280, from: 12, "Shape of You - Slowed")], for: track("Shape of You (Slowed)", 280), sameArtist: true)?.isTimed, true)
    }

    @MainActor func testLyricOffset() {
        let file = URL.temporaryDirectory.appending(path: "\(UUID()).json"), library = Library(file: file), track = song("a", "Believer", "Imagine Dragons")
        XCTAssertNil(library.lyricOffset(of: track))
        library.setLyricOffset(12.5, of: track)
        XCTAssertEqual(Library(file: file).lyricOffset(of: track), 12.5)
        library.setLyricOffset(nil, of: track)
        XCTAssertNil(library.lyricOffset(of: track))
    }
}
