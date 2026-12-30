package io.github.imafdi.hum

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/** A song in the results, with its live, slowed, lyric… uploads behind it. */
data class SongGroup(val main: Track, val others: List<Track> = emptyList()) {
    companion object {
        /** Uploads of the same song become one entry, at the place of the first. The plain version stands for the rest. */
        fun make(tracks: List<Track>): List<SongGroup> {
            val groups = mutableListOf<SongGroup>()
            val places = HashMap<String, MutableList<Int>>()
            for (track in tracks) {
                val song = TasteModel.song(track)
                val i = if (song.isEmpty() || track.isSpoken || track.tag == "Mix" || track.duration >= TitleCleaner.LONG_TRACK) null else places[song]?.firstOrNull { isSameSong(groups[it].main, track) }
                if (i == null) { places.getOrPut(song) { mutableListOf() } += groups.size; groups += SongGroup(track); continue }
                val group = groups[i]
                groups[i] = if (group.main.tag != null && track.tag == null) SongGroup(track, listOf(group.main) + group.others) else group.copy(others = group.others + track)
            }
            return groups
        }

        /** Two known artists can have songs of the same name. A label or a tagged upload doesn't say who sings. */
        private fun isSameSong(a: Track, b: Track): Boolean {
            fun matches(x: Track, y: Track) = y.leadArtist.key() in x.by.key()
            return a.tag != null || b.tag != null || TitleCleaner.isLabel(a.by) || TitleCleaner.isLabel(b.by) || matches(a, b) || matches(b, a)
        }
    }
}

/** A playlist found on YouTube, not saved yet. `cover` is its first video, for the picture. */
data class OnlinePlaylist(val id: String, val name: String, val by: String, val count: Int, val cover: Track?) {
    val note get() = listOfNotNull(if (count > 0) "$count songs" else null, by.ifEmpty { null }).joinToString(", ")
}

/** What a search has found so far. The next page comes when the listener gets near the end. */
@Stable
class SearchSession(private val api: YouTubeApi, private val catalog: Catalog, private val scope: CoroutineScope) {
    var term by mutableStateOf("")
        private set
    private var tracks by mutableStateOf(emptyList<Track>())
    val groups by derivedStateOf { SongGroup.make(tracks) }
    var artist by mutableStateOf<String?>(null)
        private set
    var artists by mutableStateOf(emptyList<String>())
        private set
    var playlists by mutableStateOf(emptyList<OnlinePlaylist>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Also tells the end of the list that a page has arrived, even one without new songs. */
    var pages by mutableStateOf(0)
        private set
    private var next by mutableStateOf<String?>(null)
    private var searching: Job? = null
    private var gettingMore: Job? = null
    val hasMore get() = next != null && pages < MOST_PAGES && tracks.isNotEmpty()

    fun start(new: String, onFound: (List<Track>) -> Unit = {}) {
        searching?.cancel(); gettingMore?.cancel()
        term = new; tracks = emptyList(); artist = null; artists = emptyList(); playlists = emptyList(); next = null; pages = 0; error = null
        isLoading = new.isNotEmpty()
        if (new.isEmpty()) return
        searching = scope.launch {
            try {
                val page = api.searchPage(new)
                tracks = page.tracks; next = page.next; pages = 1; isLoading = false
                onFound(groups.take(2).map { it.main })
            } catch (e: IOException) { error = e.friendly(); isLoading = false; return@launch }
            // Nobody waits for these: the songs are there already.
            optionally {
                coroutineScope {
                    val channels = async { try { api.channels(new) } catch (_: IOException) { emptyList() } }
                    val lists = async { try { api.playlists(new) } catch (_: IOException) { emptyList() } }
                    val found = channels.await()
                    catalog.remember(found)
                    artistsOf(new, found).let { artist = it.first; artists = it.second }
                    playlists = lists.await()
                }
            }
        }
    }

    fun more() {
        val token = next ?: return
        if (!hasMore || isLoading || gettingMore?.isActive == true) return
        gettingMore = scope.launch {
            try {
                val page = api.more(token)
                val known = tracks.map { it.id }.toSet()
                next = page.next
                tracks = tracks + page.tracks.filter { it.id !in known }
                pages++
            } catch (_: IOException) { next = null }
        }
    }

    companion object {
        /** YouTube refuses apps that ask for too much. This many pages are about 200 results. */
        private const val MOST_PAGES = 10

        /** The artist the search is about, if it is about one, and others worth showing. */
        fun artistsOf(term: String, channels: List<YouTubeApi.Channel>): Pair<String?, List<String>> {
            val key = term.key()
            fun fits(name: String) = name.key().let { it.length > 2 && key.length > 2 && (key.startsWith(it) || it.startsWith(key)) }
            // Channels are often written "ImagineDragons".
            fun spelled(name: String) = ArtistGuide.matching(name).firstOrNull { it.key() == name.key() }
                ?: if (key == name.key() && ' ' in term && ' ' !in name) term.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else name
            val real = channels.filter { it.isArtist }.map { spelled(it.name) }
            val main = real.firstOrNull(::fits) ?: ArtistGuide.matching(term).firstOrNull(::fits)
            val names = listOfNotNull(main) + real
            return main to (names + if (main != null) ArtistGuide.similar(main, names, 8) else emptyList()).distinctBy(String::key)
        }
    }
}

/** What the artist page shows. */
class ArtistInfo(val top: List<Track>, val newest: List<Pair<Track, String>>, val playlists: List<OnlinePlaylist>) {
    companion object {
        suspend fun load(name: String, api: YouTubeApi): ArtistInfo = coroutineScope {
            val popular = async { api.dated(name, YouTubeApi.Order.VIEWS) }
            val recent = async { try { api.dated("$name new song", YouTubeApi.Order.THIS_YEAR) } catch (_: IOException) { emptyList() } }
            val lists = async { try { api.playlists(name) } catch (_: IOException) { emptyList() } }
            val top = SongGroup.make(popular.await().map { it.first }.filter { belongs(it, name) }).map { it.main }
            val known = top.map(TasteModel::song).toSet()
            val new = recent.await().filter { belongs(it.first, name) && TasteModel.song(it.first) !in known }.sortedBy { days(it.second) }
            val shown = SongGroup.make(new.map { it.first }).map { it.main.id }.toSet()
            ArtistInfo(top, new.filter { it.first.id in shown }, lists.await())
        }

        /** Songs of this artist, without mixes and talks about them. */
        fun belongs(track: Track, name: String) = name.key() in (track.title + track.artist).key() && !track.isSpoken && track.duration in 60.0..900.0 && track.tag !in setOf("Mix", "Mashup", "Karaoke")

        private val age = Regex("(\\d+) (day|week|month|year)")
        /** "3 weeks ago" → 21 */
        fun days(text: String): Int {
            val (n, unit) = (age.find(text) ?: return if (text.contains("hour") || text.contains("minute")) 0 else Int.MAX_VALUE).destructured
            return n.toInt() * when (unit) { "day" -> 1; "week" -> 7; "month" -> 30; else -> 365 }
        }
    }
}
