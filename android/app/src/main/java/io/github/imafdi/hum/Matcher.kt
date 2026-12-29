package io.github.imafdi.hum

import java.io.IOException
import kotlin.math.abs

/** Finds the YouTube video for a song that came from Spotify. */
class Matcher(private val api: YouTubeApi) {
    class NotFound(name: String) : IOException("Hum couldn't find “$name” on YouTube.")

    suspend fun candidates(wanted: Track, query: String? = null): List<Track> {
        val found = api.search(query ?: "${wanted.title} ${wanted.artist}")
        // Someone who searches by hand knows better what fits.
        return if (query == null) rank(found, wanted).map { it.first } else found
    }

    suspend fun find(wanted: Track): Track {
        val best = rank(api.search("${wanted.title} ${wanted.artist}"), wanted).firstOrNull()
        if (best == null || best.second < 4) throw NotFound(wanted.name)
        return named(best.first, wanted)
    }

    companion object {
        private val brackets = Regex("\\(.*?\\)")

        /** Plays the video but keeps Spotify's names, which are cleaner than YouTube's. */
        fun named(video: Track, wanted: Track) = Track(video.id, wanted.title, wanted.artist, video.duration)

        fun rank(found: List<Track>, wanted: Track): List<Pair<Track, Double>> {
            val title = wanted.name.replace(brackets, "").key()
            val artist = wanted.leadArtist.key()
            val tag = TitleCleaner.tag(wanted.title, 200.0)
            return found.mapIndexed { place, track ->
                var score = -0.1 * place
                val all = track.title.key()
                score += if (track.name.key() == title) 3.0 else if (title in all) 2.0 else 0.0
                score += if (artist in track.artist.key() || artist in track.by.key()) 3.0 else if (artist in all) 2.0 else 0.0
                if (wanted.duration > 0) {
                    val gap = abs(track.duration - wanted.duration)
                    score += if (gap <= 3) 3.0 else if (gap <= 12) 1.5 else if (gap > 60) -3.0 else 0.0
                } else if (track.duration > 600) score -= 3
                // A remix or live version only when that's what was asked for.
                if (track.tag != tag) score -= if (track.tag == null) 1 else 3
                track to score
            }.sortedByDescending { it.second }
        }
    }
}
