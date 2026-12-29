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
import androidx.compose.ui.graphics.drawscope.scale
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


/** Three quick questions on the first start. The taste page opens single steps of it to edit. */
@Composable
fun SetupScreen(editing: SetupStep? = null, startAt: SetupStep = SetupStep.LANGUAGES, onClose: () -> Unit) {
    val library = LocalHum.current.library
    var step by remember { mutableStateOf(editing ?: startAt) }
    var draft by remember {
        val taste = library.taste
        // People who already use Hum start with the artists they play.
        mutableStateOf(if (!taste.isSetUp && taste.artists.isEmpty() && taste.forgotten.isEmpty()) taste.copy(artists = library.topArtists.take(3).map { it.first }) else taste)
    }
    var isMoving by remember { mutableStateOf(false) }

    fun move(by: Int) {
        val next = SetupStep.entries.getOrNull(step.ordinal + by)
        if (next != null) step = next else { library.taste = draft.copy(isSetUp = true); onClose() }
    }
    /** Leaves this question as it was and goes on. */
    fun skip() {
        val taste = library.taste
        draft = when (step) {
            SetupStep.LANGUAGES -> draft.copy(languages = taste.languages)
            SetupStep.ARTISTS -> draft.copy(artists = taste.artists)
            SetupStep.THEMES -> draft.copy(themes = taste.themes, balance = taste.balance)
        }
        move(1)
    }
    BackHandler { if (editing != null) onClose() else if (step != SetupStep.LANGUAGES) move(-1) }

    Column(Modifier.fillMaxSize().background(Ground).pointerInput(Unit) { detectTapGestures {} }.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (editing != null) { TextAction("Cancel", onClick = onClose); return@Row }
            if (step == SetupStep.LANGUAGES) HumMark(1f, Modifier.size(48.dp).semantics { contentDescription = "Hum" }) else IconAction(Icons.left, "Back") { move(-1) }
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Step ${step.ordinal + 1} of 3" }, Arrangement.spacedBy(6.dp)) {
                SetupStep.entries.forEach { Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (it <= step) Accent else Color.White.copy(alpha = 0.18f))) }
            }
            TextAction("Skip", color = Soft) { skip() }
        }
        Box(Modifier.weight(1f)) {
            when (step) {
                SetupStep.LANGUAGES -> Languages(draft.languages, if (editing == null) ({ isMoving = true }) else null) { draft = draft.copy(languages = it) }
                SetupStep.ARTISTS -> Artists(draft.artists, draft.languages) { draft = draft.copy(artists = it) }
                SetupStep.THEMES -> Themes(draft) { draft = it }
            }
        }
        val missing = if (step == SetupStep.ARTISTS && editing == null) 3 - draft.artists.size else 0
        BigButton(when { missing > 0 -> "Pick $missing more"; editing != null -> "Save"; step == SetupStep.THEMES -> "Start listening"; step == SetupStep.ARTISTS -> "Next, ${draft.artists.size} picked"; else -> "Next" },
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp), enabled = missing <= 0) { if (editing != null) { library.taste = draft; onClose() } else move(1) }
    }
    if (isMoving) MoveScreen {
        isMoving = false
        // The artists found in the Spotify history are picked already.
        draft = draft.copy(artists = (draft.artists + library.taste.artists).distinct())
    }
}

@Composable
private fun StepTitle(title: String, note: String) = Column(Modifier.padding(top = 12.dp, bottom = 14.dp), Arrangement.spacedBy(5.dp)) { Title(title, size = 31.sp, lines = 2); Label(note, color = Soft) }

private fun List<String>.toggle(item: String) = if (item in this) this - item else this + item

@Composable
private fun Languages(chosen: List<String>, move: (() -> Unit)?, onChange: (List<String>) -> Unit) {
    val colors = listOf(0xFFB5305C, 0xFFA85A10, 0xFF2C5AA8, 0xFF1B7A64, 0xFF7A3FA0, 0xFFB23A26, 0xFF2B6C8C, 0xFF7D6212)
    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { StepTitle("What do you listen in?", "Pick as many as you like.") }
        itemsIndexed(ArtistGuide.languages) { i, (name, native) ->
            val isOn = name in chosen
            Box(Modifier.height(108.dp).clip(RoundedCornerShape(22.dp)).background(if (isOn) Color(colors[i]) else Panel).clickable(role = Role.Checkbox) { onChange(chosen.toggle(name)) }.semantics { selected = isOn }.padding(15.dp)) {
                Label(native, 27.sp, FontWeight.Bold)
                if (isOn) Tick(Modifier.align(Alignment.TopEnd))
                Label(name, 15.sp, FontWeight.SemiBold, if (isOn) Color.White else Soft, modifier = Modifier.align(Alignment.BottomStart))
            }
        }
        if (move != null) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { TextAction("Coming from Spotify? Bring your music", onClick = move) } }
    }
}

@Composable
private fun Artists(chosen: List<String>, languages: List<String>, onChange: (List<String>) -> Unit) {
    val hum = LocalHum.current
    val played = remember { hum.library.topArtists.map { it.first } }
    var shown by remember { mutableStateOf((chosen + played.take(6) + ArtistGuide.start(languages)).distinctBy { it.key() }) }
    var because by remember { mutableStateOf(emptyMap<String, String>()) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(query) {
        if (query.isEmpty()) return@LaunchedEffect
        found = ArtistGuide.matching(query)
        delay(400)
        if (query.length > 2) try { found = (found + hum.api.channels(query).filter { it.isArtist }.map { it.name }).distinctBy { it.key() } } catch (_: IOException) {}
    }
    fun pick(name: String) {
        onChange(chosen.toggle(name))
        if (name in chosen) return
        if (name !in shown) shown = listOf(name) + shown
        val new = ArtistGuide.similar(name, shown)
        val place = shown.indexOf(name) + 1
        shown = shown.take(place) + new + shown.drop(place)
        because = because + new.associateWith { name }
        query = ""
    }
    LazyVerticalGrid(GridCells.Adaptive(102.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Column { StepTitle("Who do you love?", "Pick three or more. Similar ones will appear."); Field(query, "Search artists") { query = it } } }
        items(if (query.isEmpty()) shown else found, key = { it }) { name ->
            val isOn = name in chosen
            Column(Modifier.animateItem().clickable(role = Role.Checkbox) { pick(name) }.semantics { selected = isOn }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(102.dp)) {
                    if (isOn) Box(Modifier.fillMaxSize().border(3.dp, Accent, CircleShape))
                    ArtistPhoto(name, Modifier.padding(5.dp).fillMaxSize())
                    if (isOn) Tick(Modifier.align(Alignment.BottomEnd).background(Ground, CircleShape).padding(3.dp))
                }
                Label(name, 14.sp, FontWeight.SemiBold, lines = 2, align = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                (if (name in played) "You play them" else because[name]?.let { "Like $it" })?.let { Label(it, 12.sp, color = Soft, lines = 1) }
            }
        }
        if (query.isNotEmpty() && found.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Label("No artist found. Check the spelling.", color = Soft) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Themes(draft: Taste, onChange: (Taste) -> Unit) {
    val themes = listOf("Romantic" to 0xFFB5305C, "Party" to 0xFFB23A26, "Sad" to 0xFF2C5AA8, "Lofi" to 0xFF5A4BB0, "Workout" to 0xFFA85A10, "Sufi" to 0xFF1B7A64, "Devotional" to 0xFF7D6212, "90s" to 0xFF7A3FA0, "Indie" to 0xFF2B6C8C, "Podcasts" to 0xFF8C4A2F)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        StepTitle("What are you into?", "A starting point. Hum learns the rest.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            themes.forEach { (name, color) -> Chip(name, name in draft.themes, Color(color), Color.White, height = 50.dp, size = 17.sp) { onChange(draft.copy(themes = draft.themes.toggle(name))) } }
        }
        Title("How much new music?", Modifier.padding(top = 34.dp, bottom = 14.dp))
        BalancePicker(draft.balance) { onChange(draft.copy(balance = it)) }
    }
}

/** Ten blocks: filled ones are songs you know, outlined ones are new. */
@Composable
fun BalancePicker(balance: Balance, onChange: (Balance) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(10) { i ->
            val shape = RoundedCornerShape(8.dp)
            Box(Modifier.weight(1f).height(26.dp).then(if (i < balance.known) Modifier.background(Accent, shape) else Modifier.border(2.dp, Color.White.copy(alpha = 0.9f), shape)))
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Label("${balance.known} you know", 14.sp, FontWeight.SemiBold, Accent); Label("${10 - balance.known} new", 14.sp, FontWeight.SemiBold) }
    Segments(Balance.entries.map { it to it.label }, balance, onChoose = onChange)
}

/** The logo: "hu" drawn in one line, so the letters are also a sound wave. */
@Composable
fun HumMark(drawn: Float, modifier: Modifier = Modifier, color: Color = Accent) = Canvas(modifier) {
    scale(size.minDimension / 100f, Offset.Zero) {
        // Two strokes: the stem first, then the wave.
        val measure = PathMeasure()
        val stem = Path().apply { moveTo(22f, 16f); lineTo(22f, 78f) }
        val wave = Path().apply { moveTo(22f, 52f); arcTo(androidx.compose.ui.geometry.Rect(22f, 38f, 50f, 66f), 180f, 180f, false); lineTo(50f, 64f); arcTo(androidx.compose.ui.geometry.Rect(50f, 50f, 78f, 78f), 180f, -180f, false); lineTo(78f, 44f) }
        for ((part, from, to) in listOf(Triple(stem, 0f, 0.35f), Triple(wave, 0.35f, 1f))) {
            val done = ((drawn - from) / (to - from)).coerceIn(0f, 1f)
            if (done == 0f) continue
            measure.setPath(part, false)
            val piece = Path()
            measure.getSegment(0f, measure.length * done, piece, true)
            drawPath(piece, color, style = androidx.compose.ui.graphics.drawscope.Stroke(12f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
