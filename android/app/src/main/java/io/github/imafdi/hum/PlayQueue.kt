package io.github.imafdi.hum

import java.util.concurrent.atomic.AtomicLong

enum class Repeat { OFF, ALL, ONE }

/** The songs to play, as a value: every change gives a new queue. */
data class PlayQueue(
    val entries: List<Entry> = emptyList(),
    val index: Int = 0,
    val isShuffled: Boolean = false,
    val repeat: Repeat = Repeat.OFF,
) {
    /** `id` tells two entries of the same track apart, and gives the original order. */
    data class Entry(val track: Track, val id: Long = next.getAndIncrement())

    val current get() = entries.getOrNull(index)
    val upcoming get() = entries.drop(index + 1)

    /** What plays when the current track ends. */
    val following: Entry? get() = when {
        repeat == Repeat.ONE -> current
        else -> entries.getOrNull(index + 1) ?: if (repeat == Repeat.ALL) entries.firstOrNull() else null
    }

    fun start(tracks: List<Track>, at: Int): PlayQueue {
        val new = copy(entries = tracks.map { Entry(it) }, index = at, isShuffled = false)
        return if (isShuffled) new.toggleShuffle() else new
    }

    /** Null when there is nothing left to play. Repeat One only applies when a track ends by itself. */
    fun advance(automatically: Boolean): PlayQueue? = when {
        automatically && repeat == Repeat.ONE -> if (current != null) this else null
        index + 1 < entries.size -> copy(index = index + 1)
        repeat != Repeat.OFF && entries.isNotEmpty() -> copy(index = 0)
        else -> null
    }

    fun goBack() = copy(index = maxOf(0, index - 1))
    fun jump(id: Long) = entries.indexOfFirst { it.id == id }.let { if (it < 0) this else copy(index = it) }
    fun playNext(track: Track) = insert(listOf(track), index + 1)
    fun append(tracks: List<Track>) = insert(tracks, entries.size)
    private fun insert(tracks: List<Track>, at: Int): PlayQueue {
        val place = minOf(at, entries.size)
        return copy(entries = entries.take(place) + tracks.map { Entry(it) } + entries.drop(place))
    }

    /** The video for a song that had none yet, or a better one. */
    fun replace(id: String, track: Track) = copy(entries = entries.map { if (it.track.id == id) it.copy(track = track) else it })
    fun clearUpcoming() = copy(entries = entries.take(index + 1))
    fun removeUpcoming(isUnwanted: (Entry) -> Boolean) = copy(entries = entries.take(index + 1) + upcoming.filterNot(isUnwanted))
    fun moveUpcoming(from: Int, to: Int) = copy(entries = entries.take(index + 1) + upcoming.toMutableList().apply { add(to, removeAt(from)) })

    /** On: current track first, the rest random. Off: original order, still on the current track. */
    fun toggleShuffle(): PlayQueue {
        val now = current ?: return copy(isShuffled = !isShuffled)
        if (!isShuffled) return copy(entries = listOf(now) + (entries - now).shuffled(), index = 0, isShuffled = true)
        val sorted = entries.sortedBy { it.id }
        return copy(entries = sorted, index = sorted.indexOf(now), isShuffled = false)
    }

    private companion object { val next = AtomicLong(1) }
}
