package io.github.imafdi.hum

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import kotlin.math.pow

/** The music in a Spotify data download. Files with anything else (address, payments, messages) are never read. */
class SpotifyArchive private constructor(documents: List<Pair<String, JsonElement>>, now: Long) {
    data class Song(val title: String, val artist: String)
    class Collection(val name: String, val songs: List<Song>)
    class Artist(val name: String, val plays: Int, val score: Double)

    val playlists: List<Collection>
    val liked: List<Song>
    var artists: List<Artist> = emptyList(); private set
    var top: List<Pair<Song, Int>> = emptyList(); private set
    var years: IntRange? = null; private set
    /** How long songs last, learned from plays that ran to the end. */
    var lengths: Map<Song, Double> = emptyMap(); private set

    val hasHistory get() = artists.isNotEmpty()

    class NoMusic : IOException("There are no playlists, liked songs or listening history in this file. Choose the ZIP you got from Spotify's “Download your data”.")

    init {
        // Spotify doesn't document the layout, so a file that looks different gives nothing instead of an error.
        fun files(prefix: String) = documents.filter { it.first.startsWith(prefix) }.map { it.second }
        playlists = files("playlist").flatMap(::playlists)
        liked = files("yourlibrary").flatMap { ((it as? JsonObject)?.get("tracks") as? JsonArray).orEmpty().mapNotNull(::song) }.distinct()
        // The short history covers the same months as the full one.
        summarise(files("streaming_history").flatMap(::plays).ifEmpty { files("streaminghistory").flatMap(::plays) }, now)
        if (playlists.isEmpty() && liked.isEmpty() && artists.isEmpty()) throw NoMusic()
    }

    private class Play(val song: Song, val end: Long, val seconds: Double, val finished: Boolean, val skipped: Boolean)

    private fun playlists(document: JsonElement): List<Collection> {
        val lists = (document as? JsonObject)?.get("playlists") as? JsonArray ?: document as? JsonArray ?: return emptyList()
        return lists.filterIsInstance<JsonObject>().mapNotNull { list ->
            val songs = (list["items"] as? JsonArray).orEmpty().mapNotNull { song((it as? JsonObject)?.get("track")) }.distinct()
            if (songs.isEmpty()) null else Collection(text(list, "name") ?: "Spotify Playlist", songs)
        }
    }

    private fun plays(document: JsonElement): List<Play> = (document as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { row ->
        // Podcasts and entries that lost their names have no song.
        val song = song(row) ?: return@mapNotNull null
        val seconds = (text(row, "ms_played", "msPlayed")?.toDoubleOrNull() ?: return@mapNotNull null) / 1000
        val end = text(row, "ts")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: text(row, "endTime")?.let { runCatching { LocalDateTime.parse(it, short).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull() }
            ?: return@mapNotNull null
        val reason = text(row, "reason_end")
        Play(song, end, seconds, reason == "trackdone", (text(row, "skipped") == "true" || reason == "fwdbtn") && seconds < 20)
    }

    private fun summarise(plays: List<Play>, now: Long) {
        if (plays.isEmpty()) return
        val counts = HashMap<String, Int>()
        val scores = HashMap<String, Double>()
        for (play in plays) {
            // A year ago counts half as much as today.
            val age = 0.5.pow(maxOf(0L, now - play.end) / (365.0 * DAY))
            if (play.skipped) scores.merge(play.song.artist, -1.5 * age, Double::plus)
            if (play.seconds < 30) continue
            counts.merge(play.song.artist, 1, Int::plus)
            scores.merge(play.song.artist, age, Double::plus)
        }
        artists = counts.filter { scores.getValue(it.key) > 0 }.map { Artist(it.key, it.value, scores.getValue(it.key)) }
            .sortedWith(compareByDescending<Artist> { it.score }.thenBy { it.name })
        val heard = plays.filter { it.seconds >= 30 }.groupBy { it.song }
        top = heard.map { it.key to it.value.size }.sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenBy { it.first.title }).take(5)
        lengths = heard.mapValues { entry -> entry.value.filter { it.finished }.map { it.seconds }.sorted() }.filter { it.value.isNotEmpty() }.mapValues { it.value[it.value.size / 2] }
        val all = plays.map { Instant.ofEpochMilli(it.end).atOffset(ZoneOffset.UTC).year }
        years = all.min()..all.max()
    }

    companion object {
        private val short = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private const val LARGEST = 300 shl 20

        /** The names Spotify gives the files Hum needs. */
        fun isMusic(path: String): Boolean {
            val name = path.substringAfterLast('/').lowercase()
            if (!name.endsWith(".json") || "__MACOSX" in path || listOf("podcast", "audiobook", "video").any { it in name }) return false
            return listOf("playlist", "yourlibrary", "streaminghistory", "streaming_history").any(name::startsWith)
        }

        /** `files` are names with a way to open each. A ZIP or single JSON files. */
        fun read(files: List<Pair<String, () -> InputStream>>, now: Long = System.currentTimeMillis()): SpotifyArchive {
            val documents = mutableListOf<Pair<String, JsonElement>>()
            fun add(name: String, stream: InputStream) {
                val text = limited(stream).toString(Charsets.UTF_8.name())
                runCatching { json.parseToJsonElement(text) }.getOrNull()?.let { documents += name.substringAfterLast('/').lowercase() to it }
            }
            for ((name, open) in files) open().use { stream ->
                if (name.endsWith(".json", ignoreCase = true)) {
                    if (isMusic(name)) add(name, stream)
                } else try {
                    ZipInputStream(stream.buffered()).use { zip ->
                        var entries = 0
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            entries++
                            if (isMusic(entry.name)) add(entry.name, zip)
                        }
                        if (entries == 0) throw IOException("This isn't a ZIP file Hum can open.")
                    }
                } catch (e: IllegalArgumentException) { throw IOException("This ZIP is damaged. Try downloading it again.", e) }
            }
            return SpotifyArchive(documents, now)
        }

        private fun limited(stream: InputStream): ByteArrayOutputStream {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) return out
                out.write(buffer, 0, read)
                if (out.size() > LARGEST) throw IOException("A file in this ZIP is too large to read.")
            }
        }

        private fun text(item: JsonObject, vararg keys: String) = keys.firstNotNullOfOrNull { key -> item[key].text()?.trim()?.ifEmpty { null } }

        private fun song(node: JsonElement?): Song? {
            val item = node as? JsonObject ?: return null
            val title = text(item, "trackName", "master_metadata_track_name", "track", "name") ?: return null
            return Song(tidy(title), text(item, "artistName", "master_metadata_album_artist_name", "artist") ?: return null)
        }

        private val credits = Regex("\\s*[(\\[]\\s*(?:feat\\.?|ft\\.?|with|from)\\s[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
        private val editions = Regex("\\s+-\\s+(?:from\\s.*|(?:\\d{4}\\s+)?(?:digital\\s+)?remaster(?:ed)?.*|single version|radio edit|original mix|bonus track)$", RegexOption.IGNORE_CASE)
        private val versions = listOf("live" to "Live", "remix" to "Remix", "acoustic" to "Acoustic", "lo-?fi" to "Lofi", "slowed" to "Slowed")
            .map { Regex("\\s+-\\s+[^-]*\\b${it.first}\\b[^-]*$", RegexOption.IGNORE_CASE) to it.second }

        /** "Kesariya - From "Brahmastra"" → "Kesariya", "Yellow - Live in Paris" → "Yellow (Live)" */
        fun tidy(title: String): String {
            val name = title.replace(credits, "").replace(editions, "")
            val version = versions.firstOrNull { it.first.containsMatchIn(name) }
            return (if (version == null) name else name.replace(version.first, "") + " (${version.second})").ifEmpty { title }
        }
    }
}
