package io.github.imafdi.hum

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable

/**
 * Names that don't come from a video's own title: typed by the listener, or worked out by comparing a playlist's titles.
 * `Track.name` asks here first, so a new name shows everywhere at once.
 */
object Names {
    @Serializable data class Name(val name: String, val artist: String)

    var byHand by mutableStateOf<Map<String, Name>>(emptyMap())
    var fromLists by mutableStateOf<Map<String, Name>>(emptyMap())

    operator fun get(id: String) = byHand[id] ?: fromLists[id]

    /** What comparing these lists changes about their names. */
    fun compare(lists: List<List<Track>>): Map<String, Name> = buildMap {
        for (list in lists) {
            val tracks = list.filterNot { it.needsMatch }
            tracks.zip(TitleCleaner.clean(tracks)).forEach { (track, compared) ->
                if (compared != TitleCleaner.clean(track.title, track.artist, track.duration)) put(track.id, Name(compared.name, compared.artist))
            }
        }
    }
}
