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

import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage

enum class SearchFilter(val label: String) { ALL("All"), SONGS("Songs"), ARTISTS("Artists"), PLAYLISTS("Playlists") }

/** The results below the search field. */
fun LazyListScope.searchResults(hum: Hum, screens: Screens, filter: SearchFilter, onFilter: (SearchFilter) -> Unit, open: Set<String>, onOpen: (Set<String>) -> Unit) {
    val session = hum.search
    val model = hum.library.model
    val groups = session.groups.filterNot { model.isHidden(it.main) }
    item("filters") {
        LazyRow(Modifier.padding(bottom = 8.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(SearchFilter.entries) { Chip(it.label, it == filter) { onFilter(it) } } }
    }
    fun heading(text: String, more: SearchFilter? = null) = item("title $text") {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Title(text, Modifier.weight(1f))
            if (more != null) TextAction("See all") { onFilter(more) }
        }
    }
    fun songs(list: List<SongGroup>) = list.forEach { group ->
        item(group.main.id) { TrackRow(group.main) { hum.player.play(listOf(group.main), source = "Search") } }
        if (group.others.isEmpty()) return@forEach
        val isOpen = group.main.id in open
        item("versions ${group.main.id}") {
            Row(Modifier.padding(start = 80.dp).clickable { onOpen(if (isOpen) open - group.main.id else open + group.main.id) }.heightIn(min = 36.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                Label(if (isOpen) "Hide versions" else if (group.others.size == 1) "1 other version" else "${group.others.size} other versions", 13.sp, FontWeight.SemiBold, Accent)
                Icon(Icons.down, null, Modifier.size(14.dp).rotate(if (isOpen) 180f else 0f), Accent)
            }
        }
        if (isOpen) items(group.others, key = { it.id }) { track ->
            Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { screens.menu = TrackMenu(track) }, onClickLabel = "Play") { hum.player.play(listOf(track), source = "Search") }.heightIn(min = 46.dp).padding(start = 84.dp, end = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Byline(track, 15.sp) }
                Label(track.duration.clock(), 13.sp, color = Soft)
                Icon(Icons.play, null, Modifier.size(14.dp), Soft)
            }
        }
    }
    /** Coming into view, it loads the next page. */
    fun ending() {
        if (session.hasMore) item("more") {
            LaunchedEffect(session.pages) { session.more() }
            Row(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Spinner(20.dp); Label("Loading more songs", 14.sp, color = Soft) }
        }
    }
    when (filter) {
        SearchFilter.ALL -> {
            session.artist?.let { item("artist") { ArtistCard(it) } }
            if (groups.isNotEmpty()) heading("Songs", SearchFilter.SONGS)
            songs(groups.take(4))
            if (session.playlists.isNotEmpty()) {
                heading("Playlists", SearchFilter.PLAYLISTS)
                item("playlists") { PlaylistShelf(session.playlists.take(8)) }
                if (groups.size > 4) heading("More songs")
            }
            songs(groups.drop(4))
            ending()
        }
        SearchFilter.SONGS -> { songs(groups); ending() }
        SearchFilter.ARTISTS -> {
            items(session.artists, key = { it }) { name -> ResultRow({ screens.open(Page.Artist(name)) }, { ArtistPhoto(name, Modifier.size(64.dp)) }) { Label(name, 17.sp, FontWeight.SemiBold, lines = 1) } }
            if (session.artists.isEmpty()) item { Message("No artists found", "Try other words.", Icons.person) }
        }
        SearchFilter.PLAYLISTS -> {
            items(session.playlists, key = { it.id }) { list -> ResultRow({ screens.open(TrackSource.Online(list)) }, { StackedCover(list.cover, 72.dp, 12.dp) }) { Label(list.name, 16.sp, FontWeight.SemiBold, lines = 1); Label(list.note, 14.sp, color = Soft, lines = 1) } }
            if (session.playlists.isEmpty()) item { Message("No playlists found", "Try other words.", Icons.list) }
        }
    }
}

@Composable
private fun ResultRow(onClick: () -> Unit, picture: @Composable () -> Unit, text: @Composable ColumnScope.() -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    picture(); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp), content = text); Icon(Icons.right, null, Modifier.size(18.dp), Soft)
}

/** The artist a search is about. Opens their page. */
@Composable
private fun ArtistCard(name: String) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val scope = rememberCoroutineScope()
    var isStarting by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.horizontalGradient(listOf(Accent.copy(alpha = 0.32f), Accent.copy(alpha = 0.1f)))).clickable { screens.open(Page.Artist(name)) }.padding(13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        ArtistPhoto(name, Modifier.size(76.dp))
        Column(Modifier.weight(1f)) { Title(name, size = 22.sp, lines = 2); Label("Artist", 14.sp, color = Color.White.copy(alpha = 0.75f)) }
        if (isStarting) Box(Modifier.size(48.dp).background(Color.White, CircleShape), Alignment.Center) { Spinner(22.dp, Color.Black) }
        else IconAction(Icons.play, "Play $name", size = 48.dp, color = Color.Black, background = Color.White) {
            isStarting = true
            scope.launch { try { hum.player.play(hum.library.visible(hum.catalog.artist(name).top), source = name) } catch (_: IOException) {} finally { isStarting = false } }
        }
    }
}

/** A playlist's picture, with the edges of more pictures behind it. */
@Composable
fun StackedCover(track: Track?, size: Dp, radius: Dp = 16.dp, modifier: Modifier = Modifier) = Box(modifier.size(size), Alignment.TopCenter) {
    val step = maxOf(3.dp, size / 28)
    Box(Modifier.padding(horizontal = step * 4).fillMaxWidth().height(40.dp).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(radius)))
    Box(Modifier.padding(top = step).padding(horizontal = step * 2).fillMaxWidth().height(40.dp).background(Color(0xFF5A5760), RoundedCornerShape(radius)))
    Picture(track, Modifier.padding(top = step * 2).fillMaxSize().clip(RoundedCornerShape(radius)), large = size > 100.dp)
}

@Composable
fun PlaylistShelf(playlists: List<OnlinePlaylist>) {
    val screens = LocalScreens.current
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(playlists, key = { it.id }) { list ->
            Column(Modifier.width(145.dp).clickable { screens.open(TrackSource.Online(list)) }) {
                StackedCover(list.cover, 145.dp)
                Label(list.name, 14.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
                Label(list.note, 13.sp, color = Soft, lines = 1)
            }
        }
    }
}

@Composable
fun ArtistScreen(name: String, padding: PaddingValues) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val library = hum.library
    val model = library.model
    val info = load(name) { hum.catalog.artist(name) }
    val top = library.visible(info.value?.top.orEmpty())
    val isMine = library.taste.artists.any { it.key() == name.key() }
    val photo by produceState<String?>(null, name) { value = hum.catalog.photo(name) }
    fun play(at: Int = 0) = hum.player.play(top, at, source = name)
    LazyColumn(contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(410.dp).background(Color(0xFF212121))) {
                AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(fade(0f to Ground.copy(alpha = 0.35f), 0.3f to Color.Transparent, 1f to Ground)))
                Box(Modifier.padding(top = padding.calculateTopPadding(), start = 12.dp)) { IconAction(Icons.left, "Back", background = Ground.copy(alpha = 0.5f)) { screens.back() } }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) {
                    androidx.compose.material3.Text(name, Modifier.semantics { heading() }, Color.White, fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.alpha(if (top.isEmpty()) 0.4f else 1f), Arrangement.spacedBy(10.dp)) {
                        PlayPill("Play", Icons.play, true) { if (top.isNotEmpty()) play() }
                        PlayPill("Shuffle", Icons.shuffle, false) { if (top.isNotEmpty()) { if (!hum.player.queue.isShuffled) hum.player.toggleShuffle(); play(top.indices.random()) } }
                        IconAction(if (isMine) Icons.heartFilled else Icons.heart, if (isMine) "Remove from your artists" else "Add to your artists", size = 50.dp, color = if (isMine) Accent else Color.White, background = Color.White.copy(alpha = 0.17f)) {
                            library.taste = library.taste.run { copy(artists = if (isMine) artists.filter { it.key() != name.key() } else artists + name) }
                        }
                    }
                }
            }
        }
        if (info.isLoading) item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner() } }
        info.error?.let { item { Message("Couldn't load", it, action = "Try again", onClick = info.retry) } }
        if (info.value != null && top.isEmpty()) item { Message("No songs found", "Try the search for $name.", Icons.search) }
        if (top.isNotEmpty()) item {
            Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Title("Popular", Modifier.weight(1f)); if (top.size > 5) TextAction("See all") { screens.open(TrackSource.Top(name)) } }
            top.take(5).forEachIndexed { i, track ->
                Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) { Label("${i + 1}", 15.sp, FontWeight.SemiBold, Soft, align = TextAlign.Center, modifier = Modifier.width(20.dp)); Box(Modifier.offset(x = (-8).dp)) { TrackRow(track) { play(i) } } }
            }
        }
        val newest = info.value?.newest.orEmpty().filterNot { model.isHidden(it.first) }.take(10)
        if (newest.isNotEmpty()) item {
            Title("Newest", Modifier.padding(start = 20.dp, bottom = 12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(newest, key = { it.first.id }) { (track, age) ->
                    Column(Modifier.width(145.dp).combinedClickable(onLongClick = { screens.menu = TrackMenu(track) }, onClickLabel = "Play") { hum.player.play(listOf(track), source = name) }) {
                        Artwork(track, 145.dp, 14.dp)
                        Label(track.name, 14.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
                        Label(age, 13.sp, color = Soft, lines = 1)
                    }
                }
            }
        }
        val playlists = info.value?.playlists.orEmpty()
        if (playlists.isNotEmpty()) item { Title("Playlists", Modifier.padding(start = 20.dp, bottom = 12.dp)); PlaylistShelf(playlists.take(8)) }
        val similar = ArtistGuide.similar(name, emptyList(), 8)
        if (similar.isNotEmpty()) item {
            Title("Similar artists", Modifier.padding(start = 20.dp, bottom = 12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(similar) { other -> Column(Modifier.width(92.dp).clickable { screens.open(Page.Artist(other)) }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { ArtistPhoto(other, Modifier.size(92.dp)); Label(other, 13.sp, FontWeight.SemiBold, lines = 1) } }
            }
        }
    }
}
