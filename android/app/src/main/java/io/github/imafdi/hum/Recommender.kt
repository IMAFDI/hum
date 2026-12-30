package io.github.imafdi.hum

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields

/** Makes the Daily Mix, the weekly "New for You" and what plays when the queue ends. */
class Recommender(private val library: Library, private val api: YouTubeApi, private val file: File, private val scope: CoroutineScope) {
    @Serializable private data class Made(val at: Long, val taste: Taste, val items: List<Suggestion>)
    @Serializable private data class Saved(val daily: Made? = null, val fresh: Made? = null)
    private class Found(val at: Long, val taste: Taste, val pool: List<TasteModel.Candidate>)

    // Only a cache: if it can't be read, new lists are made.
    private var saved by mutableStateOf(runCatching { json.decodeFromString<Saved>(file.readText()) }.getOrDefault(Saved()))
    private val running = HashMap<TrackSource, Deferred<List<Suggestion>>>()
    private var found: Found? = null

    private fun made(source: TrackSource) = if (source == TrackSource.Daily) saved.daily else saved.fresh

    /** What's already there, without waiting. */
    fun ready(source: TrackSource): List<Suggestion> {
        val model = library.model
        return made(source)?.items.orEmpty().filterNot { model.isHidden(it.track) }
    }

    /** A new Daily Mix every day and a new "New for You" every week. Both are also remade when the listener edits their taste. */
    suspend fun suggestions(source: TrackSource): List<Suggestion> {
        made(source)?.let { if (it.items.isNotEmpty() && isCurrent(source, it.at) && it.taste.sameChoices(library.taste)) return ready(source) }
        val work = running.getOrPut(source) {
            scope.async(kotlinx.coroutines.SupervisorJob()) {
                try {
                    val taste = library.taste
                    val made = Made(System.currentTimeMillis(), taste, optionally { if (source == TrackSource.Daily) daily() else fresh() })
                    saved = if (source == TrackSource.Daily) saved.copy(daily = made) else saved.copy(fresh = made)
                    runCatching { file.parentFile?.mkdirs(); file.writeText(json.encodeToString(saved)) }
                    ready(source)
                } finally { running.remove(source) }
            }
        }
        // Offline, yesterday's list is better than none.
        return try { work.await() } catch (e: IOException) { ready(source).ifEmpty { throw e } }
    }

    /** Another Daily Mix for today, with other songs than the one before. It uses what was already found, so it's quick. */
    suspend fun refreshDaily() {
        running[TrackSource.Daily]?.await()
        val model = library.model
        val old = saved.daily?.items.orEmpty().map { TasteModel.song(it.track) }.toSet()
        val salt = (1..1_000_000).random()
        val known = library.taste.balance.known
        val pool = candidates(model) + model.seeds(30).map { TasteModel.Candidate(it, 1.0, "One of your favourites") }
        var items = model.pick(30, pool, known, old, salt)
        // Too little left: some of the old songs in another order are better than a short list.
        if (items.size < 20) items = items + model.pick(30 - items.size, pool, known, items.map { TasteModel.song(it.track) }.toSet(), salt)
        if (items.isEmpty()) return
        saved = saved.copy(daily = Made(System.currentTimeMillis(), library.taste, items))
        runCatching { file.parentFile?.mkdirs(); file.writeText(json.encodeToString(saved)) }
    }

    private fun isCurrent(source: TrackSource, at: Long): Boolean {
        val made = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        val week = WeekFields.ISO
        return if (source == TrackSource.Daily) made == today
        else made.get(week.weekOfWeekBasedYear()) == today.get(week.weekOfWeekBasedYear()) && made.get(week.weekBasedYear()) == today.get(week.weekBasedYear())
    }

    private suspend fun daily(): List<Suggestion> {
        val model = library.model
        val own = model.seeds(30).map { TasteModel.Candidate(it, 1.0, "One of your favourites") }
        return model.pick(30, candidates(model) + own, library.taste.balance.known)
    }

    private suspend fun fresh(): List<Suggestion> {
        val model = library.model
        val pool = candidates(model)
        val known = (library.liked + library.history + library.playlists.flatMap { it.tracks } + ready(TrackSource.Daily).map { it.track }).map(TasteModel::song).toSet()
        return model.pick(25, pool, 3, known)
    }

    /** What plays after `track` when the queue ends: close to that song, but chosen by taste. */
    suspend fun continuation(track: Track, queue: List<Track>): List<Track> {
        val mix = try { api.mix(track.id) } catch (_: IOException) { emptyList() }
        if (track.isSpoken || track.duration >= TitleCleaner.LONG_TRACK) {
            val known = queue.map { it.id }.toSet()
            return library.visible(mix).filter { it.id !in known }
        }
        val pool = mix.map { TasteModel.Candidate(it, 3.0, "") } + ready(TrackSource.Daily).map { TasteModel.Candidate(it.track, 1.0, "") }
        return library.model.pick(15, pool, library.taste.balance.known, (queue + track).map(TasteModel::song).toSet()).map { it.track }
    }

    /** Songs from YouTube's mixes for several favourites. One that turns up in more than one is probably a good match. */
    private suspend fun candidates(model: TasteModel): List<TasteModel.Candidate> {
        val taste = library.taste
        // Both lists come from one search round.
        found?.let { if (it.at > System.currentTimeMillis() - 6 * 3_600_000 && it.taste.sameChoices(taste)) return it.pool.map { c -> TasteModel.Candidate(c.track, c.hits, c.reason) } }
        val pool = LinkedHashMap<String, TasteModel.Candidate>()
        var failure: Throwable? = null
        fun add(tracks: List<Track>, hits: Double, reason: String) = tracks.distinctBy(TasteModel::song).forEach { track ->
            pool.getOrPut(TasteModel.song(track)) { TasteModel.Candidate(track, 0.0, reason) }.hits += hits
        }
        // About a dozen requests a day in all. More makes YouTube refuse.
        val seeds = model.seeds(5).toMutableList()
        val covered = seeds.map { it.leadArtist.key() }.toSet()
        val day = today()
        fun <T> turn(items: List<T>, count: Int) = (0 until minOf(count, items.size)).map { items[((day * count + it) % items.size).toInt()] }
        // Few favourites yet: start from the artists that were picked, different ones each day.
        val picked = turn((taste.artists + model.artists.take(20).map { it.name }).distinct().filter { it.key() !in covered }, maxOf(1, 5 - seeds.size))
        val languages = taste.languages.sorted()
        val themes = turn(taste.themes.filter { it != "Podcasts" }, 2)
        val searches = themes.mapIndexed { i, theme ->
            (if (languages.isEmpty()) "" else languages[((day + i) % languages.size).toInt()] + " ") + theme + " songs" to "From your $theme theme"
        }.ifEmpty { listOf(taste.language()?.let { "$it " }.orEmpty() + "hit songs" to "Popular right now") }

        each(picked, { api.search("$it songs", YouTubeApi.Length.UNDER_4_MINUTES) }) { artist, result ->
            result.onFailure { failure = it }.onSuccess { tracks ->
                val own = tracks.filter { it.leadArtist.key() == artist.key() }
                add(own.take(12), 1.0, "Because you like $artist")
                if (seeds.size < 5) own.firstOrNull()?.let(seeds::add)
            }
        }
        each(seeds.toList(), { api.mix(it.id) }) { seed, result -> result.onFailure { failure = it }.onSuccess { add(it, 1.0, "Goes well with ${seed.name}") } }
        each(searches, { api.search(it.first, YouTubeApi.Length.FROM_4_TO_20_MINUTES) }) { search, result ->
            result.onFailure { failure = it }.onSuccess { add(it.take(20), 0.6, search.second) }
        }
        if (pool.isEmpty()) throw failure ?: IOException("Nothing found.")
        // A half-finished round isn't worth keeping.
        if (failure == null) found = Found(System.currentTimeMillis(), taste, pool.values.map { TasteModel.Candidate(it.track, it.hits, it.reason) })
        return pool.values.toList()
    }

    private suspend fun <T> each(items: List<T>, load: suspend (T) -> List<Track>, use: (T, Result<List<Track>>) -> Unit) = coroutineScope {
        val results = items.map { item -> async { try { Result.success(load(item)) } catch (e: IOException) { Result.failure(e) } } }.awaitAll()
        items.zip(results).forEach { (item, result) -> use(item, result) }
    }

    companion object {
        val moods = mapOf("Slow Morning" to "soft acoustic songs", "Fast Lane" to "high energy songs")

        /** Two favourite artists, others every day, and the language: "Anuv Jain soft acoustic songs|KK soft acoustic songs|Hindi soft acoustic songs" */
        fun mood(name: String, artists: List<String>, language: String?, on: LocalDate = LocalDate.now()): TrackSource.Search {
            // The two mixes start at different places, so they don't share their artists.
            val start = on.toEpochDay().toInt() * 2 + if (name == "Fast Lane") artists.size / 2 else 0
            val two = if (artists.size < 2) artists else (0..1).map { artists[(start + it) % artists.size] }
            return TrackSource.Search(name, (two + language.orEmpty()).joinToString("|") { "$it ${moods[name]}".trim() })
        }
    }
}
