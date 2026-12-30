package io.github.imafdi.hum

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow

/** Out of ten suggested songs, `known` are ones the listener already knows or by artists they like. */
@Serializable
enum class Balance(val label: String, val known: Int) { FAMILIAR("Familiar", 7), MIX("A mix", 5), NEW("New", 3) }

/** What the listener told Hum, in the setup or on the taste page. */
@Serializable
data class Taste(
    val languages: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val balance: Balance = Balance.FAMILIAR,
    val isSetUp: Boolean = false,
    val hiddenArtists: List<String> = emptyList(),
    val hiddenTracks: List<Track> = emptyList(),
    /** Things Hum learned and was told to forget. Listening from before that time no longer counts for them. */
    val forgotten: Map<String, Long> = emptyMap(),
) {
    /** One of the chosen languages, a different one each day. */
    fun language(day: Long = today()): String? = languages.sorted().let { if (it.isEmpty()) null else it[(day % it.size).toInt()] }

    fun forget(id: String, now: Long = System.currentTimeMillis()) = copy(forgotten = forgotten + (id to now))
    fun sameChoices(other: Taste) = languages == other.languages && artists == other.artists && themes == other.themes &&
        balance == other.balance && forgotten == other.forgotten
}

fun today(): Long = java.time.LocalDate.now().toEpochDay()

@Serializable
data class Suggestion(val track: Track, val reason: String)

/** Something that was played or skipped. */
@Serializable
data class Event(val track: Track, val at: Long, val finished: Boolean = false) {
    val hour get() = hourOf(at)
}

/** Years of listening elsewhere, as one steady weight per artist. New listening grows past it. */
@Serializable
data class Past(val made: Long, val artists: List<Artist>) {
    @Serializable data class Artist(val name: String, val strength: Double)
}

private fun hourOf(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).hour

/**
 * Turns listening into preferences, and candidates into a list worth playing. Everything stays on the phone.
 * Hand-tuned weights. They live in this one class, so change them here if suggestions feel off.
 */
class TasteModel(val taste: Taste, plays: List<Event>, skips: List<Event>, private val liked: List<Track>, past: Past? = null, private val now: Long = System.currentTimeMillis()) {
    class Candidate(val track: Track, var hits: Double, val reason: String)
    data class Fact(val id: String, val title: String, val detail: String)
    class Artist(val name: String, val strength: Double, val isPicked: Boolean)

    val weights = HashMap<String, Double>()
    private val names = HashMap<String, String>()
    private val hiddenArtists = taste.hiddenArtists.map { it.key() }.toSet()
    private val hiddenSongs = taste.hiddenTracks.map(::song).toSet()

    private fun forgottenAt(id: String) = taste.forgotten[id] ?: 0
    private fun counts(event: Event) = event.at > forgottenAt("everything") && event.at > forgottenAt("artist:" + event.track.leadArtist.key())
    private val plays = plays.filter(::counts)
    private val skips = skips.filter(::counts)

    /** Three weeks ago counts half as much as today. */
    private fun age(event: Event) = 0.5.pow((now - event.at) / (21.0 * DAY))

    init {
        fun add(name: String, amount: Double) {
            val key = name.key()
            if (key.isEmpty() || TitleCleaner.isLabel(name)) return
            weights.merge(key, amount, Double::plus)
            names.putIfAbsent(key, name)
        }
        taste.artists.forEach { add(it, 3.0) }
        // Capped, so that a big moved library doesn't drown out everything played since.
        liked.groupBy { it.leadArtist.key() }.values.forEach { add(it[0].leadArtist, 2.0 * minOf(it.size, 4)) }
        if (past != null && past.made > forgottenAt("everything")) {
            past.artists.filter { past.made > forgottenAt("artist:" + it.name.key()) }.forEach { add(it.name, 6 * it.strength) }
        }
        this.plays.filter { !it.track.isSpoken }.forEach { add(it.track.leadArtist, (if (it.finished) 1.5 else 1.0) * age(it)) }
        this.skips.forEach { add(it.track.leadArtist, -1.5 * age(it)) }
    }

    private fun weight(track: Track) = weights[track.leadArtist.key()] ?: 0.0

    fun isHidden(track: Track) = track.leadArtist.key() in hiddenArtists || track.by.key() in hiddenArtists || song(track) in hiddenSongs

    /** Artists that count for something, strongest first. `strength` is 0 to 1. */
    val artists: List<Artist> get() {
        val picked = taste.artists.map { it.key() }.toSet()
        val top = maxOf(weights.values.maxOrNull() ?: 1.0, 1.0)
        return weights.filter { (key, value) -> (value > 0.5 || key in picked) && key !in hiddenArtists }.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .map { Artist(names[it.key] ?: it.key, maxOf(0.04, it.value / top), it.key in picked) }
    }

    // What Hum has learned

    val facts: List<Fact> get() {
        val facts = mutableListOf<Fact>()
        val songs = plays.filter { !it.track.isSpoken }
        val played = songs.groupBy { it.track.leadArtist.key() }
        val skipped = skips.groupBy { it.track.leadArtist.key() }
        for ((key, name) in names.entries.sortedWith(compareByDescending<Map.Entry<String, String>> { weights[it.key] ?: 0.0 }.thenBy { it.key })) {
            val s = skipped[key].orEmpty().size
            val all = played[key].orEmpty().size + s
            val finished = played[key].orEmpty().count { it.finished }
            if (all >= 5 && finished * 10 >= all * 7) facts += Fact("artist:$key", "You finish most $name songs", "$finished of your last $all")
            if (s >= 4 && s * 10 >= all * 6) facts += Fact("artist:$key", "You often skip $name", "$s of the last $all")
        }
        for ((tag, plural) in tagNames) {
            val (p, s) = tagCounts(tag)
            if (p + s >= 5 && s * 10 >= (p + s) * 6) facts += Fact("tag:$tag", "You skip $plural early", "$s of the last ${p + s}")
            if (p >= 6 && p * 4 >= songs.size) facts += Fact("tag:$tag", "You enjoy $plural", "$p of your last ${songs.size} songs")
        }
        val night = songs.filter { (it.hour >= 22 || it.hour < 4) && it.at > forgottenAt("night") }
        night.groupBy { it.track.leadArtist.key() }.entries.sortedWith(compareByDescending<Map.Entry<String, List<Event>>> { it.value.size }.thenBy { it.key }).firstOrNull()?.let { (key, events) ->
            val name = names[key]
            if (name != null && events.size >= 5 && events.size * 5 >= night.size * 2) facts += Fact("night", "You play $name late at night", "${events.size} of ${night.size} songs after 10 pm")
        }
        return facts.take(6)
    }

    private fun tagCounts(tag: String): Pair<Int, Int> {
        fun count(events: List<Event>) = events.count { it.track.tag == tag && it.at > forgottenAt("tag:$tag") }
        return count(plays) to count(skips)
    }

    // Choosing songs

    /** Favourites to look for similar songs with: liked, finished, recent, and played around this time of day. */
    fun seeds(count: Int): List<Track> {
        val scores = HashMap<String, Double>()
        val tracks = HashMap<String, Track>()
        fun add(track: Track, amount: Double) { tracks[track.id] = track; scores.merge(track.id, amount, Double::plus) }
        liked.filter { !it.isSpoken && !it.needsMatch }.forEach { add(it, 2.0) }
        for (event in plays) {
            if (event.track.isSpoken || event.track.duration >= TitleCleaner.LONG_TRACK) continue
            val apart = abs(event.hour - hourOf(now))
            val sameTime = minOf(apart, 24 - apart) <= 2 && event.at > forgottenAt("night")
            add(event.track, (if (event.finished) 1.5 else 1.0) * (if (sameTime) 1.5 else 1.0) * age(event))
        }
        skips.forEach { event -> scores.computeIfPresent(event.track.id) { _, score -> score - 1.5 } }
        val perArtist = HashMap<String, Int>()
        return scores.entries.filter { it.value > 0 && !isHidden(tracks.getValue(it.key)) }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).map { tracks.getValue(it.key) }
            .filter { perArtist.merge(it.leadArtist.key(), 1, Int::plus)!! <= 2 }.take(count)
    }

    /** The best `count` candidates: `known` of every ten familiar, no artist more than twice in any ten, no song twice. */
    fun pick(count: Int, candidates: List<Candidate>, known: Int, avoiding: Set<String> = emptySet(), salt: Int = 0): List<Suggestion> {
        val day = Math.floorDiv(now, DAY)
        val recent = plays.filter { it.at > now - 2 * DAY }.map { song(it.track) }.toSet()
        val skipped = skips.map { song(it.track) }.toSet()
        val owned = (liked + plays.map { it.track }).map(::song).toSet()

        fun score(c: Candidate): Double {
            val weight = weight(c.track)
            var score = minOf(c.hits, 4.0) * 0.8 + 3 * weight / (abs(weight) + 4)
            c.track.tag?.let { tag ->
                val (p, s) = tagCounts(tag)
                if (p + s >= 5) score += 2.0 * (p - s) / (p + s)
                if (tag == "Karaoke") score -= 2
            }
            if (song(c.track) in recent) score -= 3
            if (song(c.track) in skipped) score -= 4
            // A little chance, the same all day, so that tomorrow's list differs.
            val dice = (c.track.id + (day + salt)).encodeToByteArray().fold(-3750763034362895579L) { hash, byte -> (hash xor byte.toLong()) * 1_099_511_628_211L }
            // Asked for another list: more chance, or the same favourites come out on top again.
            return score + (dice ushr 1) % 1000 / 1000.0 * if (salt == 0) 1 else 3
        }
        val seen = avoiding.toHashSet()
        val ranked = candidates.filter { !it.track.needsMatch && it.track.duration in 60.0..600.0 && !it.track.isSpoken && !isHidden(it.track) }
            .map { it to score(it) }.sortedWith(compareByDescending<Pair<Candidate, Double>> { it.second }.thenBy { it.first.track.id }).map { it.first }
            .filter { seen.add(song(it.track)) }
        val pools = ranked.partition { weight(it.track) > 0.5 || song(it.track) in owned }.toList().map { it.toMutableList() }

        val result = mutableListOf<Candidate>()
        while (result.size < count && pools.any { it.isNotEmpty() }) {
            val n = result.size % 10
            // Spreads the new songs evenly instead of putting them all at the end.
            val order = if ((n + 1) * known / 10 > n * known / 10) pools else pools.reversed()
            val lastNine = result.takeLast(9).groupingBy { it.track.leadArtist.key() }.eachCount()
            val pool = order.firstOrNull { pool -> pool.any { (lastNine[it.track.leadArtist.key()] ?: 0) < 2 } }
            result += if (pool != null) pool.removeAt(pool.indexOfFirst { (lastNine[it.track.leadArtist.key()] ?: 0) < 2 })
            else order.first { it.isNotEmpty() }.removeAt(0) // Only repeats of the same few artists are left.
        }
        return result.map { c ->
            Suggestion(c.track, if (weight(c.track) > 0.5) "Because you like ${names[c.track.leadArtist.key()] ?: c.track.leadArtist}" else c.reason)
        }
    }

    companion object {
        /** The same song uploaded twice gives the same key. */
        fun song(track: Track) = track.name.key()

        private val tagNames = sortedMapOf("Remix" to "remixes", "Slowed" to "slowed songs", "Lofi" to "lofi versions", "Live" to "live versions",
            "Cover" to "covers", "Mashup" to "mashups", "Acoustic" to "acoustic versions", "Karaoke" to "karaoke tracks")
    }
}
