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
import androidx.compose.foundation.selection.toggleable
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


/** What Hum knows about the listener, and how to correct it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteScreen(padding: PaddingValues) {
    val library = LocalHum.current.library
    val screens = LocalScreens.current
    val taste = library.taste
    val model = library.model
    val facts = model.facts
    val artists = model.artists.take(20)
    var isForgetting by remember { mutableStateOf(false) }
    var didForget by remember { mutableStateOf(false) }
    LaunchedEffect(didForget) { if (didForget) { delay(3000); didForget = false } }

    @Composable fun heading(title: String, edit: SetupStep? = null) = Row(Modifier.padding(start = 20.dp, end = 16.dp, top = 24.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Title(title, Modifier.weight(1f))
        if (edit != null) TextAction("Edit") { screens.editing = edit }
    }
    @Composable fun pills(items: List<String>) = if (items.isEmpty()) Note("None picked.", Modifier.padding(horizontal = 36.dp)) else
        FlowRow(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            items.forEach { Box(Modifier.height(38.dp).background(Color.White.copy(alpha = 0.1f), CircleShape).padding(horizontal = 15.dp), Alignment.Center) { Label(it, 15.sp, FontWeight.SemiBold) } }
        }

    Box {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
            BackTitle("Your taste")
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).background(Raised, RoundedCornerShape(26.dp)).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                Label("How much new music", 17.sp, FontWeight.Bold)
                BalancePicker(taste.balance) { library.taste = library.taste.copy(balance = it) }
            }
            heading("What Hum has learned")
            Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().background(Raised, RoundedCornerShape(22.dp))) {
                if (facts.isEmpty()) Label("Nothing yet. After a week or two of listening, what Hum notices appears here.", 15.sp, color = Soft, modifier = Modifier.padding(16.dp))
                facts.forEach { fact ->
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Label(fact.title, weight = FontWeight.SemiBold); Note(fact.detail) }
                        IconAction(Icons.close, "Forget: ${fact.title}", iconSize = 18.dp, color = Soft) { library.taste = library.taste.forget(fact.id) }
                    }
                }
            }
            if (facts.isNotEmpty()) Note("Wrong about something? Remove it and Hum forgets it.", Modifier.padding(start = 36.dp, end = 36.dp, top = 9.dp))

            heading("Your artists", SetupStep.ARTISTS)
            if (artists.isEmpty()) Note("Pick a few artists, or just start listening.", Modifier.padding(horizontal = 36.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(artists, key = { it.name }) { artist ->
                    Column(Modifier.width(92.dp).semantics(mergeDescendants = true) { stateDescription = "${(artist.strength * 100).toInt()} percent" }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(92.dp).drawBehind {
                            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                            val inset = 2.dp.toPx()
                            val box = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
                            drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), box, style = stroke)
                            drawArc(Accent, -90f, 360f * artist.strength.toFloat().coerceAtMost(1f), false, Offset(inset, inset), box, style = stroke)
                        }.padding(8.dp)) { ArtistPhoto(artist.name, Modifier.fillMaxSize()) }
                        Label(artist.name, 13.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
                        Label(if (artist.isPicked) "You picked" else "Learned", 12.sp, color = Soft)
                    }
                }
            }
            if (artists.isNotEmpty()) Note("A fuller ring means Hum suggests them more.", Modifier.padding(start = 36.dp, end = 36.dp, top = 11.dp))
            heading("Languages", SetupStep.LANGUAGES); pills(taste.languages)
            heading("Themes", SetupStep.THEMES); pills(taste.themes)

            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp).clip(RoundedCornerShape(22.dp)).background(Raised)) {
                Row(Modifier.fillMaxWidth().clickable { screens.open(Page.Hidden) }.heightIn(min = 58.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Icon(Icons.block, null, Modifier.size(21.dp))
                    Label("Not for me", weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val hidden = listOfNotNull(taste.hiddenArtists.size.takeIf { it > 0 }?.let { count(it, "artist") }, taste.hiddenTracks.size.takeIf { it > 0 }?.let { count(it, "song") })
                    Label(hidden.joinToString(", ").ifEmpty { "Nothing" }, 15.sp, color = Soft)
                    Icon(Icons.right, null, Modifier.size(16.dp), Soft)
                }
                Box(Modifier.fillMaxWidth().clickable { isForgetting = true }.heightIn(min = 58.dp).padding(horizontal = 16.dp), Alignment.CenterStart) { Label("Forget what Hum has learned", weight = FontWeight.SemiBold, color = Color(0xFFFF8F73)) }
            }
            val updates = LocalHum.current.updates
            Row(Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(22.dp)).background(Raised).toggleable(updates.isOn, role = Role.Switch) { updates.isOn = it }.heightIn(min = 58.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Label("Update Hum automatically", weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(updates.isOn, null, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.White))
            }
            Note("This is Hum ${updates.current}. It asks GitHub once a day.", Modifier.padding(start = 36.dp, end = 36.dp, top = 9.dp, bottom = 24.dp))
        }
        AnimatedVisibility(didForget, Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding() + 8.dp), fadeIn() + slideInVertically(), fadeOut() + slideOutVertically()) {
            Row(Modifier.background(Color(0xFF35323B), CircleShape).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(Icons.check, null, Modifier.size(18.dp)); Label("Forgotten. Suggestions start fresh.", 15.sp, FontWeight.SemiBold) }
        }
    }
    if (isForgetting) AlertDialog({ isForgetting = false }, containerColor = Raised, title = { Title("Forget what Hum has learned?", lines = 2) },
        text = { Label("Forget My Listening keeps your languages, artists and themes. Start Over clears those too and asks you again. Your songs and playlists stay either way.", 15.sp, color = Soft) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton({ isForgetting = false; library.taste = library.taste.copy(forgotten = emptyMap()).forget("everything"); didForget = true }) { Label("Forget My Listening", 15.sp, FontWeight.Bold, Accent) }
                // What's marked "Not for me" was a decision, not something Hum learned.
                TextButton({ isForgetting = false; library.taste = Taste(hiddenArtists = taste.hiddenArtists, hiddenTracks = taste.hiddenTracks).forget("everything") }) { Label("Start Over", 15.sp, FontWeight.Bold, Color(0xFFFF8A80)) }
                TextButton({ isForgetting = false }) { Label("Cancel", 15.sp, color = Accent) }
            }
        })
}

@Composable
fun HiddenScreen(padding: PaddingValues) {
    val library = LocalHum.current.library
    val taste = library.taste
    LazyColumn(contentPadding = padding) {
        item { BackTitle("Not for me") }
        if (taste.hiddenArtists.isEmpty() && taste.hiddenTracks.isEmpty()) item { Message("Nothing hidden", "Use ••• on a song and choose Not for Me to hide it or its artist.", Icons.block) }
        items(taste.hiddenArtists) { name ->
            HiddenRow(name, "Artist", { ArtistPhoto(name, Modifier.size(52.dp)) }) { library.taste = library.taste.copy(hiddenArtists = library.taste.hiddenArtists - name) }
        }
        items(taste.hiddenTracks) { track ->
            HiddenRow(track.name, track.by, { Artwork(track, 52.dp) }) { library.taste = library.taste.copy(hiddenTracks = library.taste.hiddenTracks.filter { it.id != track.id }) }
        }
    }
}

@Composable
private fun HiddenRow(name: String, note: String, picture: @Composable () -> Unit, onAllow: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    picture()
    Column(Modifier.weight(1f)) { Label(name, weight = FontWeight.SemiBold, lines = 1); Label(note, 13.sp, color = Soft, lines = 1) }
    Chip("Allow", false, onClick = onAllow)
}
