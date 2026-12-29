package io.github.imafdi.hum

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

val Accent = Color(0xFFFF7352)
val Ground = Color(0xFF0C0B0F)
val Soft = Color(0xFFA9A6B0)
val Panel = Color.White.copy(alpha = 0.08f)
val Raised = Color(0xFF1C1A21)

@Composable
fun HumTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Accent, onPrimary = Color(0xFF1C0A05), background = Ground, surface = Raised, surfaceContainerLow = Raised,
        surfaceContainer = Raised, surfaceContainerHigh = Color(0xFF26232C), onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Soft,
        secondaryContainer = Color.White.copy(alpha = 0.16f), onSecondaryContainer = Color.White),
) { Surface(color = Ground, contentColor = Color.White, content = content) }

// Icons: drawn for Hum, on a 24 by 24 grid.

object Icons {
    private fun icon(line: String, fill: String = ""): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        if (fill.isNotEmpty()) addPath(addPathNodes(fill), fill = SolidColor(Color.White))
        if (line.isNotEmpty()) addPath(addPathNodes(line), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
    private fun ring(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    val home = icon("M3 11l9-8 9 8v9a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z")
    val search = icon(ring(11f, 11f, 7f) + "M20 20l-4-4")
    val library = icon("M4 4v16M9 4v16M14 5l5 15")
    val play = icon("", "M7 4l13 8-13 8z")
    val pause = icon("", "M7 4h4v16H7zM14 4h4v16h-4z")
    val next = icon("M18 5v14", "M4 5l10 7-10 7z")
    val previous = icon("M6 5v14", "M20 5l-10 7 10 7z")
    val shuffle = icon("M3 7h4l10 10h4M18 14l3 3-3 3M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3")
    val repeat = icon("M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3")
    val repeatOne = icon("M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3M11 10.5l1.5-1v5")
    private const val HEART = "M12 20s-8-5-8-11a4.5 4.5 0 0 1 8-2.8A4.5 4.5 0 0 1 20 9c0 6-8 11-8 11z"
    val heart = icon(HEART)
    val heartFilled = icon(HEART, HEART)
    val more = icon("", ring(5f, 12f, 1.6f) + ring(12f, 12f, 1.6f) + ring(19f, 12f, 1.6f))
    val right = icon("M9 5l7 7-7 7")
    val left = icon("M15 5l-7 7 7 7")
    val down = icon("M5 9l7 7 7-7")
    val plus = icon("M12 5v14M5 12h14")
    val list = icon("M4 6h16M4 12h16M4 18h10")
    val moon = icon("M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z")
    val moonFilled = icon("M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z", "M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z")
    val note = icon("M9 18V5l11-2v13" + ring(6.5f, 18f, 2.5f) + ring(17.5f, 16f, 2.5f))
    val person = icon(ring(12f, 8f, 4f) + "M4 21c1-5 4-7 8-7s7 2 8 7")
    val mic = icon("M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v3")
    val link = icon("M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1")
    val speaker = icon("M6 17H4V5h16v12h-2", "M8 21l4-5 4 5z")
    val grip = icon("M5 9h14M5 15h14")
    val check = icon("M5 12.5l4.5 4.5L19 7.5")
    val close = icon("M6 6l12 12M18 6L6 18")
    val lock = icon("M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM8 11V8a4 4 0 0 1 8 0v3")
    val open = icon("M9 5H5v14h14v-4M13 5h6v6M19 5l-9 9")
    val clock = icon(ring(12f, 12f, 8.5f) + "M12 7v5l3.5 2")
    val block = icon(ring(12f, 12f, 8.5f) + "M6 6l12 12")
    val sliders = icon("M4 7h9M19 7h1M4 12h2M12 12h8M4 17h9M19 17h1" + ring(16f, 7f, 2.5f) + ring(9f, 12f, 2.5f) + ring(16f, 17f, 2.5f))
    val bolt = icon("", "M13 2L5 14h6l-1 8 9-13h-6z")
    val sun = icon("M3 18h18M7 18a5 5 0 0 1 10 0M12 5v3M4.5 9.5l2 2M19.5 9.5l-2 2")
    val sparkle = icon("", "M12 3l2 6 6 2-6 2-2 6-2-6-6-2 6-2z")
    val refresh = icon("M20 11a8 8 0 1 0-2 6M20 5v6h-6")
    val pencil = icon("M4 20l1-4L16 5l3 3L8 19z")
    val trash = icon("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13")
    val share = icon("M12 15V4M8 7l4-4 4 4M5 12v8h14v-8")
    val swap = icon("M4 8h14M15 5l3 3-3 3M20 16H6M9 13l-3 3 3 3")
    val hand = icon("M9 11V5a1.5 1.5 0 0 1 3 0v5l5 1.5a2 2 0 0 1 1.5 2.3L17.5 19a3 3 0 0 1-3 2H12c-1.500 0-2.500-.7-3.300-1.800L5.500 15c1-1.500 2.500-1 3.500 0z")
    val import = icon("M12 4v11M8 11l4 4 4-4M5 15v5h14v-5")
    val queueNext = icon("M4 6h16M4 12h9M4 18h9", "M16 12l5 3.500-5 3.500z")
}

// Text

@Composable
fun Label(text: String, size: TextUnit = 16.sp, weight: FontWeight = FontWeight.Normal, color: Color = Color.Unspecified, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.28f, fontWeight = weight, letterSpacing = 0.sp, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: TextUnit = 21.sp, lines: Int = 1) =
    Text(text, modifier.semantics { heading() }, fontSize = size, lineHeight = size * 1.22f, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Note(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) = Label(text, 13.sp, color = Soft, modifier = modifier, align = align)

@Composable
fun TextAction(text: String, modifier: Modifier = Modifier, color: Color = Accent, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon, null, Modifier.size(18.dp), color)
    Label(text, 15.sp, FontWeight.SemiBold, color)
}

// Buttons

@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, iconSize: Dp = 22.dp, color: Color = LocalContentColor.current, background: Color = Color.Transparent, onClick: () -> Unit) = Box(
    modifier.size(size).clip(CircleShape).background(background).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center,
) { Icon(icon, null, Modifier.size(iconSize), color) }

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) = Row(
    modifier.widthIn(max = 500.dp).fillMaxWidth().height(56.dp).clip(CircleShape).background(if (enabled) Color.White else Color(0xFF35323B))
        .clickable(enabled && !busy, role = Role.Button, onClick = onClick),
    Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    if (busy) CircularProgressIndicator(Modifier.size(20.dp), Color.Black, strokeWidth = 2.dp)
    Label(text, 17.sp, FontWeight.Bold, if (enabled) Color(0xFF17131C) else Color(0xFFC9C6D0))
}

@Composable
fun Chip(text: String, isOn: Boolean, on: Color = Color.White, onInk: Color = Color.Black, off: Color = Color.White.copy(alpha = 0.1f), offInk: Color = Color.White, height: Dp = 44.dp, size: TextUnit = 15.sp, onClick: () -> Unit) = Box(
    Modifier.height(height).clip(CircleShape).background(if (isOn) on else off).clickable(role = Role.Button, onClick = onClick).semantics { selected = isOn }.padding(horizontal = 17.dp),
    Alignment.Center,
) { Label(text, size, FontWeight.SemiBold, if (isOn) onInk else offInk, 1) }

@Composable
fun <T> Segments(options: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, onChoose: (T) -> Unit) =
    Row(modifier.fillMaxWidth().clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).padding(3.dp)) {
        options.forEach { (value, name) ->
            val isOn = value == chosen
            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (isOn) Color.White else Color.Transparent)
                .clickable(role = Role.Tab) { onChoose(value) }.semantics { selected = isOn }, Alignment.Center) {
                Label(name, 14.sp, FontWeight.SemiBold, if (isOn) Color(0xFF17131C) else Color.White, 1)
            }
        }
    }

@Composable
fun CheckMark(isOn: Boolean) = Box(
    Modifier.size(28.dp).clip(CircleShape).background(if (isOn) Accent else Color.Transparent).then(if (isOn) Modifier else Modifier.border(2.dp, Color(0xFF8F8B98), CircleShape)), Alignment.Center,
) { if (isOn) Icon(Icons.check, null, Modifier.size(17.dp), Color(0xFF1C0A05)) }

@Composable
fun Tick(modifier: Modifier = Modifier) = Box(modifier.size(26.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.check, null, Modifier.size(16.dp), Color.Black) }

@Composable
fun Spinner(size: Dp = 24.dp, color: Color = Color.White) = CircularProgressIndicator(Modifier.size(size), color, strokeWidth = 2.5.dp)

/** Shown instead of a list that is empty or couldn't load. */
@Composable
fun Message(title: String, text: String, icon: ImageVector? = null, action: String? = null, onClick: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    if (icon != null) Icon(icon, null, Modifier.size(40.dp), Soft)
    Title(title, lines = 3)
    Label(text, 15.sp, color = Soft, align = TextAlign.Center)
    if (action != null) TextAction(action, icon = Icons.refresh, onClick = onClick)
}

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (String) -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.11f)).padding(start = 17.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Icon(Icons.search, null, Modifier.size(20.dp))
    BasicTextField(value, onChange, Modifier.weight(1f).semantics { contentDescription = hint }, textStyle = TextStyle(Color.White, 16.sp), singleLine = true, cursorBrush = SolidColor(Accent),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onDone() }),
        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Label(hint, color = Soft, lines = 1); field() } })
    if (value.isEmpty()) Spacer(Modifier.width(8.dp)) else IconAction(Icons.close, "Clear", iconSize = 18.dp, color = Soft) { onChange("") }
}

// Pictures

/** Fills whatever space it is given with the video's picture. */
@Composable
fun Picture(track: Track?, modifier: Modifier = Modifier, large: Boolean = false) = Box(modifier.background(Color(0xFF212121)), Alignment.Center) {
    if (track == null || track.needsMatch) Icon(Icons.note, null, Modifier.size(22.dp), Soft)
    else {
        // Old videos have no HD picture. The small one is there first and stays if the large one doesn't come.
        AsyncImage(track.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (large) AsyncImage(track.artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Artwork(track: Track?, size: Dp, radius: Dp = 10.dp, large: Boolean = false) = Picture(track, Modifier.size(size).clip(RoundedCornerShape(radius)), large)

/** The artist's own channel picture. Without one: a song of theirs, or their initial. */
@Composable
fun ArtistPhoto(name: String, modifier: Modifier = Modifier, fallback: Track? = null) {
    val catalog = LocalHum.current.catalog
    val photo by produceState<String?>(null, name) { value = catalog.photo(name) }
    Box(modifier.clip(CircleShape).background(Color(0xFF212121)), Alignment.Center) {
        if (fallback != null) Picture(fallback, Modifier.fillMaxSize()) else Label(name.take(1), 26.sp, FontWeight.Bold, Soft)
        if (photo != null) AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

private val tints = HashMap<String, Color>()

/** A dark colour that suits the artwork, for page backgrounds. */
@Composable
fun rememberTint(track: Track?): Color {
    val context = LocalContext.current
    val tint by produceState(tints[track?.id] ?: Color(0xFF212121), track?.id) {
        if (track == null || track.needsMatch) return@produceState
        tints[track.id]?.let { value = it; return@produceState }
        val result = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(track.thumbnail).allowHardware(false).build()) as? SuccessResult ?: return@produceState
        val pixel = Bitmap.createScaledBitmap(result.image.toBitmap(), 1, 1, true).getPixel(0, 0)
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(pixel, it) }
        value = Color.hsv(hsv[0], minOf(1f, hsv[1] * 1.5f), hsv[2].coerceIn(0.24f, 0.42f)).also { tints[track.id] = it }
    }
    return tint
}

/** Artist, with a small "Live" or "Remix" tag in front. */
@Composable
fun Byline(track: Track, size: TextUnit = 13.sp, color: Color = Soft) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    track.tag?.let { Label(it, 11.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.9f), 1, Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp)) }
    Label(track.by, size, color = color, lines = 1)
}

@Composable
fun TrackRow(track: Track, modifier: Modifier = Modifier, removal: Removal? = null, reason: String? = null, trailing: (@Composable RowScope.() -> Unit)? = null, onClick: () -> Unit) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    Row(modifier.fillMaxWidth().clickable(onClickLabel = "Play", onClick = onClick).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Artwork(track, 52.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Label(track.name, 16.sp, FontWeight.SemiBold, if (hum.player.current?.id == track.id) Accent else Color.White, 1)
            Byline(track)
            if (reason != null) Label(reason, 12.sp, color = Accent.copy(alpha = 0.9f), lines = 1)
        }
        if (track.duration > 0) Label(track.duration.clock(), 13.sp, color = Soft)
        if (trailing != null) trailing() else IconAction(Icons.more, "More options for ${track.name}", size = 44.dp, iconSize = 20.dp, color = Soft) { screens.menu = TrackMenu(track, removal) }
    }
}

class Removal(val label: String, val action: () -> Unit)
class TrackMenu(val track: Track, val removal: Removal? = null)

/** "Nothing found" and the like, without a crash for problems that were expected. */
fun Throwable.friendly() = when (this) {
    is java.net.UnknownHostException -> "Check your internet connection."
    is java.net.SocketTimeoutException -> "The connection is too slow right now."
    else -> message ?: "Something went wrong."
}

/** Loads something from the internet for a screen, with a way to try again. */
class Loaded<T>(val value: T?, val error: String?, val isLoading: Boolean, val retry: () -> Unit)

@Composable
fun <T> load(key: Any?, work: suspend () -> T): Loaded<T> {
    var value by remember(key) { mutableStateOf<T?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var attempt by remember(key) { mutableStateOf(0) }
    LaunchedEffect(key, attempt) {
        error = null
        try { value = work() } catch (e: java.io.IOException) { error = e.friendly() }
    }
    return Loaded(value, error, value == null && error == null) { attempt++ }
}

fun fade(vararg stops: Pair<Float, Color>) = Brush.verticalGradient(*stops)
