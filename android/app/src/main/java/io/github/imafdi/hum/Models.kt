package io.github.imafdi.hum

import kotlinx.serialization.Serializable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class Track(val id: String, val title: String, val artist: String, val duration: Double) {
    /** Title, artist and tag for display. `title` and `artist` stay as YouTube sent them. */
    val name get() = clean.name
    val by get() = clean.artist
    val tag get() = clean.tag

    /** "Ali Sethi x Shae Gill" → "Ali Sethi" */
    val leadArtist get() = by.split(separators, 2).first().ifBlank { by }

    /** Talk of any kind, not music. */
    val isSpoken get() = tag == "Podcast" || clean.isSpoken

    private val clean: CleanTitle get() {
        val clean = cleaned.getOrPut(this) { TitleCleaner.clean(title, artist, duration) }
        return Names[id]?.let { clean.copy(name = it.name, artist = it.artist) } ?: clean
    }

    /** Songs from Spotify have no video until they're first played. */
    val needsMatch get() = id.startsWith(UNMATCHED)

    val thumbnail get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    val artwork get() = "https://i.ytimg.com/vi/$id/hq720.jpg"
    val link get() = "https://youtu.be/$id"

    companion object {
        private const val UNMATCHED = "find:"
        private val cleaned = ConcurrentHashMap<Track, CleanTitle>()
        private val separators = Regex("\\s*[,&]\\s*|\\s+x\\s+|\\s+and\\s+(?!the\\b)", RegexOption.IGNORE_CASE)

        fun wanted(title: String, artist: String, duration: Double = 0.0) =
            Track(UNMATCHED + title.key() + "|" + artist.key(), title, artist, duration)
    }
}

@Serializable
data class Playlist(
    val name: String,
    val tracks: List<Track> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
    /** Set when the playlist was added from a YouTube link. */
    val youtubeId: String? = null,
    /** Its name on Spotify, when it came from there. */
    val spotifyName: String? = null,
)

/** Everything that opens as a page of tracks. */
sealed interface TrackSource {
    data object Liked : TrackSource
    data object History : TrackSource
    data object Songs : TrackSource
    data object Podcasts : TrackSource
    /** Made by the Recommender. */
    data object Daily : TrackSource
    data object Fresh : TrackSource
    data class List(val id: String) : TrackSource
    data class Artist(val name: String) : TrackSource
    data class Mix(val name: String, val seed: Track) : TrackSource
    data class Search(val name: String, val query: String, val songsOnly: Boolean = true) : TrackSource {
        /** Several searches in one, for a blend. */
        val parts get() = query.split('|')
    }
    /** An artist's most played songs. */
    data class Top(val name: String) : TrackSource
    /** A playlist on YouTube that isn't in the library. */
    data class Online(val list: OnlinePlaylist) : TrackSource

    val isSuggested get() = this == Daily || this == Fresh
    val isRemote get() = isSuggested || this is Mix || this is Search || this is Top || this is Online
}

/** For comparing names: only letters and digits, lowercase. */
fun String.key() = lowercase().filter(Char::isLetterOrDigit)

/** 75 → "1:15", 3723 → "1:02:03" */
fun Double.clock(): String {
    val s = coerceAtLeast(0.0).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun count(number: Int, one: String) = if (number == 1) "1 $one" else "%,d %ss".format(number, one)
