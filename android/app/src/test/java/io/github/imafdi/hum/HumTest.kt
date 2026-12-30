package io.github.imafdi.hum

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The same checks as the iOS app's HumTests, so that both apps behave alike. */
class HumTest {
    private fun song(id: String, title: String, artist: String, duration: Double = 200.0) = Track(id, title, artist, duration)
    private fun tracks(ids: String) = ids.map { Track("$it", "", "", 1.0) }
    private fun order(q: PlayQueue) = q.entries.joinToString("") { it.track.id }
    private fun file() = File.createTempFile("hum", ".json").apply { delete(); deleteOnExit() }

    @Test fun queue() {
        var q = PlayQueue().start(tracks("abcd"), 1).playNext(tracks("x")[0])
        assertEquals("abxcd", order(q))
        q = q.moveUpcoming(0, 2)
        assertEquals("abcdx", order(q))
        q = q.removeUpcoming { it.track.id == "x" }
        assertEquals("abcd", order(q))

        q = q.toggleShuffle()
        assertEquals("b", q.current?.track?.id)
        assertEquals(3, q.upcoming.size)
        q = q.toggleShuffle()
        assertEquals("abcd", order(q))
        assertEquals("b", q.current?.track?.id)

        q = q.advance(true)!!.advance(true)!!
        assertNull(q.advance(true))
        q = q.copy(repeat = Repeat.ONE)
        assertEquals("d", q.following?.track?.id)
        assertEquals("d", q.advance(true)?.current?.track?.id)
        assertEquals("a", q.copy(repeat = Repeat.ALL).advance(false)?.current?.track?.id)
    }

    @Test fun parsingSkipsLiveStreams() {
        fun video(id: String, length: String?) = """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"T"}]},"shortBylineText":{"simpleText":"A"}${if (length == null) "" else ""","lengthText":{"simpleText":"$length"}"""}}}"""
        val page = json.parseToJsonElement("""{"x":[${video("a", "1:02:03")},${video("live", null)}]}""")
        assertEquals(listOf(Track("a", "T", "A", 3723.0)), YouTubeApi.tracks(page, "videoRenderer"))
    }

    @Test fun libraryPersists() {
        val file = file()
        val library = Library(file)
        val track = tracks("a")[0]
        library.toggleLike(track)
        library.createPlaylist(" Trip ", track)
        library.played(track)
        library.taste = Taste(languages = listOf("Hindi"), hiddenArtists = listOf("Kabir Rao"))
        library.setLyricOffset(12.5, track)
        library.flush()
        val reloaded = Library(file)
        assertEquals(listOf(track), reloaded.liked)
        assertEquals("Trip", reloaded.playlists.single().name)
        assertEquals(listOf(track), reloaded.history)
        assertEquals(library.taste, reloaded.taste)
        assertEquals(12.5, reloaded.lyricOffset(track))
        assertEquals(listOf(library.playlists[0].id, "a"), reloaded.recentlyAdded.map { it.id })
    }

    /** A damaged file is put aside, never overwritten. */
    @Test fun damagedLibraryIsKept() {
        val folder = File(System.getProperty("java.io.tmpdir"), "hum${System.nanoTime()}").apply { mkdirs() }
        File(folder, "library.json").writeText("{\"liked\": oops")
        val library = Library(File(folder, "library.json"))
        library.createPlaylist("New"); library.flush()
        assertEquals("{\"liked\": oops", folder.listFiles()!!.single { "unreadable" in it.name }.readText())
        folder.deleteRecursively()
    }

    @Test fun cleanTitles() {
        fun check(title: String, channel: String, name: String, artist: String, tag: String? = null, duration: Double = 240.0) =
            assertEquals(CleanTitle(name, artist, tag), TitleCleaner.clean(title, channel, duration))
        check("Rick Astley - Never Gonna Give You Up (Official Video) (4K Remaster)", "Rick Astley", "Never Gonna Give You Up", "Rick Astley")
        check("Channa Mereya - 8K/4K Music Video | Arijit Singh | Ranbir Kapoor", "Sony Music India", "Channa Mereya", "Arijit Singh")
        check("Ae Ajnabee (Official Music Video) - Aditya Rikhari, Ravator | Coke Studio Bharat", "Coke Studio India and 3 more", "Ae Ajnabee", "Aditya Rikhari, Ravator")
        check("Coke Studio | Season 14 | Pasoori | Ali Sethi x Shae Gill", "Coke Studio Pakistan", "Pasoori", "Ali Sethi x Shae Gill")
        check("CALIFORNIA LOVE (Official Video) Cheema Y | Gur Sidhu", "Brown Town Music", "California Love", "Cheema Y")
        check("Thodi Der 🎧 | Farhan Saeed & Shreya Ghoshal | Slowed & Reverb", "Musicvx4", "Thodi Der", "Farhan Saeed & Shreya Ghoshal", "Slowed")
        check("Love Song", "Adele - Topic", "Love Song", "Adele")
        check("Best Of Dance Hits 8K (Video Jukebox) | Non Stop Songs", "T-Series", "Best Of Dance Hits", "T-Series", "Mix", 4200.0)
        check("Son's Abuse, Ram vs Krishna | Podcast", "Hindi Rush", "Son's Abuse, Ram vs Krishna", "Hindi Rush", "Podcast", 5200.0)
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

    /** Real titles. These were wrong in 1.0. */
    @Test fun betterNames() {
        fun check(title: String, channel: String, name: String, artist: String, duration: Double = 240.0) =
            TitleCleaner.clean(title, channel, duration).let { assertEquals(title, listOf(name, artist), listOf(it.name, it.artist)) }
        for (length in listOf(600.0, 2400.0))
            check("Quran 13   Surah Ar Ra'd سورة الرعد   Sheikh Omar Al Harun - With English Translation", "Some Channel", "Quran 13 Surah Ar Ra'd", "Sheikh Omar Al Harun", length)
        check("Tafseer Surah An Naba | سورة النبأ | Dars-2 | Shaykh Omar Al Harun حفظه الله", "Some Channel", "Tafseer Surah An Naba, Dars-2", "Shaykh Omar Al Harun", 5700.0)
        check("Omar Al Harun - Surah Ar Rahman", "The Word", "Surah Ar Rahman", "Omar Al Harun")
        check("Imagine Dragons - Birds (Animated Video)", "ImagineDragonsVEVO", "Birds", "Imagine Dragons")
        check("Surah 36 - Yasin", "The Word", "Surah 36 - Yasin", "The Word")
        check("What is patience? - Hafiz Omar Harun", "Some Channel", "What is patience?", "Hafiz Omar Harun")
        check("001 A Good Topic Shaikh Omar Al Harun Hafizahullah 03/05/2020", "Some Channel", "001 A Good Topic", "Shaikh Omar Al Harun")
        check("\"Good Manners\" Shaikh Omar Al Harun Hafizahullah 24/08/2020", "Some Channel", "Good Manners", "Shaikh Omar Al Harun")
        check("Aastha Gill - Buzz feat Badshah | Priyank Sharma | Official Music Video", "Sony Music India", "Buzz", "Aastha Gill")
        assertFalse(song("u", "Tumhe Dillagi | Ustad Nusrat Fateh Ali Khan", "OSA", 500.0).isSpoken)
        // A name in the middle of a sentence isn't the speaker, and ﷺ is never dropped.
        check("Can Maulana Omar give a lecture here | Someone", "Answers", "Can Maulana Omar give a lecture here", "Answers")
        assertTrue('ﷺ' in TitleCleaner.clean("The Prophet ﷺ on patience by Shaikh Omar Harun", "X", 300.0).name)
        check("Twilight - Chapter 1: First Sight (Audiobook)", "Jae Reads", "Twilight - Chapter 1: First Sight (Audiobook)", "Jae Reads")
        check("Shayad - Love Aaj Kal | Kartik | Sara | Arushi | Pritam | Arijit Singh", "Sony Music India", "Shayad", "Arijit Singh")
        check("Jhol | Coke Studio Pakistan | Season 15 | Maanu x Annural Khalid", "Coke Studio Pakistan", "Jhol", "Maanu x Annural Khalid")
        check("KHAAB | AKHIL | PARMISH VERMA |  PUNJABI SONG 2025 | CROWN RECORDS", "Crown Records", "Khaab", "Akhil")
        check("Tu Hi Haqeeqat - Slowed + Reverb + Lofi - AkduWave", "AkduWave", "Tu Hi Haqeeqat", "AkduWave")
        check("Joe Rogan Experience #2506 - Michelle Thaller", "PowerfulJRE", "Joe Rogan Experience #2506 - Michelle Thaller", "PowerfulJRE", 9452.0)
        assertTrue(song("q", "Quran 1 Surah Al Faatiha", "X", 44.0).isSpoken)
        assertFalse(song("s", "Ed Sheeran - Perfect", "Ed Sheeran", 280.0).isSpoken)
    }

    /** What repeats in a playlist isn't the name. */
    @Test fun namesFromAPlaylist() {
        fun names(titles: List<String>, channel: String) = TitleCleaner.clean(titles.mapIndexed { i, it -> song("$i", it, channel, 300.0) }).map { "${it.name} / ${it.artist}" }
        assertEquals("Surah 001 - Al-Fatiha (The Opening) / Islam", names(listOf("Al-Fatiha (The Opening)", "Al-Baqarah (The Cow)", "Al-'Imran", "An-Nisa'", "Al-Ma'idah").mapIndexed { i, it -> "Quran with Urdu Translate / Surah 00${i + 1} - $it" }, "Islam")[0])
        assertEquals("Patience / Omar Ibn Harun", names(listOf("Beard Is Beautiful", "Patience", "Lying about People", "Good Manners", "Fajr").map { "$it - Omar Ibn Harun" }, "Some Channel")[1])
    }

    @Test fun renaming() {
        val file = File.createTempFile("names", ".json").apply { delete() }
        val track = song("rename-me", "Warning (Official Video)", "Gem Tunes", 200.0)
        Library(file).apply { rename(track, Names.Name("Warning", "Masoom Sharma")); flush() }
        assertEquals("Warning / Masoom Sharma", "${track.name} / ${track.by}")
        val library = Library(file) // reopened
        assertTrue(library.isRenamed(track))
        assertEquals("Masoom Sharma", track.by)
        library.rename(track, null)
        assertEquals("Gem Tunes", track.by)
        // A playlist's names arrive on their own.
        library.importPlaylist("PL", "Talks", (1..5).map { song("talk$it", "Topic $it day - Omar Ibn Harun", "Some Channel", 300.0) })
        library.flush()
        assertEquals("Topic 1 day", library.playlists[0].tracks[0].name)
    }

    @Test fun updates() {
        assertTrue(Updates.isNewer("1.10.0", "1.9.2"))
        assertTrue(Updates.isNewer("1.1.0", "1.0"))
        assertFalse(Updates.isNewer("1.1.0", "1.1.0"))
        assertFalse(Updates.isNewer("1.0.0", "1.1.0"))
        val release = json.decodeFromString<Updates.Release>("""{"tag_name":"v1.2.0","html_url":"https://x","body":"…","assets":[{"name":"Hum.ipa","browser_download_url":"https://x/i"},{"name":"Hum.apk","browser_download_url":"https://x/a","digest":"sha256:ab","size":3}]}""")
        assertEquals("1.2.0 https://x/a", "${release.version} ${release.apk?.url}")
    }

    @Test fun versionsOfASong() {
        val groups = SongGroup.make(listOf(song("1", "Sahiba (Live)", "Meera Sol"), song("2", "Kites", "Anvi K"), song("3", "Meera Sol - Sahiba (Official Video)", "Meera Sol"),
            song("4", "Sahiba (Slowed)", "Night Uploads"), song("5", "Sahiba", "Another Singer"), song("6", "Sahiba", "Some Records")))
        // The plain version stands for the others. A second artist with a song of that name stays apart.
        assertEquals(listOf(listOf("3", "1", "4", "6"), listOf("2"), listOf("5")), groups.map { g -> listOf(g.main.id) + g.others.map { it.id } })
    }

    @Test fun artistOfASearch() {
        fun channel(name: String, isArtist: Boolean) = YouTubeApi.Channel(name, null, isArtist)
        val channels = listOf(channel("Meera Sol Fans", false), channel("Meera Sol", true), channel("Meera", true))
        assertEquals("Meera Sol", SearchSession.artistsOf("meera sol songs", channels).first)
        assertEquals("Imagine Dragons", SearchSession.artistsOf("imagine dragons", listOf(channel("ImagineDragons", true))).first)
        assertNull(SearchSession.artistsOf("rainy day playlist", channels).first)
        assertEquals("Arijit Singh", SearchSession.artistsOf("arijit singh", emptyList()).first) // from the guide
        assertEquals(listOf(21, 1, 730, 150), listOf("3 weeks ago", "1 day ago", "2 years ago", "Streamed 5 months ago").map(ArtistInfo::days))
    }

    @Test fun playlistsInASearch() {
        val lists = YouTubeApi.playlists(json.parseToJsonElement("""{"a":[{"lockupViewModel":{"contentId":"PL123","contentImage":{"thumbnailViewModel":{"image":{"sources":[{"url":"https://i.ytimg.com/vi/qyzam8okDi8/hq720.jpg?x"}]}},"b":{"thumbnailBadgeViewModel":{"text":"1,203 videos"}}},"metadata":{"lockupMetadataViewModel":{"title":{"content":"Best of"},"metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"Sol Fans"}}]}]}}}}}},{"lockupViewModel":{"contentId":"RDxyz","metadata":{"lockupMetadataViewModel":{"title":{"content":"Mix"}}}}}]}"""))
        assertEquals(listOf("PL123"), lists.map { it.id })
        assertEquals("1203 songs, Sol Fans", lists[0].note)
        assertEquals("qyzam8okDi8", lists[0].cover?.id)
    }

    @Test fun moodMixesChangeDaily() {
        val artists = listOf("A", "B", "C", "D", "E", "F")
        val today = LocalDate.of(2027, 1, 15)
        fun mix(name: String, on: LocalDate = today) = Recommender.mood(name, artists, "Hindi", on).parts
        assertTrue(mix("Slow Morning") != mix("Slow Morning", today.plusDays(1)))
        assertEquals(3, mix("Slow Morning").size)
        assertTrue(mix("Slow Morning").take(2).map { it.first() }.intersect(mix("Fast Lane").take(2).map { it.first() }.toSet()).isEmpty())
        assertEquals("Hindi high energy songs", Recommender.mood("Fast Lane", emptyList(), "Hindi", today).query)
    }

    @Test fun musicRows() {
        val now = 1_800_000_000_000L
        val rows = MusicRows.rows(listOf("Urdu", "Hindi"), now)
        val later = MusicRows.rows(listOf("Urdu", "Hindi"), now + 6 * 3_600_000)
        // The titles stay, the listener's languages come first, and every row searches for something else.
        assertEquals(rows.map { it.name }, later.map { it.name })
        assertEquals(listOf("Trending songs", "New this month", "Urdu", "Bollywood"), rows.take(4).map { it.name })
        assertTrue(rows.size > 12)
        rows.zip(later).forEach { (a, b) -> assertEquals(2, a.parts.toSet().size); assertTrue(a.parts != b.parts) }
        assertFalse(YouTubeApi.isSingleSong(song("c", "Most Streamed Indian Songs 2026 | Top 50", "Music Styles", 300.0)))
        assertTrue(YouTubeApi.isSingleSong(song("d", "Amber (Official Video) | Latest Punjabi Songs 2026", "Dreams")))
        val songs = (0 until 20).map { song("$it", "S$it", "A") }
        assertEquals(MusicRows.mixed(songs, now), MusicRows.mixed(songs, now + 60_000))
        assertTrue(MusicRows.mixed(songs, now) != MusicRows.mixed(songs, now + 6 * 3_600_000))
    }

    @Test fun anotherDailyMix() {
        val pool = (0 until 120).map { TasteModel.Candidate(song("$it", "Song $it x", "Artist ${it % 20}"), 1.0, "") }
        val model = TasteModel(Taste(), emptyList(), emptyList(), emptyList())
        val first = model.pick(30, pool, 7).map { it.track }
        val again = model.pick(30, pool, 7, first.map(TasteModel::song).toSet(), 5).map { it.track }
        assertEquals(30, again.size)
        assertTrue(first.intersect(again.toSet()).isEmpty())
    }

    @Test fun links() {
        assertEquals("dQw4w9WgXcQ", YouTubeLink.parse("https://youtu.be/dQw4w9WgXcQ?si=abc")?.video)
        assertEquals("PLabc", YouTubeLink.parse("https://music.youtube.com/playlist?list=PLabc&si=x")?.playlist)
        assertEquals("PL1", YouTubeLink.parse("m.youtube.com/watch?v=abc&list=PL1")?.playlist)
        assertNull(YouTubeLink.parse("https://www.youtube.com/watch?v=abc&list=RDabc")?.playlist)
        assertNull(YouTubeLink.parse("https://example.com/watch?v=abc"))
        assertNull(YouTubeLink.parse("https://notyoutube.com/watch?v=abc"))
        assertNull(YouTubeLink.parse("arijit singh songs"))
    }

    @Test fun lyrics() {
        val lrc = "[ar:Someone]\n[00:12.00] One\n[00:20.50]Two\n[00:30.00][01:00.00] Again\n[00:40.00]\n"
        val lyrics = Lyrics.parse(lrc)!!
        assertEquals(listOf("One", "Two", "Again", "♪", "Again"), lyrics.lines.map { it.text })
        assertEquals(listOf(-1, 1, 4), listOf(5.0, 25.0, 500.0).map(lyrics::index))
        val track = song("a", "Sahiba", "Aditya Rikhari", 184.0)
        fun hit(name: String, length: Double) = LyricsStore.Hit(name, length, "Words", lrc)
        assertEquals(true, LyricsStore.best(listOf(hit("Sahiba", 185.0)), track, true)?.isTimed)
        assertEquals(false, LyricsStore.best(listOf(hit("Sahiba", 160.0)), track, true)?.isTimed)
        assertNull(LyricsStore.best(listOf(hit("Sahiba", 160.0)), track, false))
        assertNull(LyricsStore.best(listOf(hit("Another Song", 184.0)), track, true))
    }

    /** Timings as they really are on lrclib.net for the song (233 s) and its music video (264 s). */
    @Test fun lyricsForMusicVideos() {
        fun hit(length: Double, first: Double, name: String = "Shape of You") =
            LyricsStore.Hit(name, length, "Words", (0 until 8).joinToString("\n") { "[00:%05.2f] Line %d".format(first + it * 4, it) })
        fun best(hits: List<LyricsStore.Hit>, length: Double, title: String = "Shape of You") = LyricsStore.best(hits, song("a", title, "Ed Sheeran", length), true)
        val album = listOf(hit(233.0, 9.9), hit(234.0, 9.7), hit(234.0, 9.8), hit(234.0, 9.9))

        assertEquals(true, best(album, 233.0)?.isTimed)
        // An entry with the video's length but the song's times would run ahead of the video.
        val labelled = best(album + hit(264.0, 9.9) + hit(264.0, 9.9), 264.0)
        assertEquals(false to true, labelled?.isTimed to labelled?.hasTimes)
        // One that was really timed for the video is used.
        val timedAnew = best(album + hit(264.0, 9.9) + hit(263.0, 15.8), 264.0)
        assertEquals(true to 15.8, timedAnew?.isTimed to timedAnew?.lines?.first()?.time)
        // As many entries for the shorter song as for the video: no way to tell, so it's left to the listener.
        assertEquals(false, best(listOf(hit(253.0, 7.1), hit(253.0, 7.1), hit(264.0, 7.1), hit(264.0, 7.1)), 264.0)?.isTimed)
        // Where entries disagree, the majority wins.
        assertEquals(9.9, best(album + hit(233.0, 21.0), 233.0)?.lines?.first()?.time)
        // Same length by chance, other tempo.
        assertEquals(false, best(album, 233.0, "Shape of You (Slowed)")?.isTimed)
        assertEquals(true, best(album + hit(280.0, 12.0, "Shape of You - Slowed"), 280.0, "Shape of You (Slowed)")?.isTimed)
    }

    @Test fun onRepeatAndArtists() {
        val file = file()
        val library = Library(file)
        repeat(9) { library.counted(song("old", "Song old", "Old Singer"), System.currentTimeMillis() - 40 * DAY) }
        for ((id, plays) in listOf("a" to 2, "b" to 5, "c" to 3)) repeat(plays) { library.counted(song(id, "Song $id", "Kabir")) }
        assertTrue(library.onRepeat.isEmpty()) // three songs are too few to show
        repeat(4) { library.counted(song("d", "Song d", "T-Series")) }
        library.counted(song("once", "Song once", "Meera"))
        assertEquals(listOf("b", "d", "c", "a"), library.onRepeat.map { it.first.id })
        assertEquals(listOf("Kabir", "Meera"), library.topArtists.map { it.first }) // a film label is not an artist
        library.flush()
        assertEquals(5, Library(file).onRepeat.first().second)
        fun lead(artist: String) = song("x", "T", artist).leadArtist
        assertEquals(listOf("Ali Sethi", "Xavi", "Daddy Yankee", "Florence and the Machine"),
            listOf("Ali Sethi x Shae Gill", "Xavi", "Daddy Yankee and Diljit Dosanjh", "Florence and the Machine").map(::lead))
    }

    @Test fun moments() = assertEquals(
        listOf(Moment.NIGHT, Moment.MORNING, Moment.DAY, Moment.EVENING, Moment.NIGHT, Moment.NIGHT), listOf(4, 5, 11, 17, 21, 0).map(Moment::at))

    @Test fun suggestionsFollowTaste() {
        var taste = Taste(artists = listOf("Meera Sol", "Kabir Rao", "Isha Dey", "Arjun Vale"))
        fun model() = TasteModel(taste, emptyList(), emptyList(), emptyList())
        val pool = taste.artists.flatMapIndexed { a, artist -> (0 until 10).map { TasteModel.Candidate(song("k$a-$it", "Known $a $it", artist), 1.0, "") } } +
            (0 until 40).map { TasteModel.Candidate(song("n$it", "Fresh $it", "Newcomer $it"), 1.0, "Goes well with X") }
        for (balance in Balance.entries) {
            val list = model().pick(20, pool, balance.known)
            assertEquals(20, list.size)
            assertEquals(balance.known * 2, list.count { it.track.id.startsWith("k") })
            for (start in 0..10) assertTrue(list.subList(start, start + 10).groupingBy { it.track.by }.eachCount().values.max() <= 2)
        }
        assertEquals(model().pick(20, pool, 7), model().pick(20, pool, 7)) // the same all day
        assertTrue(model().pick(5, pool, 10).first().reason.startsWith("Because you like"))
        // One song, uploaded twice.
        assertEquals(1, model().pick(5, listOf(song("1", "Sahiba", "Meera Sol"), song("2", "Sahiba (Lyrics)", "Meera Sol")).map { TasteModel.Candidate(it, 1.0, "") }, 7).size)
        // "Not for me"
        taste = taste.copy(hiddenArtists = listOf("Kabir Rao"), hiddenTracks = listOf(song("x", "Fresh 3", "Newcomer 3")))
        val shown = model().pick(100, pool, 5).map { it.track }
        assertFalse(shown.any { it.by == "Kabir Rao" || it.id == "n3" })
        assertTrue(shown.any { it.id == "n4" })
    }

    @Test fun learning() {
        val now = LocalDate.now().atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() // noon, so nothing counts as late at night
        fun events(track: Track, count: Int, finished: Boolean = false, daysAgo: Int = 1) = (0 until count).map { Event(track, now - daysAgo * DAY - it, finished) }
        val loved = song("a", "Paper Boats", "Kabir Rao")
        val picked = song("b", "Rooftop", "Meera Sol")
        val plays = events(loved, 8, true)
        val skips = events(picked, 6) + events(song("c", "Neon (Remix)", "Tape Delay"), 5)
        var taste = Taste(artists = listOf("Meera Sol"))
        fun model() = TasteModel(taste, plays, skips, emptyList(), now = now)
        // Listening overtakes what was picked in the setup.
        assertEquals("Kabir Rao", model().artists.first().name)
        assertTrue(model().weights.getValue("meerasol") < 0)
        assertEquals(listOf(loved), model().seeds(8))
        assertEquals(setOf("You finish most Kabir Rao songs", "You often skip Meera Sol", "You often skip Tape Delay", "You skip remixes early"), model().facts.map { it.title }.toSet())
        // Forgetting one thing leaves the rest.
        taste = taste.forget("artist:meerasol", now)
        assertEquals(3.0, model().weights.getValue("meerasol"), 0.0)
        assertEquals(3, model().facts.size)
        taste = taste.forget("everything", now)
        assertTrue(model().facts.isEmpty() && model().seeds(8).isEmpty())
        // Old listening counts less.
        val old = TasteModel(Taste(), events(loved, 4, daysAgo = 22) + events(picked, 4), emptyList(), emptyList(), now = now)
        assertEquals(old.weights.getValue("meerasol"), old.weights.getValue("kabirrao") * 2, 0.01)
    }

    @Test fun artistGuide() {
        val start = ArtistGuide.start(listOf("Hindi", "Punjabi"))
        assertEquals(listOf("Arijit Singh", "Diljit Dosanjh"), start.take(2))
        assertEquals(15, start.toSet().size)
        assertEquals(listOf("AP Dhillon", "Shubh"), ArtistGuide.similar("Diljit Dosanjh", listOf("Karan Aujla")))
        assertTrue(ArtistGuide.languages.all { it.first in ArtistGuide.groups })
        assertTrue("Shreya Ghoshal" in ArtistGuide.matching("shreya"))
    }

    @Test fun gate() = runBlocking {
        var time = 1_000_000L
        val gate = Gate(now = { time })
        var active = 0
        var most = 0
        (0 until 12).map { async { gate.run { active++; most = maxOf(most, active); delay(10); active-- } } }.awaitAll()
        assertEquals(3, most)

        assertThrows(Limited::class.java) { gate.check(403) }
        assertEquals(time + 600_000, gate.pausedUntil)
        // Optional work stops. What the listener asks for is still tried.
        assertTrue(runCatching { optionally { gate.run {} } }.exceptionOrNull() is Limited)
        gate.run {}
        time += 600_001
        assertThrows(Limited::class.java) { gate.check(429) }
        assertEquals(time + 1_200_000, gate.pausedUntil)
        gate.check(200)
        assertFalse(gate.isPaused)
    }

    private fun spotify() = javaClass.getResourceAsStream("/spotify.zip")!!.readBytes()
    private fun open(bytes: ByteArray) = SpotifyArchive.read(listOf("my_data.zip" to { bytes.inputStream() }))

    @Test fun spotifyArchive() {
        val archive = open(spotify())
        assertEquals(listOf("Road Trip", "रात के गाने"), archive.playlists.map { it.name })
        assertEquals(listOf(SpotifyArchive.Song("Never Gonna Give You Up", "Rick Astley"), SpotifyArchive.Song("Channa Mereya", "Arijit Singh")), archive.playlists[0].songs)
        assertEquals(listOf("Together Forever", "Husn"), archive.liked.map { it.title })
        // Twelve plays in 2019 count less than nine this year. The short history repeats the long one, so it's ignored.
        assertEquals(listOf("Rick Astley" to 9, "Arijit Singh" to 12), archive.artists.map { it.name to it.plays })
        assertEquals("Tum Hi Ho", archive.top.first().first.title)
        assertEquals(2019..2026, archive.years)
        assertEquals(262.0, archive.lengths[SpotifyArchive.Song("Tum Hi Ho", "Arijit Singh")])
        for (name in listOf("Payments.json", "Identity.json", "StreamingHistory_podcast_0.json", "__MACOSX/Playlist1.json", "Playlist1.txt")) assertFalse(SpotifyArchive.isMusic(name))
        for ((title, tidy) in listOf("Yellow - Live in Paris" to "Yellow (Live)", "Kesariya - From \"Brahmastra\"" to "Kesariya", "Peaches (feat. Daniel Caesar)" to "Peaches",
            "Jean-Luc - Song" to "Jean-Luc - Song", "Halo" to "Halo")) assertEquals(tidy, SpotifyArchive.tidy(title))
    }

    @Test fun brokenArchives() {
        val whole = spotify()
        assertThrows(IOException::class.java) { open("not a zip at all, only some words here".toByteArray()) }
        assertThrows(IOException::class.java) { open(ByteArray(0)) }
        // Damage anywhere may give an error or less music, but nothing worse.
        for (i in whole.indices step 7) {
            val damaged = whole.copyOf().also { it[i] = (it[i].toInt() xor 0xff).toByte() }
            try { open(damaged) } catch (_: IOException) {}
        }
        for (size in whole.indices step 50) try { open(whole.copyOf(size)) } catch (_: IOException) {}
    }

    @Test fun moving() {
        val file = file()
        val library = Library(file)
        val archive = open(spotify())
        library.move(archive, setOf(0, 1), wantsLiked = true, wantsHistory = true, leavingOut = setOf("Arijit Singh"))
        assertEquals(listOf("Road Trip", "रात के गाने"), library.playlists.map { it.name })
        assertTrue(library.liked.size == 2 && library.liked.all { it.needsMatch })
        assertEquals(listOf("Rick Astley"), library.taste.artists)
        assertTrue(library.model.weights.getValue("rickastley") > 6)
        assertNull(library.model.weights["arijitsingh"])
        assertTrue(library.onRepeat.isEmpty() && library.history.isEmpty() && library.model.seeds(8).isEmpty())

        // Playing a song gives it its video everywhere, and a second import keeps it.
        val wanted = library.playlists[0].tracks[0]
        val video = Track("dQw4w9WgXcQ", wanted.title, wanted.artist, 213.0)
        library.match(wanted, video)
        assertEquals(video, library.playlists[0].tracks.first())
        assertEquals(wanted, library.wanted(video))
        library.move(archive, setOf(0), wantsLiked = true, wantsHistory = false, leavingOut = emptySet())
        assertEquals(2, library.playlists.size)
        assertEquals(video, library.playlists[0].tracks.first())
        assertEquals(2, library.liked.size)
        // "Wrong Song?"
        val other = Track("other", wanted.title, wanted.artist, 200.0)
        library.match(wanted, other)
        library.flush()
        assertEquals(other, Library(file).playlists[0].tracks.first())
        assertEquals(wanted, library.wanted(other))
        library.taste = library.taste.forget("everything", System.currentTimeMillis() + 1)
        assertEquals(5.0, library.model.weights.getValue("rickastley"), 0.0) // the pick and one liked song, not the history
    }

    @Test fun matching() {
        val wanted = Track.wanted("Channa Mereya", "Arijit Singh", 289.0)
        val found = listOf(song("lofi", "Channa Mereya (Lofi) | Arijit Singh", "Lofi World", 289.0), song("other", "Channa Mereya", "Cover Kid", 200.0),
            song("mix", "Arijit Singh Jukebox | Channa Mereya and more", "Hits", 3600.0), song("right", "Channa Mereya - Full Video | Arijit Singh | Ranbir", "Sony Music India", 290.0),
            song("wrong", "Something Else", "Nobody", 289.0))
        val ranked = Matcher.rank(found, wanted)
        assertEquals("right", ranked.first().first.id)
        assertTrue(ranked.first().second >= 4)
        assertTrue(Matcher.rank(listOf(found[4]), wanted)[0].second < 4)
        // A live version is right when that's what was in the playlist.
        assertEquals("live", Matcher.rank(found + song("live", "Channa Mereya (Live) - Arijit Singh", "MTV", 320.0), Track.wanted("Channa Mereya (Live)", "Arijit Singh")).first().first.id)
        assertNotNull(wanted.id)
    }
}
