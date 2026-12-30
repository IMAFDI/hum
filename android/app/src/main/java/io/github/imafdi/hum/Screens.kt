package io.github.imafdi.hum

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf

enum class Tab(val label: String) { HOME("Home"), EXPLORE("Explore"), LIBRARY("Library") }

sealed interface Page {
    data class Tracks(val source: TrackSource) : Page
    data object Playlists : Page
    data object FromYouTube : Page
    data object Artists : Page
    data object Taste : Page
    data object Hidden : Page
    data class Artist(val name: String) : Page
}

/** Which screen is showing. Every tab keeps its own way back. */
@Stable
class Screens {
    var tab by mutableStateOf(Tab.HOME)
    private val stacks = Tab.entries.associateWith { mutableStateListOf<Page>() }
    val stack: SnapshotStateList<Page> get() = stacks.getValue(tab)
    val page get() = stack.lastOrNull()

    var showsPlayer by mutableStateOf(false)
    var showsMove by mutableStateOf(false)
    var editing by mutableStateOf<SetupStep?>(null)
    var menu by mutableStateOf<TrackMenu?>(null)

    fun open(page: Page) { stack += page }
    fun open(source: TrackSource) = open(Page.Tracks(source))
    fun back() { stack.removeLastOrNull() }

    /** Tapping the open tab again goes back to its start. */
    fun choose(new: Tab) { if (tab == new) stack.clear() else tab = new }
}

val LocalScreens = staticCompositionLocalOf<Screens> { error("No Screens") }

enum class SetupStep { LANGUAGES, ARTISTS, THEMES }
