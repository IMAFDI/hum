package io.github.imafdi.hum

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

import java.time.Year

@Composable
fun ExploreScreen(padding: PaddingValues) {
    val hum = LocalHum.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var importStatus by remember(query) { mutableStateOf<String?>(null) }
    var recents by remember { mutableStateOf(hum.store.getString("recentSearches")?.lines().orEmpty().filter { it.isNotEmpty() }) }
    val link = YouTubeLink.parse(query)

    val screens = LocalScreens.current
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    var open by remember { mutableStateOf(emptySet<String>()) }
    // The video of a pasted link.
    val pasted = load(submitted) { listOfNotNull(YouTubeLink.parse(submitted)?.video?.let { hum.api.video(it) }).also { hum.player.prepare(it) } }
    fun find() {
        filter = SearchFilter.ALL; open = emptySet()
        recents = (listOf(submitted) + recents.filter { it != submitted }).take(10)
        hum.store.putString("recentSearches", recents.joinToString("\n"))
        hum.search.start(submitted) { hum.player.prepare(it) }
    }
    LaunchedEffect(submitted) { if (submitted.isNotEmpty() && YouTubeLink.parse(submitted) == null && (submitted != hum.search.term || hum.search.error != null)) find() }
    LaunchedEffect(query) {
        if (link != null) submitted = query
        if (query.isEmpty() || query == submitted || link != null) return@LaunchedEffect
        delay(250)
        try { suggestions = hum.api.suggestions(query) } catch (_: IOException) {}
    }
    val search = { text: String -> query = text; submitted = text }
    BackHandler(query.isNotEmpty()) { query = "" }

    LazyColumn(contentPadding = padding) {
        item {
            PageTitle("Explore")
            Field(query, "Search, or paste a YouTube link", Modifier.padding(horizontal = 20.dp), onDone = { submitted = query }) { query = it }
            Spacer(Modifier.height(16.dp))
        }
        if (query.isEmpty()) {
            item { MoodMap() }
            item { Genres() }
            if (recents.isNotEmpty()) item { Title("Recent searches", Modifier.padding(start = 20.dp, top = 26.dp, bottom = 4.dp)) }
            items(recents.take(6)) { SearchLine(it, Icons.clock) { search(it) } }
            return@LazyColumn
        }
        link?.playlist?.let { id ->
            item {
                TextAction(importStatus ?: "Add this playlist to your library", Modifier.padding(horizontal = 16.dp), icon = Icons.plus) {
                    importStatus = "Adding playlist…"
                    scope.launch {
                        importStatus = try {
                            val (name, tracks) = hum.api.playlist(id)
                            hum.library.importPlaylist(id, name, tracks)
                            "Added “$name” with ${count(tracks.size, "track")}"
                        } catch (e: IOException) { e.friendly() }
                    }
                }
            }
        }
        if (query != submitted) return@LazyColumn items(suggestions) { SearchLine(it, Icons.search) { search(it) } }
        if (link != null) {
            items(pasted.value.orEmpty(), key = { it.id }) { TrackRow(it) { hum.player.play(listOf(it), source = "Search") } }
            item {
                if (pasted.isLoading) Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner() }
                else if (pasted.error != null) Message("Search failed", pasted.error, action = "Try again", onClick = pasted.retry)
                else if (pasted.value.isNullOrEmpty() && link.playlist == null) Message("No results for “$query”", "Check the spelling or try other words.", Icons.search)
            }
            return@LazyColumn
        }
        val session = hum.search
        when {
            session.isLoading || session.term != submitted -> item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner() } }
            session.error != null -> item { Message("Search failed", session.error.orEmpty(), action = "Try again", onClick = ::find) }
            session.groups.isEmpty() -> item { Message("No results for “$query”", "Check the spelling or try other words.", Icons.search) }
            else -> searchResults(hum, screens, filter, { filter = it }, open, { open = it })
        }
    }
}

@Composable
private fun SearchLine(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) { Icon(icon, null, Modifier.size(20.dp), Soft); Label(text, lines = 1) }

@Composable
private fun Genres() {
    val screens = LocalScreens.current
    val genres = listOf(
        TrackSource.Search("Bollywood", "bollywood hit songs") to 0xFFB5305C, TrackSource.Search("Lofi", "lofi songs", false) to 0xFF2C5AA8,
        TrackSource.Search("Podcasts", "podcast full episode", false) to 0xFFA85A10, TrackSource.Search("Indie", "indian indie songs") to 0xFF1B7A64,
        TrackSource.Search("Punjabi", "punjabi hit songs") to 0xFF7A3FA0, TrackSource.Search("Workout", "workout songs") to 0xFFB23A26)
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
        Title("Browse", Modifier.padding(top = 26.dp))
        genres.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (source, color) ->
                    Box(Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(18.dp)).background(Color(color)).clickable { screens.open(source) }.padding(13.dp), Alignment.BottomStart) { Label(source.name, 17.sp, FontWeight.Bold) }
                }
            }
        }
    }
}

private class Mood(val name: String, val note: String, val words: String)
private val moods = listOf(
    Mood("Drift off", "Familiar and calm", "calm sleep"), Mood("Slow down", "Calm, a little new", "slow soothing"), Mood("Quiet finds", "Calm and new", "new soft indie"),
    Mood("Easy company", "Familiar and steady", "chill"), Mood("In the middle", "A bit of everything", "feel good"), Mood("Fresh air", "New and steady", "new indie pop"),
    Mood("Sing along", "Familiar and loud", "party"), Mood("Pick me up", "Lively, a little new", "upbeat dance"), Mood("Loud and new", "New and loud", "new high energy"))

/** Tap a spot: up is calm, down is energy, left is familiar, right is new. */
@Composable
private fun MoodMap() {
    val hum = LocalHum.current
    val library = hum.library
    var spot by remember { mutableIntStateOf(hum.store.getString("mood")?.toIntOrNull() ?: 4) }
    var minutes by rememberSaveable { mutableStateOf<Int?>(null) }
    val mood = moods[spot]
    // The left column leans on who you already listen to.
    val artist = if (spot % 3 == 0) library.history.firstOrNull { !it.isSpoken && it.duration < TitleCleaner.LONG_TRACK }?.by else null
    val source = TrackSource.Search(mood.name, listOfNotNull(artist ?: library.taste.language(), mood.words, "songs", if (spot % 3 == 2) Year.now().toString() else null).joinToString(" "))
    val found = load(source) { hum.catalog.tracks(source).also { hum.player.prepare(library.visible(it).take(1)) } }
    val tracks = found.value?.let(library::visible).orEmpty()
    fun play(i: Int) {
        if (tracks.isEmpty()) return
        hum.player.play(tracks, i, source = mood.name)
        hum.player.sleep = minutes?.let(Sleep::Minutes) ?: Sleep.Off
    }

    Column {
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(256.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF3A2852)).drawBehind {
            fun glow(color: Long, x: Float, y: Float) = drawRect(Brush.radialGradient(listOf(Color(color), Color(color).copy(alpha = 0f)), Offset(x * size.width, y * size.height), size.width * 0.72f))
            glow(0xFF27539C, 0f, 0f); glow(0xFF14806F, 1f, 0f); glow(0xFFFF7A45, 0f, 1f); glow(0xFFF23D7C, 1f, 1f)
        }) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 24.dp)) {
                val cell = DpSize(maxWidth / 3, maxHeight / 3)
                moods.forEachIndexed { i, item ->
                    Box(Modifier.offset(cell.width * (i % 3), cell.height * (i / 3)).size(cell).clip(RoundedCornerShape(20.dp)).clickable { spot = i; hum.store.putString("mood", "$i") }
                        .semantics { contentDescription = "${item.name}. ${item.note}"; selected = i == spot }, Alignment.Center) { Box(Modifier.size(6.dp).background(Color.White.copy(alpha = 0.5f), CircleShape)) }
                }
                val x by animateDpAsState(cell.width * (spot % 3 + 0.5f) - 34.dp, spring(0.7f, 300f), label = "x")
                val y by animateDpAsState(cell.height * (spot / 3 + 0.5f) - 34.dp, spring(0.7f, 300f), label = "y")
                Box(Modifier.offset(x, y).size(68.dp).background(Color.White.copy(alpha = 0.22f), CircleShape).padding(12.dp).background(Color.White, CircleShape))
            }
            @Composable fun edge(text: String, at: Alignment, turn: Float = 0f) = Box(Modifier.align(at).padding(8.dp).then(if (turn == 0f) Modifier else Modifier.width(18.dp)), Alignment.Center) {
                Label(text, 13.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.wrapContentWidth(unbounded = true).rotate(turn).clearAndSetSemantics {})
            }
            edge("Calm", Alignment.TopCenter); edge("Energy", Alignment.BottomCenter); edge("Familiar", Alignment.CenterStart, -90f); edge("New", Alignment.CenterEnd, 90f)
        }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Title(mood.name, size = 23.sp); Label(mood.note, 14.sp, color = Soft) }
            IconAction(Icons.play, "Play ${mood.name}", size = 50.dp, color = Color.Black, background = Accent) { play(0) }
        }
        Column(Modifier.heightIn(min = 128.dp), Arrangement.Center) {
            if (found.error != null) TextAction("Couldn't load. Try again", Modifier.align(Alignment.CenterHorizontally), icon = Icons.refresh, onClick = found.retry)
            else if (tracks.isEmpty()) Box(Modifier.fillMaxWidth(), Alignment.Center) { Spinner() }
            tracks.take(2).forEachIndexed { i, track -> TrackRow(track) { play(i) } }
        }
        Title("How long have you got?", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(5, 30, 60, null)) { Chip(when (it) { null -> "All night"; 60 -> "1 hour"; else -> "$it min" }, minutes == it) { minutes = it } }
        }
        minutes?.let { Note("Press play above. Music stops by itself after ${if (it == 60) "1 hour" else "$it minutes"}.", Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) }
    }
}
