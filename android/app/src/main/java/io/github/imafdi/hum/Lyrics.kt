package io.github.imafdi.hum

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class Lyrics(
    val lines: List<Line>,
    /** The times surely fit this video. Otherwise they are the best guess, and the listener can line them up. */
    val isTimed: Boolean,
    /** The lines have times, so they follow the song. */
    val hasTimes: Boolean = true,
) {
    data class Line(val time: Double, val text: String)

    val firstLine get() = lines.firstOrNull { it.text != "♪" }?.time ?: 0.0
    fun index(position: Double) = lines.indexOfLast { it.time <= position }

    companion object {
        private val stamp = Regex("^\\s*\\[(\\d+):(\\d+(?:\\.\\d+)?)]")

        /** Reads LRC: "[01:12.40] Golden hour drive". A line can carry several times. */
        fun parse(text: String): Lyrics? {
            val lines = text.lines().flatMap { row ->
                var rest = row
                val times = mutableListOf<Double>()
                while (true) {
                    val found = stamp.find(rest) ?: break
                    times += found.groupValues[1].toDouble() * 60 + found.groupValues[2].toDouble()
                    rest = rest.substring(found.range.last + 1)
                }
                times.map { Line(it, rest.trim().ifEmpty { "♪" }) }
            }.sortedBy { it.time }
            return if (lines.size > 3) Lyrics(lines, isTimed = true) else null
        }
    }
}

/** Lyrics from lrclib.net, a free community database. Only the song name and artist are sent. */
class LyricsStore(private val client: OkHttpClient) {
    @Serializable
    data class Hit(val trackName: String? = null, val duration: Double? = null, val plainLyrics: String? = null, val syncedLyrics: String? = null)
    private class Answer(val lyrics: Lyrics?)
    private val cache = ConcurrentHashMap<String, Answer>()

    suspend fun lyrics(track: Track): Lyrics? {
        val key = "${track.id}|${track.name}|${track.by}" // another name finds other lyrics
        cache[key]?.let { return it.lyrics }
        if (track.needsMatch || track.isSpoken || track.duration >= TitleCleaner.LONG_TRACK) return null
        return try {
            var found = best(search("track_name" to track.name, "artist_name" to track.leadArtist), track, sameArtist = true)
            // The channel is often a film label, not the singer. Then the length has to prove it's the same song.
            if (found?.isTimed != true) found = best(search("q" to track.name), track, sameArtist = false) ?: found
            cache[key] = Answer(found)
            found
        } catch (_: IOException) { null } // Not remembered, so it's tried again next time.
    }

    private suspend fun search(vararg query: Pair<String, String>): List<Hit> = withContext(Dispatchers.IO) {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply { query.forEach { addQueryParameter(it.first, it.second) } }.build()
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Lyrics aren't available (${it.code}).")
            try { json.decodeFromString<List<Hit>>(it.body.string()) } catch (e: IllegalArgumentException) { throw IOException(e) }
        }
    }

    private class Entry(val hit: Hit, val length: Double, val lyrics: Lyrics)

    companion object {
        private val brackets = Regex("[(\\[].*?[)\\]]")
        private fun key(s: String) = s.replace(brackets, "").lowercase().filter(Char::isLetter)

        fun best(all: List<Hit>, track: Track, sameArtist: Boolean): Lyrics? {
            val name = key(track.name)
            val hits = all.filter {
                val other = key(it.trackName.orEmpty())
                name.isNotEmpty() && (other == name || sameArtist && other.isNotEmpty() && (name in other || other in name))
            }
            // A remix or slowed version only follows lyrics made for one.
            val timed = hits.mapNotNull { hit -> hit.duration?.let { length -> hit.syncedLyrics?.let(Lyrics::parse)?.let { Entry(hit, length, it) } } }
                .filter { track.tag == null || it.hit.trackName.orEmpty().contains(track.tag!!, ignoreCase = true) }
            fun gap(e: Entry) = abs(e.length - track.duration)
            fun sameStart(a: Entry, b: Entry) = abs(a.lyrics.firstLine - b.lyrics.firstLine) <= 1
            val near = timed.filter { gap(it) <= if (sameArtist) 3 else 2 }

            // The length most entries agree on is the song itself. A music video with an intro or a scene in it is longer.
            fun agreeing(e: Entry) = timed.count { abs(it.length - e.length) <= 2 }
            val song = timed.maxWithOrNull(compareBy(::agreeing).thenByDescending(::gap))
            var trusted = near
            if (song != null && gap(song) > 3) {
                // Many entries carry a video's length but the song's times. Only believe those that were timed anew.
                val others = timed.filter { gap(it) > 3 }
                trusted = near.filter { entry -> others.none { sameStart(it, entry) } }
            }
            // The same lines listed for a clearly shorter recording too: this may be the video of that song, so don't guess.
            trusted = trusted.filter { entry ->
                val shorter = timed.count { it.length < track.duration - 3 && sameStart(it, entry) }
                shorter == 0 || shorter * 3 < near.count { sameStart(it, entry) }
            }
            // Entries disagree now and then. The start most of them share wins, then the closest length.
            trusted.maxWithOrNull(compareBy<Entry> { entry -> trusted.count { sameStart(it, entry) } }.thenByDescending { Math.round(gap(it)) })?.let { return it.lyrics }
            if (!sameArtist && near.isEmpty()) return null
            timed.maxByOrNull(::agreeing)?.let { return it.lyrics.copy(isTimed = false) }
            val plain = hits.firstNotNullOfOrNull { it.plainLyrics?.ifBlank { null } }
            if (!sameArtist || plain == null) return null
            return Lyrics(plain.lines().map { Lyrics.Line(0.0, it.trim()) }, isTimed = false, hasTimes = false)
        }
    }
}
