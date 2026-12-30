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

import android.content.ComponentName
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(TRANSPARENT), SystemBarStyle.dark(TRANSPARENT))
        val hum = (application as HumApp).hum
        setContent { HumTheme { CompositionLocalProvider(LocalHum provides hum) { Root(animates = savedInstanceState == null) } } }
    }

    /** Being connected is what starts the service that plays in the background. */
    override fun onStart() {
        super.onStart()
        (application as HumApp).hum.updates.opened()
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        (application as HumApp).hum.updates.closed()
        controller?.let(MediaController::releaseFuture)
        super.onStop()
    }
}

@Composable
fun Root(screens: Screens = remember { Screens() }, animates: Boolean = false) {
    val hum = LocalHum.current
    val player = hum.player
    val library = hum.library
    var showsSplash by remember { mutableStateOf(animates) }
    CompositionLocalProvider(LocalScreens provides screens) {
        val bars = WindowInsets.safeDrawing.asPaddingValues()
        val hasPlayer = player.current != null
        val padding = PaddingValues(top = bars.calculateTopPadding() + 8.dp, bottom = bars.calculateBottomPadding() + if (hasPlayer) 164.dp else 96.dp)
        BackHandler(screens.page != null || screens.tab != Tab.HOME) { if (screens.page != null) screens.back() else screens.tab = Tab.HOME }
        Box(Modifier.fillMaxSize().background(Ground)) {
            // Keeps every screen's place in its list when coming back to it.
            val places = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            places.SaveableStateProvider("${screens.tab} ${screens.stack.size} ${screens.page}") {
                when (val page = screens.page) {
                    null -> when (screens.tab) { Tab.HOME -> HomeScreen(padding); Tab.EXPLORE -> ExploreScreen(padding); Tab.LIBRARY -> LibraryScreen(padding) }
                    is Page.Tracks -> TracksScreen(page.source, padding)
                    Page.Taste -> TasteScreen(padding)
                    Page.Hidden -> HiddenScreen(padding)
                    is Page.Artist -> ArtistScreen(page.name, padding)
                    else -> ListingScreen(page, padding)
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(padding.calculateBottomPadding() + 24.dp).background(fade(0f to Color.Transparent, 0.7f to Ground)))
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = bars.calculateBottomPadding() + 10.dp).padding(horizontal = 14.dp).widthIn(max = 520.dp), Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(hasPlayer) { MiniPlayer { screens.showsPlayer = true } }
                TabBar(screens)
            }
            AnimatedVisibility(screens.showsPlayer && hasPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) { PlayerScreen { screens.showsPlayer = false } }
        }
        screens.menu?.let { TrackMenuSheet(it) { screens.menu = null } }
        player.fixing?.let { WrongSongSheet(it) { player.fixing = null } }
        player.renaming?.let { NameDialog(it) { player.renaming = null } }
        screens.editing?.let { step -> SetupScreen(step) { screens.editing = null } }
        if (screens.showsMove) MoveScreen { screens.showsMove = false }
        // The setup waits for the opening animation.
        if (!library.taste.isSetUp && !showsSplash) SetupScreen {}
        library.saveError?.let { Alert("Library not saved", it) {} }
        if (showsSplash) Splash { showsSplash = false }
    }
}

private val Glass = Color(0xF22C2A32)

@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    val player = LocalHum.current.player
    val track = player.current ?: return
    Row(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(20.dp)).background(Glass).border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(20.dp)), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Open the player", onClick = onOpen).padding(start = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Artwork(track, 44.dp, 11.dp)
            Column { Label(track.name, 15.sp, FontWeight.SemiBold, lines = 1); Label(player.errorMessage ?: track.by, 13.sp, color = if (player.errorMessage == null) Color(0xFFC3C0CA) else Accent, lines = 1) }
        }
        PlayButton(48.dp, Color.White, Color.Transparent)
        IconAction(Icons.next, "Next") { player.next() }
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
private fun TabBar(screens: Screens) = Row(Modifier.fillMaxWidth().height(62.dp).clip(CircleShape).background(Glass).border(1.dp, Color.White.copy(alpha = 0.09f), CircleShape).padding(4.dp)) {
    Tab.entries.forEach { tab ->
        val isOn = tab == screens.tab
        Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (isOn) Color.White.copy(alpha = 0.1f) else Color.Transparent).clickable(role = Role.Tab) { screens.choose(tab) }.semantics(mergeDescendants = true) { selected = isOn }, Arrangement.Center, Alignment.CenterHorizontally) {
            val ink = if (isOn) Accent else Color(0xFFE9E7EE)
            Icon(when (tab) { Tab.HOME -> Icons.home; Tab.EXPLORE -> Icons.search; Tab.LIBRARY -> Icons.library }, null, Modifier.size(22.dp), ink)
            Label(tab.label, 11.sp, FontWeight.SemiBold, ink)
        }
    }
}

/** Covers the app on a cold start while the logo draws itself. Home loads underneath, so it costs no waiting. */
@Composable
fun Splash(onDone: () -> Unit) {
    val drawn = remember { Animatable(0f) }
    val leaving = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        drawn.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
        delay(200)
        leaving.animateTo(1f, tween(300))
        onDone()
    }
    Box(Modifier.fillMaxSize().alpha(1f - leaving.value).background(Ground).clearAndSetSemantics {}, Alignment.Center) { HumMark(drawn.value, Modifier.size(150.dp).scale(1f + leaving.value * 0.25f)) }
}
