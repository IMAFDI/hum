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


// Small windows over the app.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Raised) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { content(onClose) }
}

@Composable
fun SheetRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color = Color.White, isOn: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 22.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) { Icon(icon, null, Modifier.size(22.dp), color); Label(text, 16.sp, color = color, lines = 1, modifier = Modifier.weight(1f)); if (isOn) Icon(Icons.check, "Chosen", Modifier.size(20.dp), Accent) }

/** What can be done with a song. The full YouTube title stays one tap away. */
@Composable
fun TrackMenuSheet(menu: TrackMenu, onClose: () -> Unit) {
    val hum = LocalHum.current
    val context = LocalContext.current
    val track = menu.track
    val library = hum.library
    var part by remember { mutableStateOf("") }
    Sheet(onClose) { close ->
        Row(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Artwork(track, 56.dp)
            Column { Label(track.title, 15.sp, FontWeight.SemiBold, lines = 3); Note(track.artist) }
        }
        when (part) {
            "playlist" -> {
                SheetRow("New Playlist", Icons.plus) { library.createPlaylist(track.name, track); close() }
                library.playlists.forEach { SheetRow(it.name, Icons.list) { library.add(track, it.id); close() } }
            }
            "hide" -> {
                fun hide(taste: Taste) { library.taste = taste; hum.player.drop(library.model::isHidden); close() }
                SheetRow("Hide This Song", Icons.note) { hide(library.taste.copy(hiddenTracks = library.taste.hiddenTracks + track)) }
                SheetRow("Hide ${track.leadArtist}", Icons.person) { hide(library.taste.copy(hiddenArtists = library.taste.hiddenArtists + track.leadArtist)) }
            }
            else -> {
                SheetRow("Play Next", Icons.queueNext) { hum.player.playNext(track); close() }
                SheetRow("Add to Queue", Icons.list) { hum.player.addToQueue(track); close() }
                val isLiked = library.isLiked(track)
                SheetRow(if (isLiked) "Remove from Liked" else "Like", if (isLiked) Icons.heartFilled else Icons.heart) { library.toggleLike(track); close() }
                SheetRow("Add to Playlist", Icons.plus) { part = "playlist" }
                if (library.wanted(track) != null) SheetRow("Wrong Song?", Icons.swap) { hum.player.fixing = track; close() }
                if (!track.needsMatch) SheetRow("Share", Icons.share) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, track.link), null)); close()
                }
                SheetRow("Edit Name", Icons.pencil) { hum.player.renaming = track; close() }
                SheetRow("Swap Name and Artist", Icons.swap) { hum.player.rename(track, Names.Name(track.by, track.name)); close() }
                SheetRow("Not for Me", Icons.block) { part = "hide" }
                menu.removal?.let { SheetRow(it.label, Icons.trash, Color(0xFFFF8A80)) { it.action(); close() } }
            }
        }
    }
}

@Composable
fun SleepSheet(onClose: () -> Unit) {
    val player = LocalHum.current.player
    Sheet(onClose) { close ->
        Title("Sleep timer", Modifier.padding(start = 22.dp, bottom = 8.dp))
        (listOf(Sleep.Off to "Off") + listOf(5, 15, 30, 60).map { Sleep.Minutes(it) to "$it minutes" } + (Sleep.EndOfTrack to "End of track")).forEach { (value, name) ->
            SheetRow(name, Icons.moon, isOn = player.sleep == value) { player.sleep = value; close() }
        }
    }
}

/** The dialog behind "Edit Name". */
@Composable
fun NameDialog(track: Track, onClose: () -> Unit) {
    val hum = LocalHum.current
    var name by remember { mutableStateOf(track.name) }
    var artist by remember { mutableStateOf(track.by) }
    AlertDialog(onClose, containerColor = Raised, title = { Title("Edit name") },
        confirmButton = { TextButton({ onClose(); hum.player.rename(track, Names.Name(name.trim(), artist.trim().ifEmpty { track.by })) }, enabled = name.isNotBlank()) { Label("Save", 15.sp, FontWeight.Bold, Accent) } },
        dismissButton = {
            if (hum.library.isRenamed(track)) TextButton({ onClose(); hum.player.rename(track, null) }) { Label("Use Hum's Name", 15.sp, color = Accent) }
            TextButton(onClose) { Label("Cancel", 15.sp, color = Accent) }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Label("On YouTube: ${track.title}", 15.sp, color = Soft, lines = 4)
                androidx.compose.material3.OutlinedTextField(name, { name = it }, label = { Label("Name", 14.sp) }, singleLine = true)
                androidx.compose.material3.OutlinedTextField(artist, { artist = it }, label = { Label("Artist", 14.sp) }, singleLine = true)
            }
        })
}

@Composable
fun TextDialog(title: String, hint: String, action: String, note: String? = null, start: String = "", onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(onClose, confirmButton = { TextButton({ onClose(); onDone(text) }) { Label(action, 15.sp, FontWeight.Bold, Accent) } }, dismissButton = { TextButton(onClose) { Label("Cancel", 15.sp, color = Accent) } },
        title = { Title(title) }, containerColor = Raised, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (note != null) Label(note, 15.sp, color = Soft)
                androidx.compose.material3.OutlinedTextField(text, { text = it }, label = { Label(hint, 14.sp) }, singleLine = true)
            }
        })
}

@Composable
fun Alert(title: String, text: String, onClose: () -> Unit) = AlertDialog(onClose, confirmButton = { TextButton(onClose) { Label("OK", 15.sp, FontWeight.Bold, Accent) } }, title = { Title(title, lines = 3) }, text = { Label(text, 15.sp, color = Soft) }, containerColor = Raised)

@Composable
fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onDone: () -> Unit) = AlertDialog(onClose,
    confirmButton = { TextButton({ onClose(); onDone() }) { Label(action, 15.sp, FontWeight.Bold, Color(0xFFFF8A80)) } }, dismissButton = { TextButton(onClose) { Label("Cancel", 15.sp, color = Accent) } },
    title = { Title(title, lines = 3) }, text = { Label(text, 15.sp, color = Soft) }, containerColor = Raised)
