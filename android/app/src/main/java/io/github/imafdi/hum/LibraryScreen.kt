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
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun LibraryScreen(padding: PaddingValues) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val scope = rememberCoroutineScope()
    var isNaming by remember { mutableStateOf(false) }
    var isLinking by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val library = hum.library
    val recent = library.recentlyAdded.take(20)

    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(20.dp, padding.calculateTopPadding(), 20.dp, padding.calculateBottomPadding()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title("Library", Modifier.weight(1f), 32.sp)
                    IconAction(Icons.link, "Add YouTube playlist", color = Accent) { isLinking = true }
                    IconAction(Icons.plus, "New playlist", color = Accent) { isNaming = true }
                }
                Entry("Playlists", Icons.list, library.playlists.size) { screens.open(Page.Playlists) }
                Entry("Artists", Icons.person, library.artists.size) { screens.open(Page.Artists) }
                Entry("Songs", Icons.note, library.songs.size) { screens.open(TrackSource.Songs) }
                Entry("Podcasts", Icons.mic, library.podcasts.size) { screens.open(TrackSource.Podcasts) }
                Entry("Recently Played", Icons.clock, library.history.size) { screens.open(TrackSource.History) }
                Entry("From YouTube", Icons.link, library.playlists.count { it.youtubeId != null }) { screens.open(Page.FromYouTube) }
                Entry("Move from Spotify", Icons.import, null) { screens.showsMove = true }
                if (isImporting) Row(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Spinner(20.dp); Label("Adding playlist…") }
                Title("Recently added", Modifier.padding(top = 26.dp))
                if (recent.isEmpty()) Message("Nothing saved yet", "Like a song, or add a YouTube playlist with the link button above.", Icons.heart)
            }
        }
        items(recent, key = { it.id }) { item ->
            when (item) {
                is Library.Item.List -> PlaylistCard(item.playlist)
                is Library.Item.Song -> Card(item.track.name, item.track.by, { Picture(item.track, it, large = true) }, { screens.menu = TrackMenu(item.track) }) { hum.player.play(listOf(item.track), source = "Library") }
            }
        }
    }
    if (isNaming) TextDialog("New Playlist", "Name", "Create", onClose = { isNaming = false }) { library.createPlaylist(it) }
    if (isLinking) TextDialog("Add YouTube Playlist", "Playlist link", "Add", "Paste a link to a public or unlisted playlist.", onClose = { isLinking = false }) { text ->
        val id = YouTubeLink.parse(text)?.playlist
        if (id == null) { error = "That isn't a YouTube playlist link. In YouTube, open the playlist, tap Share, then Copy link."; return@TextDialog }
        isImporting = true
        scope.launch {
            try { val (name, tracks) = hum.api.playlist(id); library.importPlaylist(id, name, tracks) } catch (e: IOException) { error = e.friendly() } finally { isImporting = false }
        }
    }
    error?.let { Alert("Playlist not added", it) { error = null } }
}

@Composable
private fun Entry(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, count: Int?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).height(53.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(23.dp), Accent)
    Row(Modifier.weight(1f).fillMaxHeight().drawBehind { drawRect(Color.White.copy(alpha = 0.12f), Offset(0f, size.height - 1), size.copy(height = 1f)) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Label(title, 18.sp, modifier = Modifier.weight(1f))
        if (count != null) Label("$count", 15.sp, color = Soft)
        Icon(Icons.right, null, Modifier.size(16.dp), Color(0xFF7D7A85))
    }
}

@Composable
private fun Card(title: String, note: String, cover: @Composable (Modifier) -> Unit, onLongClick: () -> Unit, onClick: () -> Unit) =
    Column(Modifier.clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).combinedClickable(onLongClick = onLongClick, onClick = onClick)) {
        cover(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
        Label(title, 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
        Label(note, 13.sp, color = Soft, lines = 1)
    }

@Composable
private fun PlaylistCard(list: Playlist) {
    val screens = LocalScreens.current
    val library = LocalHum.current.library
    var isDeleting by remember { mutableStateOf(false) }
    Card(list.name, "Playlist, ${count(list.tracks.size, "track")}", { Picture(list.tracks.firstOrNull(), it, large = true) }, { isDeleting = true }) { screens.open(TrackSource.List(list.id)) }
    if (isDeleting) Confirm("Delete “${list.name}”?", "The songs stay on YouTube.", "Delete", { isDeleting = false }) { library.delete(list.id) }
}

@Composable
fun ListingScreen(page: Page, padding: PaddingValues) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val library = hum.library
    if (page == Page.Artists) return LazyColumn(contentPadding = padding) {
        item { BackTitle("Artists") }
        if (library.artists.isEmpty()) item { Message("No artists yet", "Artists from songs you save appear here.", Icons.person) }
        items(library.artists, key = { it.first }) { (name, tracks) ->
            Row(Modifier.fillMaxWidth().clickable { screens.open(TrackSource.Artist(name)) }.padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                ArtistPhoto(name, Modifier.size(52.dp), tracks.first())
                Column { Label(name, weight = FontWeight.SemiBold, lines = 1); Note(count(tracks.size, "song")) }
            }
        }
    }
    val lists = library.playlists.filter { page == Page.Playlists || it.youtubeId != null }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(20.dp, padding.calculateTopPadding(), 20.dp, padding.calculateBottomPadding()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { BackTitle(if (page == Page.Playlists) "Playlists" else "From YouTube", inset = false) }
        if (page == Page.Playlists) item { Card("Liked Songs", count(library.liked.size, "track"), { Cover(TrackSource.Liked, it) }, {}) { screens.open(TrackSource.Liked) } }
        items(lists, key = { it.id }) { PlaylistCard(it) }
        if (page == Page.FromYouTube && lists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Message("No YouTube playlists yet", "Go back and tap the link button to add one.", Icons.link) }
    }
}

@Composable
fun BackTitle(text: String, inset: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    val screens = LocalScreens.current
    Row(Modifier.fillMaxWidth().padding(start = if (inset) 8.dp else 0.dp, end = if (inset) 10.dp else 0.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(Icons.left, "Back") { screens.back() }
        Title(text, Modifier.weight(1f).padding(start = 2.dp), 24.sp)
        actions()
    }
}

/** Any page of tracks: a playlist, liked songs, an artist, a mix or a genre. */
@Composable
fun TracksScreen(source: TrackSource, padding: PaddingValues) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val scope = rememberCoroutineScope()
    val library = hum.library
    val playlist = (source as? TrackSource.List)?.let { library.playlist(it.id) }
    val loaded = load(source) { if (source.isSuggested) { hum.recommender.suggestions(source); emptyList() } else if (source.isRemote) hum.catalog.tracks(source) else emptyList() }
    val suggestions = if (source.isSuggested) hum.recommender.ready(source) else emptyList()
    val tracks = when { source.isSuggested -> suggestions.map { it.track }; source.isRemote -> library.visible(loaded.value.orEmpty()); else -> library.tracks(source) }
    val title = library.title(source)
    val online = (source as? TrackSource.Online)?.list
    val tint = rememberTint((source as? TrackSource.Mix)?.seed ?: online?.cover ?: tracks.firstOrNull())
    var showsOptions by remember { mutableStateOf(false) }
    var isRenaming by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var isRemixing by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tracks.firstOrNull()?.id) { hum.player.prepare(tracks.take(2)) }

    val list = rememberLazyListState()
    val order = rememberReorderableLazyListState(list) { from, to ->
        if (playlist != null) library.edit(playlist.id) { it.copy(tracks = it.tracks.toMutableList().apply { add(to.index - 1, removeAt(from.index - 1)) }) }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tint, 1f to Ground, endY = with(LocalDensity.current) { 460.dp.toPx() }))) {
        LazyColumn(state = list, contentPadding = padding) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween) {
                    IconAction(Icons.left, "Back") { screens.back() }
                    if (playlist != null) IconAction(Icons.more, "Playlist options") { showsOptions = true }
                    if (source == TrackSource.Daily && tracks.isNotEmpty()) {
                        if (isRemixing) Box(Modifier.size(44.dp), Alignment.Center) { Spinner(20.dp) }
                        else IconAction(Icons.refresh, "New Daily Mix") { isRemixing = true; scope.launch { try { hum.recommender.refreshDaily() } catch (e: IOException) { problem = e.friendly() } finally { isRemixing = false } } }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = Modifier.size(206.dp).shadow(24.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
                    if (online != null) StackedCover(online.cover, 206.dp, 22.dp)
                    else if ((source is TrackSource.Search || source is TrackSource.Top) && tracks.isNotEmpty()) Picture(tracks[0], shape, large = true) else Cover(source, shape)
                    Text2(title)
                    if (tracks.isNotEmpty()) Label(summary(tracks) + online?.by?.ifEmpty { null }?.let { ", by $it" }.orEmpty(), 14.sp, color = Color.White.copy(alpha = 0.75f))
                    val error = loaded.error ?: problem
                    if (error != null && tracks.isEmpty()) Message("Couldn't load", error, action = "Try again", onClick = loaded.retry)
                    else if (loaded.isLoading && tracks.isEmpty() || isRefreshing) Box(Modifier.padding(24.dp)) { Spinner() }
                    else if (tracks.isEmpty()) Label(if (source.isSuggested) "Nothing to suggest yet. Play or like a few songs first." else "Nothing here yet. Use ••• on any track to add it.", 15.sp, color = Soft, align = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    else Row(Modifier.widthIn(max = 460.dp).padding(top = 14.dp, bottom = if (online == null) 14.dp else 10.dp), Arrangement.spacedBy(10.dp)) {
                        PlayPill("Play", Icons.play, true) { hum.player.play(tracks, source = title) }
                        PlayPill("Shuffle", Icons.shuffle, false) {
                            if (!hum.player.queue.isShuffled) hum.player.toggleShuffle()
                            hum.player.play(tracks, tracks.indices.random(), source = title)
                        }
                    }
                    if (online != null && tracks.isNotEmpty()) {
                        val isSaved = library.isSaved(online)
                        Row(Modifier.widthIn(max = 460.dp).padding(bottom = 14.dp).fillMaxWidth().height(50.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)).clickable(!isSaved, role = Role.Button) { library.save(online, loaded.value.orEmpty()) }, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                            Icon(if (isSaved) Icons.check else Icons.plus, null, Modifier.size(19.dp), Accent); Label(if (isSaved) "In your library" else "Save to library", 17.sp, FontWeight.SemiBold, Accent)
                        }
                    }
                }
            }
            itemsIndexed(tracks, key = { _, track -> track.id }) { i, track ->
                val removal = when {
                    source == TrackSource.Liked -> Removal("Remove from Liked") { library.toggleLike(track) }
                    playlist != null -> Removal("Remove from Playlist") { library.edit(playlist.id) { it.copy(tracks = it.tracks.filter { t -> t.id != track.id }) } }
                    else -> null
                }
                val reason = suggestions.getOrNull(i)?.reason
                if (playlist == null) TrackRow(track, removal = removal, reason = reason) { hum.player.play(tracks, i, source = title) }
                else ReorderableItem(order, track.id) { TrackRow(track, Modifier.longPressDraggableHandle(), removal) { hum.player.play(tracks, i, source = title) } }
            }
        }
    }
    problem?.let { if (tracks.isNotEmpty()) Alert("Couldn't refresh", it) { problem = null } }
    if (playlist == null) return
    if (showsOptions) Sheet({ showsOptions = false }) { close ->
        playlist.youtubeId?.let { id ->
            SheetRow("Refresh from YouTube", Icons.refresh) {
                close(); isRefreshing = true
                scope.launch { try { val (name, new) = hum.api.playlist(id); library.importPlaylist(id, name, new) } catch (e: IOException) { problem = e.friendly() } finally { isRefreshing = false } }
            }
        }
        SheetRow("Rename", Icons.pencil) { close(); isRenaming = true }
        SheetRow("Delete Playlist", Icons.trash, Color(0xFFFF8A80)) { close(); isDeleting = true }
    }
    if (isRenaming) TextDialog("Rename Playlist", "Name", "Save", start = playlist.name, onClose = { isRenaming = false }) { name -> if (name.isNotBlank()) library.edit(playlist.id) { it.copy(name = name.trim()) } }
    if (isDeleting) Confirm("Delete “${playlist.name}”?", "The songs stay on YouTube.", "Delete", { isDeleting = false }) { screens.back(); library.delete(playlist.id) }
}

@Composable
private fun Text2(title: String) = androidx.compose.material3.Text(title, Modifier.padding(top = 16.dp, bottom = 3.dp).semantics { heading() }, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold,
    textAlign = TextAlign.Center, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)

@Composable
fun RowScope.PlayPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, isMain: Boolean, onClick: () -> Unit) = Row(
    Modifier.weight(1f).height(50.dp).clip(CircleShape).background(if (isMain) Color.White else Color.White.copy(alpha = 0.17f)).clickable(role = Role.Button, onClick = onClick),
    Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) { val ink = if (isMain) Color(0xFF17131C) else Color.White; Icon(icon, null, Modifier.size(18.dp), ink); Label(text, 17.sp, FontWeight.SemiBold, ink) }

private fun summary(tracks: List<Track>): String {
    if (tracks.any { it.duration == 0.0 }) return count(tracks.size, "track")
    val minutes = (tracks.sumOf { it.duration } / 60).toInt()
    return count(tracks.size, "track") + ", " + if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}
