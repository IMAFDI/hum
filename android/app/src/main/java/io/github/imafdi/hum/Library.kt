package io.github.imafdi.hum

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.Executors

/** Everything the listener saves. Changed on the main thread, written to one file in the background. */
class Library(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Match(val wanted: Track, val found: Track)

    @Serializable
    data class Contents(
        val liked: List<Track> = emptyList(),
        val history: List<Track> = emptyList(),
        val playlists: List<Playlist> = emptyList(),
        val addedAt: Map<String, Long> = emptyMap(),
        val plays: List<Event> = emptyList(),
        val skips: List<Event> = emptyList(),
        val taste: Taste = Taste(),
        /** What was asked for, and the video chosen for it. Remembered for the next import and for "Wrong Song?". */
        val matches: Map<String, Match> = emptyMap(),
        val past: Past? = null,
        /** Seconds between a video and the song its lyrics were timed for, set by the listener. */
        val lyricOffsets: Map<String, Double> = emptyMap(),
        /** Names typed by the listener. */
        val names: Map<String, Names.Name> = emptyMap(),
    )

    private var state by mutableStateOf(read())
    var saveError by mutableStateOf<String?>(null)
        private set
    private val writer = Executors.newSingleThreadExecutor()

    private var contents: Contents
        get() = state
        set(value) {
            val old = state
            state = value
            save(value)
            if (value.playlists != old.playlists) compareNames()
        }

    init { Names.byHand = contents.names; compareNames() }

    private fun compareNames() {
        val lists = contents.playlists.map { it.tracks }
        writer.execute { Names.compare(lists).let { if (it != Names.fromLists) Names.fromLists = it } }
    }

    fun isRenamed(track: Track) = track.id in contents.names

    /** Without a name, Hum's own is used again. */
    fun rename(track: Track, name: Names.Name?) {
        contents = contents.copy(names = if (name == null) contents.names - track.id else contents.names + (track.id to name))
        Names.byHand = contents.names
    }

    val liked get() = contents.liked
    val history get() = contents.history
    val playlists get() = contents.playlists
    var taste: Taste
        get() = contents.taste
        set(value) { contents = contents.copy(taste = value) }

    private fun read(): Contents {
        if (!file.exists()) return Contents()
        return try { json.decodeFromString(file.readText()) } catch (_: Exception) {
            // Never overwrite a library that couldn't be read.
            file.renameTo(File(file.parentFile, "library-unreadable-${now()}.json"))
            Contents()
        }
    }

    private fun save(value: Contents) {
        writer.execute {
            saveError = try {
                file.parentFile?.mkdirs()
                val new = File(file.path + ".new")
                new.writeText(json.encodeToString(value))
                if (!new.renameTo(file)) throw java.io.IOException("The file couldn't be replaced.")
                null
            } catch (e: Exception) { e.message ?: "Unknown problem" }
        }
    }

    /** Waits until everything is written. */
    fun flush() { writer.submit {}.get() }

    // Taste

    val model get() = TasteModel(taste, contents.plays, contents.skips, liked, contents.past)

    /** Without anything marked "Not for me". */
    fun visible(tracks: List<Track>): List<Track> {
        if (taste.hiddenArtists.isEmpty() && taste.hiddenTracks.isEmpty()) return tracks
        val model = model
        return tracks.filterNot(model::isHidden)
    }

    // Browsing

    sealed interface Item {
        val id: String
        data class List(val playlist: Playlist) : Item { override val id get() = playlist.id }
        data class Song(val track: Track) : Item { override val id get() = track.id }
    }

    val recentlyAdded: List<Item> get() = (playlists.map(Item::List) + liked.map(Item::Song)).sortedByDescending { contents.addedAt[it.id] ?: 0 }

    private val saved get() = (liked + playlists.flatMap { it.tracks }).distinctBy { it.id }
    val songs get() = saved.filterNot { it.tag == "Podcast" }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    val podcasts get() = saved.filter { it.tag == "Podcast" }
    val artists: List<Pair<String, List<Track>>> get() = songs.groupBy { it.by }.toList().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first })

    /** Most played songs of the last 30 days. Empty until there's enough to be worth showing. */
    val onRepeat: List<Pair<Track, Int>> get() {
        val top = contents.plays.map { it.track }.filterNot { it.isSpoken }.groupBy { it.id }.values.map { it.first() to it.size }
            .filter { it.second > 1 }.sortedWith(compareByDescending<Pair<Track, Int>> { it.second }.thenBy { it.first.name })
        return if (top.size < 4) emptyList() else top.take(20)
    }

    /** Artists by how much they're played and liked, with a song of theirs. */
    val topArtists: List<Pair<String, Track>> get() = (contents.plays.map { it.track } + history + liked)
        .filter { !it.isSpoken && it.duration < TitleCleaner.LONG_TRACK && !TitleCleaner.isLabel(it.leadArtist) }
        .groupBy { it.leadArtist }.entries.sortedWith(compareByDescending<Map.Entry<String, List<Track>>> { it.value.size }.thenBy { it.key })
        .take(10).map { it.key to it.value.first() }

    fun tracks(source: TrackSource): List<Track> = when (source) {
        TrackSource.Liked -> liked
        TrackSource.History -> history
        TrackSource.Songs -> songs
        TrackSource.Podcasts -> podcasts
        is TrackSource.List -> playlist(source.id)?.tracks.orEmpty()
        is TrackSource.Artist -> songs.filter { it.by == source.name }
        else -> emptyList()
    }

    fun title(source: TrackSource): String = when (source) {
        TrackSource.Liked -> "Liked Songs"
        TrackSource.History -> "Recently Played"
        TrackSource.Songs -> "Songs"
        TrackSource.Podcasts -> "Podcasts"
        TrackSource.Daily -> "Daily Mix"
        TrackSource.Fresh -> "New for You"
        is TrackSource.List -> playlist(source.id)?.name ?: "Playlist"
        is TrackSource.Artist -> source.name
        is TrackSource.Mix -> source.name
        is TrackSource.Search -> source.name
        is TrackSource.Top -> source.name
        is TrackSource.Online -> source.list.name
    }

    fun playlist(id: String) = playlists.firstOrNull { it.id == id }

    // Changes

    fun isLiked(track: Track) = liked.any { it.id == track.id }

    fun toggleLike(track: Track) {
        contents = if (isLiked(track)) contents.copy(liked = liked.filter { it.id != track.id })
        else contents.copy(liked = listOf(track) + liked, addedAt = contents.addedAt + (track.id to now()))
    }

    fun played(track: Track) { contents = contents.copy(history = (listOf(track) + history.filter { it.id != track.id }).take(100)) }

    /** Called once a track has really been listened to, not just started. */
    fun counted(track: Track, at: Long = now()) {
        contents = contents.copy(plays = (contents.plays + Event(track, at)).filter { it.at > at - 30 * DAY }.takeLast(1000))
    }

    /** The last play of `track` went all the way to the end. */
    fun finished(track: Track) {
        val i = contents.plays.indexOfLast { it.track.id == track.id }
        if (i >= 0) contents = contents.copy(plays = contents.plays.toMutableList().also { it[i] = it[i].copy(finished = true) })
    }

    fun skipped(track: Track, at: Long = now()) {
        contents = contents.copy(skips = (contents.skips + Event(track, at)).filter { it.at > at - 30 * DAY }.takeLast(500))
    }

    fun edit(id: String, change: (Playlist) -> Playlist) {
        contents = contents.copy(playlists = playlists.map { if (it.id == id) change(it) else it })
    }

    fun delete(id: String) { contents = contents.copy(playlists = playlists.filter { it.id != id }) }

    fun add(track: Track, id: String) = edit(id) { list -> if (list.tracks.any { it.id == track.id }) list else list.copy(tracks = list.tracks + track) }

    fun createPlaylist(name: String, track: Track? = null) = insert(Playlist(name.trim().ifEmpty { "My Playlist" }, listOfNotNull(track)))

    private fun insert(list: Playlist) {
        contents = contents.copy(playlists = listOf(list) + playlists, addedAt = contents.addedAt + (list.id to now()))
    }

    /** Adds a YouTube playlist, or refreshes it if it's already here. */
    fun importPlaylist(youtubeId: String, name: String, tracks: List<Track>) {
        val old = playlists.firstOrNull { it.youtubeId == youtubeId }
        if (old != null) edit(old.id) { it.copy(tracks = tracks) } else insert(Playlist(name, tracks, youtubeId = youtubeId))
    }

    fun isSaved(list: OnlinePlaylist) = playlists.any { it.youtubeId == list.id }
    fun save(list: OnlinePlaylist, tracks: List<Track>) { if (!isSaved(list)) insert(Playlist(list.name, tracks, youtubeId = list.id)) }

    fun lyricOffset(track: Track) = contents.lyricOffsets[track.id]
    fun setLyricOffset(seconds: Double?, track: Track) {
        contents = contents.copy(lyricOffsets = if (seconds == null) contents.lyricOffsets - track.id else contents.lyricOffsets + (track.id to seconds))
    }

    // Songs from Spotify

    /** Which song this video was chosen for, if it came from Spotify. */
    fun wanted(track: Track): Track? = if (track.needsMatch) track else contents.matches.values.firstOrNull { it.found.id == track.id }?.wanted

    /** Puts the video in place of the song everywhere it's saved. */
    fun match(wanted: Track, found: Track) {
        val old = setOf(wanted.id, contents.matches[wanted.id]?.found?.id ?: wanted.id)
        fun swap(tracks: List<Track>) = if (tracks.none { it.id in old }) tracks else tracks.map { if (it.id in old) found else it }.distinctBy { it.id }
        contents = contents.copy(
            matches = contents.matches + (wanted.id to Match(wanted, found)),
            liked = swap(liked), history = swap(history), playlists = playlists.map { it.copy(tracks = swap(it.tracks)) },
            addedAt = contents.addedAt[wanted.id]?.let { contents.addedAt + (found.id to it) } ?: contents.addedAt,
        )
    }

    /** Brings in the chosen parts of a Spotify download. Doing it again updates the playlists instead of doubling them. */
    fun move(archive: SpotifyArchive, chosen: Set<Int>, wantsLiked: Boolean, wantsHistory: Boolean, leavingOut: Set<String>) {
        fun track(song: SpotifyArchive.Song): Track {
            val wanted = Track.wanted(song.title, song.artist, archive.lengths[song] ?: 0.0)
            return contents.matches[wanted.id]?.found ?: wanted
        }
        var new = contents
        archive.playlists.withIndex().reversed().filter { it.index in chosen }.forEach { (_, list) ->
            val tracks = list.songs.map(::track).distinctBy { it.id }
            if (new.playlists.any { it.spotifyName == list.name }) {
                new = new.copy(playlists = new.playlists.map { if (it.spotifyName == list.name) it.copy(tracks = tracks) else it })
            } else {
                val playlist = Playlist(list.name, tracks, spotifyName = list.name)
                new = new.copy(playlists = listOf(playlist) + new.playlists, addedAt = new.addedAt + (playlist.id to now()))
            }
        }
        if (wantsLiked) new = new.copy(liked = (new.liked + archive.liked.map(::track)).distinctBy { it.id })
        if (wantsHistory) {
            val kept = archive.artists.filter { it.name !in leavingOut && !TitleCleaner.isLabel(it.name) }.take(60)
            val top = kept.firstOrNull()?.score ?: 1.0
            val known = new.taste.artists.map { it.key() }.toSet()
            new = new.copy(past = Past(now(), kept.map { Past.Artist(it.name, it.score / top) }),
                taste = new.taste.copy(artists = new.taste.artists + kept.take(10).map { it.name }.filter { it.key() !in known }))
        }
        contents = new
    }
}
