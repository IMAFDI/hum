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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val player = hum.player
    val context = LocalContext.current
    val track = player.current ?: return
    val tint = rememberTint(track)
    var showsQueue by remember { mutableStateOf(false) }
    var showsLyrics by remember { mutableStateOf(false) }
    var showsWaiting by remember { mutableStateOf(false) }
    val lyrics by produceState<Lyrics?>(null, track.id, track.name, track.by) { value = null; value = hum.lyrics.lyrics(track) }
    // Prepared songs start at once. Don't flash the message for them.
    LaunchedEffect(player.isLoading && player.isPlaying) { showsWaiting = false; if (player.isLoading && player.isPlaying) { delay(400); showsWaiting = true } }

    var pulled by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().offset { IntOffset(0, pulled.toInt()) }.background(tint)) {
        Backdrop(track, tint)
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd = { if (pulled > 220) onClose(); pulled = 0f }, onDragCancel = { pulled = 0f }) { _, by -> pulled = (pulled + by).coerceAtLeast(0f) }
            }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    IconAction(Icons.down, "Close", background = Color.White.copy(alpha = 0.14f), onClick = onClose)
                    Label(player.source?.let { "Playing from $it" }.orEmpty(), 13.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.weight(1f), align = TextAlign.Center)
                    IconAction(Icons.more, "More options", background = Color.White.copy(alpha = 0.14f)) { screens.menu = TrackMenu(track) }
                }
                // The whole picture. YouTube's are wide, so filling a tall space would cut off the sides.
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), Alignment.Center) {
                    Picture(track, Modifier.widthIn(max = 640.dp).aspectRatio(16 / 9f).shadow(26.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp)), large = true)
                }
            }
            Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 24.dp).padding(bottom = 10.dp), Arrangement.spacedBy(14.dp)) {
                val words = lyrics
                if (showsWaiting) Banner("Getting your song ready", player.outgoing?.let { "${it.name} plays until then" } ?: "Just a few seconds") { Spinner() }
                else if (words != null) LyricBanner(words, track) { showsLyrics = true }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Title(track.name, size = 27.sp, lines = 2)
                        Byline(track, 17.sp, Color.White.copy(alpha = 0.78f))
                    }
                    val isLiked = hum.library.isLiked(track)
                    IconAction(if (isLiked) Icons.heartFilled else Icons.heart, if (isLiked) "Unlike" else "Like", iconSize = 24.dp, color = if (isLiked) Accent else Color.White, background = Color.White.copy(alpha = 0.14f)) { hum.library.toggleLike(track) }
                }
                player.errorMessage?.let { Label(it, 13.sp, color = Color(0xFFFFB4A2)) }
                Scrubber()
                Row(Modifier.fillMaxWidth().height(84.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.13f)).border(1.dp, Color.White.copy(alpha = 0.13f), CircleShape).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    IconAction(Icons.shuffle, if (player.queue.isShuffled) "Shuffle, on" else "Shuffle, off", color = if (player.queue.isShuffled) Accent else Color.White) { player.toggleShuffle() }
                    IconAction(Icons.previous, "Previous", size = 54.dp, iconSize = 30.dp) { player.previous() }
                    PlayButton(66.dp)
                    IconAction(Icons.next, "Next", size = 54.dp, iconSize = 30.dp) { player.next() }
                    val repeat = player.queue.repeat
                    IconAction(if (repeat == Repeat.ONE) Icons.repeatOne else Icons.repeat, "Repeat, ${repeat.name.lowercase()}", color = if (repeat == Repeat.OFF) Color.White else Accent) { player.cycleRepeat() }
                }
                Row {
                    Tool("Speed", { Label(speedName(player.speed), 16.sp, FontWeight.Bold) }) { showsQueue = true }
                    Tool(sleepName(player), { Icon(if (player.sleep == Sleep.Off) Icons.moon else Icons.moonFilled, null, Modifier.size(22.dp)) }) { showsQueue = true }
                    Tool("Speaker", { Icon(Icons.speaker, null, Modifier.size(22.dp)) }) { chooseSpeaker(context) }
                    Tool("Up next", { Icon(Icons.list, null, Modifier.size(22.dp)) }) { showsQueue = true }
                }
            }
        }
    }
    if (showsQueue) QueueSheet { showsQueue = false }
    BackHandler(onBack = onClose)
    AnimatedVisibility(showsLyrics && lyrics != null, enter = fadeIn() + slideInVertically { it / 6 }, exit = fadeOut() + slideOutVertically { it / 6 }) {
        lyrics?.let { LyricsScreen(it, track, tint) { showsLyrics = false } }
    }
}

@Composable
private fun Backdrop(track: Track, tint: Color) = Box(Modifier.fillMaxSize()) {
    // Before Android 12 there's no blur. The small picture, stretched, is soft enough.
    if (!track.needsMatch) coil3.compose.AsyncImage(
        coil3.request.ImageRequest.Builder(LocalContext.current).data(track.thumbnail).size(24, 14).build(), null,
        Modifier.fillMaxWidth().fillMaxHeight(0.62f).blur(60.dp, BlurredEdgeTreatment.Unbounded).alpha(0.75f), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(fade(0f to Color.Black.copy(alpha = 0.45f), 0.2f to Color.Transparent, 0.32f to Color.Transparent, 0.62f to tint, 1f to tint)))
}

@Composable
private fun RowScope.Tool(label: String, icon: @Composable () -> Unit, onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) { Box(Modifier.height(24.dp), Alignment.Center) { icon() }; Label(label, 12.sp, FontWeight.SemiBold, lines = 1) }

private fun speedName(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "x"

private fun sleepName(player: Player) = when (player.sleep) {
    Sleep.Off -> "Sleep"
    Sleep.EndOfTrack -> "End of track"
    is Sleep.Minutes -> "${maxOf(1L, (player.sleepsAt - System.currentTimeMillis() + 59_999) / 60_000)} min left".also { player.position } // counts down with the song
}

/** The system's own list of speakers and headphones. */
private fun chooseSpeaker(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(context).showSystemOutputSwitcher()) return
    val panels = listOf("com.android.settings.panel.action.MEDIA_OUTPUT", Settings.ACTION_BLUETOOTH_SETTINGS)
    for (action in panels) try { return context.startActivity(Intent(action)) } catch (_: android.content.ActivityNotFoundException) {}
}

@Composable
fun PlayButton(size: Dp, ink: Color = Color(0xFF17131C), background: Color = Color.White) {
    val player = LocalHum.current.player
    if (player.isLoading && player.isPlaying) Box(Modifier.size(size).clip(CircleShape).background(background).clickable(onClickLabel = "Pause") { player.pause() }, Alignment.Center) { Spinner(size * 0.42f, ink) }
    else IconAction(if (player.isPlaying) Icons.pause else Icons.play, if (player.isPlaying) "Pause" else "Play", size = size, iconSize = size * 0.46f, color = ink, background = background) { player.toggle() }
}

/** How far the song is. Tap or drag to move in it. */
@Composable
fun Scrubber() {
    val player = LocalHum.current.player
    var dragged by remember { mutableStateOf<Double?>(null) }
    val length by rememberUpdatedState(player.duration.coerceAtLeast(1.0))
    val now = (dragged ?: player.position).coerceIn(0.0, length)
    Column {
        Canvas(Modifier.fillMaxWidth().height(36.dp).pointerInput(Unit) {
            awaitEachGesture {
                fun place(x: Float) = (x / size.width).coerceIn(0f, 1f) * length
                val down = awaitFirstDown()
                dragged = place(down.position.x)
                val finished = drag(down.id) { dragged = place(it.position.x); it.consume() }
                if (finished) dragged?.let(player::seek)
                dragged = null
            }
        }.semantics {
            contentDescription = "Position"
            stateDescription = now.clock()
            progressBarRangeInfo = ProgressBarRangeInfo(now.toFloat(), 0f..length.toFloat())
            setProgress { player.seek(it.toDouble()); true }
        }) {
            val at = (now / length).toFloat() * size.width
            val thick = 6.dp.toPx()
            fun bar(width: Float, color: Color) = drawRoundRect(color, Offset(0f, (size.height - thick) / 2), androidx.compose.ui.geometry.Size(width, thick), androidx.compose.ui.geometry.CornerRadius(thick))
            bar(size.width, Color.White.copy(alpha = 0.24f))
            bar(at, Color.White)
            drawCircle(Color.White, (if (dragged == null) 8 else 11).dp.toPx(), Offset(at.coerceIn(8.dp.toPx(), size.width - 8.dp.toPx()), size.height / 2))
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Label(now.clock(), 13.sp, color = Color.White.copy(alpha = 0.75f))
            Label("-" + (player.duration - now).clock(), 13.sp, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

@Composable
fun Banner(title: String, note: String, onClick: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.38f)).then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "Open lyrics", onClick = onClick)).padding(horizontal = 16.dp, vertical = 11.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Label(title, 17.sp, FontWeight.Bold, lines = 1); Label(note, 15.sp, color = Color.White.copy(alpha = 0.75f), lines = 1) }
    trailing()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(onClose: () -> Unit) {
    val player = LocalHum.current.player
    val list = rememberLazyListState()
    // Rows before the songs: the current one, the settings and the heading.
    val order = rememberReorderableLazyListState(list) { from, to -> if (to.index >= 3) player.moveUpcoming(from.index - 3, to.index - 3) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF211A27)) {
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item { player.current?.let { TrackRow(it) { player.toggle() } } }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Label("Speed", 14.sp, FontWeight.SemiBold, Soft)
                    Segments(listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { it to speedName(it) }, player.speed) { player.speed = it }
                    Label("Sleep timer", 14.sp, FontWeight.SemiBold, Soft, modifier = Modifier.padding(top = 8.dp))
                    Segments(listOf(Sleep.Off to "Off", Sleep.Minutes(15) to "15 min", Sleep.Minutes(30) to "30 min", Sleep.EndOfTrack to "End"), player.sleep) { player.sleep = it }
                }
            }
            item {
                Row(Modifier.padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Title("Up next", Modifier.weight(1f))
                    if (player.queue.upcoming.isNotEmpty()) TextAction("Clear") { player.clearUpcoming() }
                }
            }
            items(player.queue.upcoming, key = { it.id }) { entry ->
                ReorderableItem(order, entry.id) {
                    val swipe = rememberSwipeToDismissBoxState()
                    LaunchedEffect(swipe.currentValue) { if (swipe.currentValue != SwipeToDismissBoxValue.Settled) player.removeUpcoming(entry) }
                    SwipeToDismissBox(swipe, { Box(Modifier.fillMaxSize().background(Color(0xFF8C2F2F)).padding(horizontal = 24.dp), Alignment.CenterEnd) { Icon(Icons.trash, null) } }, enableDismissFromStartToEnd = false) {
                        TrackRow(entry.track, Modifier.background(Color(0xFF211A27)), trailing = {
                            Icon(Icons.grip, "Drag to move ${entry.track.name}", Modifier.size(48.dp).draggableHandle().padding(13.dp), Soft)
                        }) { player.jump(entry) }
                    }
                }
            }
            item { Note(if (player.queue.upcoming.isEmpty()) "Similar songs play when this one ends." else "Drag the handle to reorder. Swipe left to remove.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
        }
    }
}

/** Lets the listener choose another video for a song that came from Spotify. */
@Composable
fun WrongSongSheet(track: Track, onClose: () -> Unit) {
    val hum = LocalHum.current
    val wanted = hum.library.wanted(track) ?: track
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf<String?>(null) }
    val found = load(submitted) { hum.matcher.candidates(wanted, submitted) }
    val songs = found.value.orEmpty().take(5)
    var picked by remember(submitted) { mutableStateOf<String?>(null) }
    val choice = picked ?: songs.firstOrNull { it.id == track.id }?.id ?: songs.firstOrNull()?.id
    Sheet(onClose) { close ->
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(9.dp)) {
            Title("Wrong song?", size = 27.sp)
            Label("On Spotify it was ${wanted.name} by ${wanted.by}${if (wanted.duration > 0) ", " + wanted.duration.clock() else ""}. Pick the right one and Hum remembers it.", 15.sp, color = Soft, modifier = Modifier.padding(bottom = 6.dp))
            songs.forEach { song ->
                val isOn = song.id == choice
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (isOn) Accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f)).clickable { picked = song.id }.semantics { selected = isOn }.padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Picture(song, Modifier.size(92.dp, 52.dp).clip(RoundedCornerShape(11.dp)))
                    Column(Modifier.weight(1f)) {
                        Label(song.name, weight = FontWeight.SemiBold, lines = 1)
                        Label("${song.by}, ${song.duration.clock()}", 13.sp, color = Soft, lines = 1)
                        val isSame = wanted.duration > 0 && kotlin.math.abs(song.duration - wanted.duration) <= 3
                        val note = song.tag?.let { "$it version" } ?: if (isSame) "Same length" else if (wanted.leadArtist.key() in (song.by + song.title).key()) null else "Different artist"
                        if (note != null) Label(note, 13.sp, FontWeight.SemiBold, if (note == "Same length") Accent else Soft, 1)
                    }
                    CheckMark(isOn)
                }
            }
            if (found.isLoading) Box(Modifier.fillMaxWidth().padding(28.dp), Alignment.Center) { Spinner() }
            if (found.error != null) Message("Couldn't load", found.error, action = "Try again", onClick = found.retry) else if (!found.isLoading && songs.isEmpty()) Label("Nothing found. Try other words.", color = Soft)
            Field(query, "Search for another", onDone = { submitted = query.ifBlank { null } }) { query = it }
            BigButton("Use this one", Modifier.padding(top = 8.dp), enabled = choice != null) { songs.firstOrNull { it.id == choice }?.let { hum.player.correct(track, it) }; close() }
        }
    }
}
