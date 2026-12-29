package io.github.imafdi.hum

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView

/** The line being sung, above the title in the player. */
@Composable
fun LyricBanner(lyrics: Lyrics, track: Track, onClick: () -> Unit) {
    val hum = LocalHum.current
    val follows = lyrics.hasTimes
    val index = if (follows) lyrics.index(hum.player.position + 0.2 - (hum.library.lyricOffset(track) ?: 0.0)) else -1
    val next = lyrics.lines.drop(index + 1).firstOrNull { it.text.isNotEmpty() }
    Banner(lyrics.lines.getOrNull(index)?.text ?: if (follows) "♪" else "Read along", next?.text ?: " ", onClick) {
        Label("Lyrics", 13.sp, FontWeight.SemiBold)
        Icon(Icons.right, null, Modifier.size(16.dp))
    }
}

@Composable
fun LyricsScreen(lyrics: Lyrics, track: Track, tint: Color, onClose: () -> Unit) {
    val hum = LocalHum.current
    val player = hum.player
    val library = hum.library
    val offset = library.lyricOffset(track)
    val index = if (lyrics.hasTimes) lyrics.index(player.position + 0.2 - (offset ?: 0.0)) else -1
    /** The listener said the lyrics are off, so the tools to line them up are shown. */
    var isAdjusting by remember(track.id) { mutableStateOf(false) }
    /** Waiting for a tap on the line being sung. */
    var isSyncing by remember(track.id) { mutableStateOf(false) }
    var follows by remember { mutableStateOf(true) }
    val list = rememberLazyListState()
    val isTouched by list.interactionSource.collectIsDraggedAsState()
    val above = with(LocalDensity.current) { 120.dp.roundToPx() }

    // Reading ahead stops the following. It starts again a few seconds after the last touch.
    LaunchedEffect(isTouched) { if (isTouched) follows = false else if (!follows) { delay(3000); follows = true } }
    LaunchedEffect(index, follows, isSyncing) { if (index >= 0 && follows && !isSyncing) list.animateScrollToItem(index, -above) }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().background(tint).background(Color.Black.copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures {} }.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Artwork(track, 50.dp)
            Column(Modifier.weight(1f)) { Title(track.name, size = 17.sp); Label(track.by, 14.sp, color = Color.White.copy(alpha = 0.78f), lines = 1) }
            IconAction(Icons.down, "Close lyrics", background = Color.White.copy(alpha = 0.14f), onClick = onClose)
        }
        LazyColumn(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(fade(0f to Color.Transparent, 0.09f to Color.Black, 0.84f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }, list, PaddingValues(top = 60.dp, bottom = if (lyrics.hasTimes) 300.dp else 60.dp)) {
            itemsIndexed(lyrics.lines) { i, line ->
                if (!lyrics.hasTimes) return@itemsIndexed Label(line.text, 20.sp, FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                val isLit = isSyncing || i == index
                val ink by animateFloatAsState(if (isLit) 1f else 0.55f, label = "line")
                Label(line.text, 28.sp, FontWeight.Bold, Color.White.copy(alpha = ink), modifier = Modifier.fillMaxWidth().clickable(onClickLabel = if (isSyncing) "Mark this line as being sung now" else "Play from here") {
                    // People tap a moment after they hear it.
                    if (isSyncing) { library.setLyricOffset(player.position - 0.3 - line.time, track); isSyncing = false } else player.seek(line.time + (offset ?: 0.0))
                    follows = true
                }.padding(horizontal = 24.dp, vertical = 10.dp))
            }
            item { Label(if (lyrics.hasTimes) "Lyrics from LRCLIB" else "These lyrics don't follow the song. From LRCLIB", 13.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(24.dp)) }
        }
        Column(Modifier.widthIn(max = 640.dp).padding(horizontal = 24.dp).padding(bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
            /** Lines up lyrics that were timed for another recording of the song. */
            if (lyrics.hasTimes) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                @Composable fun pill(text: String, onClick: () -> Unit) = Chip(text, false, off = Color.White.copy(alpha = 0.14f), height = 40.dp, size = 13.sp, onClick = onClick)
                when {
                    isSyncing -> {
                        Icon(Icons.hand, null, Modifier.size(20.dp))
                        Label("Tap the line you hear now", 13.sp, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (offset != null) pill("Reset") { library.setLyricOffset(null, track); isSyncing = false }
                        pill("Cancel") { isSyncing = false }
                    }
                    isAdjusting -> {
                        pill("Earlier") { library.setLyricOffset((offset ?: 0.0) - 0.5, track) }
                        pill("Later") { library.setLyricOffset((offset ?: 0.0) + 0.5, track) }
                        pill("Match") { isSyncing = true }
                        Spacer(Modifier.weight(1f))
                        pill("Done") { isAdjusting = false }
                    }
                    else -> { Spacer(Modifier.weight(1f)); pill("Lyrics off?") { isAdjusting = true } }
                }
            }
            Scrubber()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                IconAction(Icons.previous, "Previous", size = 54.dp, iconSize = 30.dp) { player.previous() }
                PlayButton(66.dp)
                IconAction(Icons.next, "Next", size = 54.dp, iconSize = 30.dp) { player.next() }
            }
        }
    }
}
