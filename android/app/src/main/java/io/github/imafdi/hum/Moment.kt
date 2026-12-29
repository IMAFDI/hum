package io.github.imafdi.hum

import androidx.compose.ui.graphics.Color

/** One choice on the "Right for now" card. */
class Pick(val chip: String, val name: String, val note: String, query: String, songsOnly: Boolean = true,
           /** Null leaves the listener's own sleep timer alone. */
           val sleep: Sleep? = null) {
    val source = TrackSource.Search(name, query, songsOnly)
}

/** When the listener wants the music to stop. */
sealed interface Sleep {
    data object Off : Sleep
    data object EndOfTrack : Sleep
    data class Minutes(val minutes: Int) : Sleep
}

enum class Moment(val background: Color, val ink: Color = Color(0xFF211205)) {
    MORNING(Color(0xFFF4B14D)), DAY(Color(0xFF99D6C2)), EVENING(Color(0xFFFF8F6B)), NIGHT(Color(0xFF25337A), Color.White);

    /** `artist` is who the listener plays most, `language` one they chose. */
    fun picks(artist: String?, language: String?): List<Pick> {
        val spoken = language?.let { "$it " }.orEmpty()
        val mine = artist?.let { "$it " } ?: spoken
        return when (this) {
            MORNING -> listOf(
                Pick("Commute", "Commute songs", artist?.let { "Upbeat, starting with $it" } ?: "Upbeat songs to get going", mine + "upbeat hit songs"),
                Pick("Wake up", "Easy wake-up", "Soft songs to start slowly", spoken + "soft morning acoustic songs"),
                Pick("Podcast", "Podcast for the ride", "Full episodes", spoken + "podcast full episode", songsOnly = false))
            DAY -> listOf(
                Pick("Focus", "Deep focus", "Music without words", "deep focus instrumental music", songsOnly = false),
                Pick("Lofi", "Lofi for work", "Slow beats in the background", spoken + "lofi songs"),
                Pick("Lift", "Afternoon lift", "Bright songs for a break", spoken + "feel good songs"))
            EVENING -> listOf(
                Pick("Ride home", "Ride home", artist?.let { "Sing-alongs, starting with $it" } ?: "Songs to sing along to", mine + "best songs"),
                Pick("Unwind", "Unwind", "Easy songs after work", spoken + "chill evening songs"),
                Pick("Workout", "Evening workout", "Fast and loud", spoken + "workout songs"))
            NIGHT -> listOf(
                Pick("Wind down", "Wind down", "Soft songs, stops after 30 min", spoken + "soft slow night songs", sleep = Sleep.Minutes(30)),
                Pick("Rain", "Rain and lofi", "Gentle sounds, plays all night", "rain lofi sleep music", songsOnly = false, sleep = Sleep.Off),
                Pick("Story", "Bedtime story", "Stops when the story ends", spoken + "bedtime story for sleep", songsOnly = false, sleep = Sleep.EndOfTrack))
        }
    }

    companion object {
        fun at(hour: Int) = when (hour) { in 5..10 -> MORNING; in 11..16 -> DAY; in 17..20 -> EVENING; else -> NIGHT }
    }
}
