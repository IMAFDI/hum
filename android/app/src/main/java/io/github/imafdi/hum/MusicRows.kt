package io.github.imafdi.hum

import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The rows of the Music tab. Titles stay, the songs under them change every six hours. */
object MusicRows {
    /** Changes four times a day. */
    fun slot(now: Long) = (now / 21_600_000).toInt()

    fun rows(languages: List<String>, now: Long = System.currentTimeMillis()): List<TrackSource.Search> {
        val chosen = languages.ifEmpty { listOf("Hindi", "Punjabi", "English") }
        val slot = slot(now)
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val year = today.year
        val month = today.month.getDisplayName(TextStyle.FULL, Locale.US)
        // The mood rows take turns between the listener's languages.
        val l = chosen[slot % chosen.size]
        fun language(name: String) = when (name) {
            "Hindi" -> "Bollywood" to listOf("bollywood hit songs", "new bollywood songs $year", "bollywood romantic songs", "bollywood dance songs", "bollywood 2000s songs")
            "English" -> "English pop" to listOf("english pop hit songs", "new english songs $year", "english love songs", "english dance hits", "2010s pop songs")
            "Urdu" -> "Urdu" to listOf("urdu songs", "coke studio pakistan songs", "pakistani drama ost songs", "urdu ghazal", "new pakistani songs $year")
            else -> name to listOf("$name hit songs", "new $name songs $year", "$name love songs", "$name party songs", "$name sad songs")
        }
        val all = listOf(
            "Trending songs" to listOf("trending songs official video", "top songs this week", "viral songs $year", "most popular songs $year"),
            "New this month" to listOf("new songs $month $year", "new $l songs $month $year", "latest $l songs", "new official video $month $year"),
        ) + chosen.map(::language) + listOf(
            "Romantic" to listOf("$l romantic songs", "$l love songs", "new $l love songs", "$l wedding songs"),
            "Party" to listOf("$l party songs", "$l dance songs", "$l dj songs", "$l club hits"),
            "Sad songs" to listOf("$l sad songs", "$l heartbreak songs", "$l emotional songs", "$l breakup songs"),
            "90s hits" to listOf("90s $l songs", "90s $l love songs", "best of 90s $l", "90s $l dance songs"),
            "Hip-hop" to listOf("$l rap songs", "$l hip hop songs", "new $l rap $year", "best rap songs"),
            "Indie" to listOf("$l indie songs", "indian indie songs", "indie pop songs", "new indie songs $year"),
            "Unplugged" to listOf("$l unplugged songs", "$l acoustic songs", "$l acoustic cover", "$l live session"),
        ) + listOf("Hindi", "Punjabi", "English").filter { it !in chosen }.map(::language)
        return all.map { (title, searches) ->
            // Two different searches at a time. Rows start at different places, so they don't all repeat together.
            val n = searches.size
            val start = slot + title.sumOf { it.code }
            val first = start % n
            val step = 1 + start / n % (n - 1)
            TrackSource.Search(title, searches[first] + "|" + searches[(first + step) % n])
        }
    }

    /** Another order for every slot, the same until the next one. */
    fun mixed(tracks: List<Track>, now: Long = System.currentTimeMillis()): List<Track> {
        val slot = slot(now)
        return tracks.sortedBy { track -> (slot.toString() + track.id).encodeToByteArray().fold(-3750763034362895579L) { hash, byte -> (hash xor byte.toLong()) * 1_099_511_628_211L } }
    }
}
