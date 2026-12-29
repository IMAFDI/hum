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

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

private enum class MoveStep { START, PICK, FOUND }

/** "Move from Spotify": get the file, choose what to bring, see what Hum found. */
@Composable
fun MoveScreen(test: SpotifyArchive? = null, found: Boolean = false, onClose: () -> Unit) {
    val library = LocalHum.current.library
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(if (test == null) MoveStep.START else if (found) MoveStep.FOUND else MoveStep.PICK) }
    var archive by remember { mutableStateOf(test) }
    var isReading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lists by remember { mutableStateOf(test?.playlists?.indices?.toSet().orEmpty()) }
    var wantsLiked by remember { mutableStateOf(true) }
    var wantsHistory by remember { mutableStateOf(true) }
    var leftOut by remember { mutableStateOf(emptySet<String>()) }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isEmpty()) return@rememberLauncherForActivityResult
        isReading = true
        scope.launch {
            try {
                val read = io { SpotifyArchive.read(files.map { file -> fileName(context, file) to { context.contentResolver.openInputStream(file) ?: throw IOException("This file can't be opened.") } }) }
                archive = read; lists = read.playlists.indices.toSet(); leftOut = emptySet()
                wantsLiked = read.liked.isNotEmpty(); wantsHistory = read.hasHistory
                step = MoveStep.PICK
            } catch (e: IOException) { error = e.friendly() } catch (_: SecurityException) { error = "This file can't be opened." } finally { isReading = false }
        }
    }
    val back = { when (step) { MoveStep.START -> onClose(); MoveStep.PICK -> step = MoveStep.START; MoveStep.FOUND -> step = MoveStep.PICK } }
    BackHandler(onBack = back)
    fun finish() { archive?.let { library.move(it, lists, wantsLiked, wantsHistory, leftOut) }; onClose() }

    Column(Modifier.fillMaxSize().background(Ground).pointerInput(Unit) { detectTapGestures {} }.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { IconAction(if (step == MoveStep.START) Icons.close else Icons.left, if (step == MoveStep.START) "Close" else "Back", onClick = back) }
        val current = archive
        LazyColumn(Modifier.weight(1f).widthIn(max = 640.dp), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                step == MoveStep.START || current == null -> item { Start(context) }
                step == MoveStep.PICK -> pick(current, lists, { lists = it }, wantsLiked, { wantsLiked = !wantsLiked }, wantsHistory, { wantsHistory = !wantsHistory })
                else -> found(current, leftOut) { leftOut = if (it in leftOut) leftOut - it else leftOut + it }
            }
        }
        val button = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        when {
            step == MoveStep.START || current == null -> BigButton(if (isReading) "Reading your file…" else "Choose ZIP file", button, busy = isReading) {
                chooser.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "application/json"))
            }
            step == MoveStep.PICK -> {
                val songs = (current.playlists.filterIndexed { i, _ -> i in lists }.flatMap { it.songs } + if (wantsLiked) current.liked else emptyList()).distinct().size
                BigButton(if (songs > 0) "Move ${count(songs, "song")}" else if (wantsHistory) "Move listening history" else "Pick something to move", button, enabled = songs > 0 || wantsHistory) { if (wantsHistory) step = MoveStep.FOUND else finish() }
            }
            else -> BigButton("Start listening", button) { finish() }
        }
    }
    error?.let { Alert("Hum couldn't use this file", it) { error = null } }
}

private fun fileName(context: android.content.Context, file: Uri): String =
    context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: file.lastPathSegment.orEmpty()

@Composable
private fun PageHead(title: String, note: String) = Column(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(5.dp)) { Title(title, size = 31.sp, lines = 2); Label(note, color = Soft) }

@Composable
private fun Start(context: android.content.Context) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    PageHead("Move from Spotify", "Bring your playlists, liked songs and taste.")
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Box(Modifier.size(176.dp, 112.dp), Alignment.Center) {
            listOf(Triple(Color(0xFF3F51B5), Icons.moonFilled, -11f), Triple(Color(0xFFD8436F), Icons.heartFilled, -3f), Triple(Color(0xFFE08A1E), Icons.note, 7f)).forEachIndexed { i, (color, icon, turn) ->
                Box(Modifier.offset(((i - 1) * 42).dp).rotate(turn).size(84.dp).shadow(10.dp, RoundedCornerShape(16.dp)).background(color, RoundedCornerShape(16.dp)), Alignment.Center) { Icon(icon, null, Modifier.size(30.dp)) }
            }
        }
        Icon(Icons.right, null, Modifier.size(28.dp), Soft)
        Box(Modifier.size(96.dp).background(Accent, RoundedCornerShape(25.dp)), Alignment.Center) { HumMark(1f, Modifier.size(76.dp), Color.White) }
    }
    @Composable fun step(number: Int, title: String, note: String, extra: @Composable () -> Unit = {}) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.11f), CircleShape), Alignment.Center) { Label("$number", 16.sp, FontWeight.Bold) }
        Column(Modifier.padding(top = 4.dp)) { Label(title, 17.sp, FontWeight.SemiBold); Label(note, 15.sp, color = Soft); extra() }
    }
    step(1, "Ask Spotify for your data", "Choose account data. Add streaming history if you want Hum to know you better.") {
        TextAction("Open the Spotify page", icon = Icons.open) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.spotify.com/account/privacy/"))) } catch (_: android.content.ActivityNotFoundException) {} }
    }
    step(2, "Wait until it's ready", "This can take days. Spotify says how long.")
    step(3, "Choose the ZIP file here", "You don't need to open it first. If you got two, choose both.")
    Row(Modifier.fillMaxWidth().background(Raised, RoundedCornerShape(20.dp)).padding(15.dp), Arrangement.spacedBy(12.dp)) {
        Icon(Icons.lock, null, Modifier.size(22.dp), Accent)
        Label("Hum reads only your music, never your address or payment details. The file stays on your phone.", 14.sp)
    }
}

private fun LazyListScope.pick(archive: SpotifyArchive, lists: Set<Int>, onLists: (Set<Int>) -> Unit, liked: Boolean, onLiked: () -> Unit, history: Boolean, onHistory: () -> Unit) {
    item { PageHead("What comes along?", "You can bring the rest later.") }
    if (archive.liked.isNotEmpty()) item { Choice("Liked songs", count(archive.liked.size, "song"), Icons.heartFilled, Accent, liked, onLiked) }
    archive.years?.takeIf { archive.hasHistory }?.let { years -> item { Choice("Listening history", "${span(years)}. Only teaches Hum your taste.", Icons.clock, Color(0xFF2C5AA8), history, onHistory) } }
    if (archive.playlists.isEmpty()) return
    val every = lists.size == archive.playlists.size
    item {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Title("Playlists", Modifier.weight(1f)); TextAction(if (every) "Clear all" else "Select all") { onLists(if (every) emptySet() else archive.playlists.indices.toSet()) } }
    }
    val colors = listOf(0xFFE08A1E, 0xFF3F51B5, 0xFF2B8C8C, 0xFFD8436F, 0xFF7A3FA0, 0xFF1B7A64)
    itemsIndexed(archive.playlists) { i, list ->
        val isOn = i in lists
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox) { onLists(if (isOn) lists - i else lists + i) }.semantics { selected = isOn }.padding(end = 10.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(Color(colors[i % colors.size]), RoundedCornerShape(11.dp)), Alignment.Center) { Icon(Icons.list, null) }
            Column(Modifier.weight(1f)) { Label(list.name, weight = FontWeight.SemiBold, lines = 1); Note(count(list.songs.size, "song")) }
            CheckMark(isOn)
        }
    }
}

private fun span(years: IntRange) = if (years.first == years.last) "${years.first}" else "${years.first} to ${years.last}"

@Composable
private fun Choice(title: String, note: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, isOn: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Raised).clickable(role = Role.Checkbox, onClick = onClick).semantics { selected = isOn }.padding(start = 11.dp, end = 14.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(56.dp).background(color, RoundedCornerShape(14.dp)), Alignment.Center) { Icon(icon, null) }
    Column(Modifier.weight(1f)) { Label(title, 17.sp, FontWeight.SemiBold); Label(note, 14.sp, color = Soft) }
    CheckMark(isOn)
}

private fun LazyListScope.found(archive: SpotifyArchive, leftOut: Set<String>, onToggle: (String) -> Unit) {
    item { PageHead("Here's what Hum found", archive.years?.let { "From your listening, ${span(it)}." }.orEmpty()) }
    item { Title("Your top artists"); Label("Moved on from someone? Tap to leave them out.", 14.sp, color = Soft) }
    items(archive.artists.take(9).chunked(3)) { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { artist ->
                val isOn = artist.name !in leftOut
                Column(Modifier.weight(1f).clickable(role = Role.Checkbox) { onToggle(artist.name) }.semantics { selected = isOn }, horizontalAlignment = Alignment.CenterHorizontally) {
                    ArtistPhoto(artist.name, Modifier.size(96.dp).alpha(if (isOn) 1f else 0.28f))
                    androidx.compose.material3.Text(artist.name, Modifier.padding(top = 7.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, textDecoration = if (isOn) null else TextDecoration.LineThrough)
                    Label(if (isOn) count(artist.plays, "play") else "Left out", 12.sp, color = Soft)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    item { Title("Your most played", Modifier.padding(top = 8.dp)) }
    items(archive.top) { (song, plays) ->
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(song.title, weight = FontWeight.SemiBold, lines = 1); Label(song.artist, 13.sp, color = Soft, lines = 1) }; Label(count(plays, "play"), 13.sp, color = Soft) }
    }
    item { Note("This is a starting point. What you play in Hum slowly takes over.") }
}
