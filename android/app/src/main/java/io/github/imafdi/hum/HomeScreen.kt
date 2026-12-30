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

import java.time.LocalTime

private enum class Filter(val label: String) { FOR_YOU("For you"), MUSIC("Music"), PODCASTS("Podcasts"), FOCUS("Focus") }

@Composable
fun HomeScreen(padding: PaddingValues) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    var filter by remember { mutableStateOf(Filter.FOR_YOU) }
    var showsSleep by remember { mutableStateOf(false) }
    val hour = LocalTime.now().hour
    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        item {
            PageTitle(when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }) {
                IconAction(Icons.sliders, "Your taste") { screens.open(Page.Taste) }
                IconAction(if (hum.player.sleep == Sleep.Off) Icons.moon else Icons.moonFilled, "Sleep timer") { showsSleep = true }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Filter.entries) { Chip(it.label, it == filter) { filter = it } }
            }
        }
        when (filter) {
            Filter.FOR_YOU -> forYou(hum, screens, hour)
            Filter.MUSIC -> items(MusicRows.rows(hum.library.taste.languages), key = { it.query }) { Shelf(it, isMixed = true) }
            Filter.PODCASTS -> shelves("Popular podcasts" to "podcast full episode", "Hindi podcasts" to "hindi podcast full episode", "Business" to "business podcast episode", "Stories" to "story podcast episode", songsOnly = false)
            Filter.FOCUS -> shelves("Lofi" to "lofi study mix", "Deep focus" to "deep focus music", "Rain and nature" to "rain sounds for work", "Piano" to "calm piano music for work", songsOnly = false)
        }
    }
    if (showsSleep) SleepSheet { showsSleep = false }
    val taste = hum.library.taste
    LaunchedEffect(taste.languages, taste.artists, taste.themes, taste.balance, taste.forgotten, taste.isSetUp) {
        if (!taste.isSetUp) return@LaunchedEffect
        try {
            hum.player.prepare(hum.recommender.suggestions(TrackSource.Daily).take(1).map { it.track })
            hum.recommender.suggestions(TrackSource.Fresh)
        } catch (_: IOException) {}
    }
}

@Composable
fun PageTitle(text: String, actions: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, bottom = 12.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
    Title(text, Modifier.weight(1f), 32.sp)
    actions()
}

private fun LazyListScope.shelves(vararg items: Pair<String, String>, songsOnly: Boolean = true) =
    items(items.toList(), key = { it.second }) { (name, query) -> Shelf(TrackSource.Search(name, query, songsOnly)) }

/** YouTube has no mixes for spoken recordings. */
private fun hasMix(track: Track) = !track.isSpoken && track.duration < TitleCleaner.LONG_TRACK

private fun LazyListScope.forYou(hum: Hum, screens: Screens, hour: Int) {
    val library = hum.library
    val artists = library.topArtists
    val onRepeat = library.onRepeat
    val last = library.history.firstOrNull()
    hum.updates.available?.let { release -> item("update") { UpdateCard(release) } }
    item {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp)) {
            (hum.player.current ?: last)?.let { ContinueCard(it) }
            RightForNow(Moment.at(hour), artists.firstOrNull()?.first ?: library.taste.artists.firstOrNull(), library.taste.language())
        }
    }
    item {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("Your playlists", Modifier.weight(1f))
                TextAction("See all") { screens.choose(Tab.LIBRARY) }
            }
            val tiles = buildList {
                add(Triple<TrackSource, Int, Track?>(TrackSource.Liked, library.liked.size, null))
                library.playlists.take(5).forEach { add(Triple(TrackSource.List(it.id), it.tracks.size, it.tracks.firstOrNull())) }
                if (library.playlists.size < 5 && library.history.isNotEmpty()) add(Triple(TrackSource.History, library.history.size, last))
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        pair.forEach { (source, count, cover) -> PlaylistTile(source, count, cover, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    if (onRepeat.isNotEmpty()) item { OnRepeat(onRepeat) }
    if (artists.size > 2) item { ArtistsRow(artists) }
    item {
        val favourites = library.model.artists.take(12).map { it.name }
        val seeds = library.history.filter { hasMix(it) }.distinctBy { it.by }.take(3)
        val mixes = listOf(TrackSource.Daily, TrackSource.Fresh) + seeds.map { TrackSource.Mix("${it.by} Mix", it) } +
            Recommender.moods.keys.map { Recommender.mood(it, favourites, library.taste.languages.firstOrNull()) }
        Title("Made for you", Modifier.padding(start = 20.dp, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(mixes) { MixCard(it) } }
    }
    val seed = library.history.firstOrNull(::hasMix)
    if (seed != null) item(seed.id) { Because(seed) } else if (last == null) shelves("Trending songs" to "trending songs official video")
    if ("Podcasts" in library.taste.themes) shelves("Popular podcasts" to library.taste.language()?.let { "$it " }.orEmpty() + "podcast full episode", songsOnly = false)
}

@Composable
private fun UpdateCard(release: Updates.Release) {
    val updates = LocalHum.current.updates
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().background(Panel, RoundedCornerShape(20.dp)).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Hum ${release.version} is available", weight = FontWeight.SemiBold)
                Note(updates.error ?: when {
                    updates.isWorking -> "Getting the update"
                    updates.isAutomatic -> "Installs by itself when you're not using Hum"
                    else -> "Android asks whether Hum may install updates"
                })
            }
            IconAction(Icons.close, "Not now", iconSize = 18.dp, color = Soft) { updates.dismiss() }
        }
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (updates.isWorking) Spinner() else Chip("Update now", true) { updates.update() }
            TextAction("See what's new") { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(release.page))) }
        }
    }
}

@Composable
private fun ContinueCard(track: Track) {
    val player = LocalHum.current.player
    val screens = LocalScreens.current
    val isCurrent = player.current?.id == track.id
    val position = if (isCurrent) player.position else player.savedPosition(track)
    val isPlaying = isCurrent && player.isPlaying
    LaunchedEffect(track.id) { player.prepare(listOf(track)) }
    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(26.dp)).combinedClickable(onClickLabel = if (isPlaying) "Pause" else "Play", onLongClick = { screens.menu = TrackMenu(track) }) {
        if (isCurrent) player.toggle() else player.play(listOf(track), from = position)
    }) {
        Picture(track, Modifier.fillMaxSize(), large = true)
        Box(Modifier.fillMaxSize().background(fade(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Row(Modifier.align(Alignment.BottomStart).padding(18.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label(if (isPlaying) "Playing now" else "Continue listening", 13.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.85f))
                Title(track.name, size = 23.sp)
                Label("${track.by}, ${(track.duration - position).clock()} left", 14.sp, color = Color.White.copy(alpha = 0.85f), lines = 1)
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth((position / track.duration.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
                }
            }
            Box(Modifier.size(52.dp).background(Color.White, CircleShape), Alignment.Center) { Icon(if (isPlaying) Icons.pause else Icons.play, null, tint = Color.Black) }
        }
    }
}

/** The coloured card on Home. What it offers depends on the time of day. */
@Composable
fun RightForNow(moment: Moment, artist: String?, language: String?) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val scope = rememberCoroutineScope()
    var choice by remember(moment) { mutableIntStateOf(0) }
    var isStarting by remember { mutableStateOf(false) }
    var failed by remember(moment, choice) { mutableStateOf(false) }
    val picks = moment.picks(artist, language)
    val pick = picks[choice]
    // Loaded ahead, so play starts at once.
    LaunchedEffect(pick.source) {
        try { hum.player.prepare(hum.library.visible(optionally { hum.catalog.tracks(pick.source) }).take(1)) } catch (_: IOException) {}
    }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(moment.background)) {
        Sky(moment, Modifier.matchParentSize())
        Column(Modifier.padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { screens.open(pick.source) }) {
                    Label("Right for now", 13.sp, FontWeight.SemiBold, moment.ink.copy(alpha = 0.8f))
                    Label(pick.name, 23.sp, FontWeight.Bold, moment.ink, 1)
                    Label(if (failed) "Couldn't load. Tap play to try again" else pick.note, 14.sp, color = moment.ink.copy(alpha = 0.8f), lines = 1)
                }
                if (isStarting) Box(Modifier.size(52.dp).background(Color.White, CircleShape), Alignment.Center) { Spinner(color = Color.Black) }
                else IconAction(Icons.play, "Play ${pick.name}", size = 52.dp, color = Color.Black, background = Color.White) {
                    isStarting = true
                    scope.launch {
                        try {
                            val tracks = hum.library.visible(hum.catalog.tracks(pick.source))
                            failed = tracks.isEmpty()
                            hum.player.play(tracks, source = pick.name)
                            if (!failed) pick.sleep?.let { hum.player.sleep = it }
                        } catch (_: IOException) { failed = true } finally { isStarting = false }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                picks.forEachIndexed { i, item -> Chip(item.chip, i == choice, moment.ink, moment.background, moment.ink.copy(alpha = 0.14f), moment.ink) { choice = i } }
            }
        }
    }
}

/** A sun that rises, climbs and sets, then a moon. */
@Composable
private fun Sky(moment: Moment, modifier: Modifier) = Canvas(modifier) {
    val soft = Color.White.copy(alpha = 0.42f)
    when (moment) {
        Moment.MORNING -> drawCircle(soft, 95.dp.toPx(), Offset(size.width - 49.dp.toPx(), 37.dp.toPx()))
        Moment.DAY -> drawCircle(soft, 65.dp.toPx(), Offset(size.width - 87.dp.toPx(), 3.dp.toPx()))
        Moment.EVENING -> drawCircle(Color(0xFFFFCC85), 85.dp.toPx(), Offset(size.width - 65.dp.toPx(), size.height + 7.dp.toPx()))
        Moment.NIGHT -> {
            val middle = Offset(size.width - 43.dp.toPx(), size.height - 38.dp.toPx())
            // On narrow phones the buttons reach it, so it stays in the background.
            drawCircle(Color(0xFFF6F0DD).copy(alpha = if (size.width < 350.dp.toPx()) 0.22f else 1f), 21.dp.toPx(), middle)
            drawCircle(moment.background, 21.dp.toPx(), middle - Offset(11.dp.toPx(), 9.dp.toPx()))
        }
    }
}

@Composable
private fun PlaylistTile(source: TrackSource, count: Int, cover: Track?, modifier: Modifier) {
    val screens = LocalScreens.current
    Row(modifier.height(62.dp).clip(RoundedCornerShape(14.dp)).background(Panel).clickable { screens.open(source) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (source == TrackSource.Liked) Box(Modifier.size(62.dp).background(Accent), Alignment.Center) { Icon(Icons.heartFilled, null) } else Picture(cover, Modifier.size(62.dp))
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Label(LocalHum.current.library.title(source), 13.sp, FontWeight.SemiBold, lines = 2)
            Label(count(count, "track"), 12.sp, color = Soft)
        }
    }
}

@Composable
private fun OnRepeat(top: List<Pair<Track, Int>>) {
    val player = LocalHum.current.player
    val screens = LocalScreens.current
    fun play(i: Int) = player.play(top.map { it.first }, i, source = "On repeat")
    LaunchedEffect(top[0].first.id) { player.prepare(listOf(top[0].first)) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Title("On repeat", Modifier.weight(1f)); Label("This month", 14.sp, color = Soft) }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(162.dp, 190.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(onLongClick = { screens.menu = TrackMenu(top[0].first) }) { play(0) }) {
                Picture(top[0].first, Modifier.fillMaxSize(), large = true)
                Box(Modifier.fillMaxSize().background(fade(0.35f to Color.Transparent, 0.9f to Color.Black.copy(alpha = 0.85f))))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    Label(top[0].first.name, 16.sp, FontWeight.Bold, lines = 2)
                    Label("Most played, ${top[0].second} times", 13.sp, color = Color.White.copy(alpha = 0.85f), lines = 1)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for (i in 1..3) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).combinedClickable(onLongClick = { screens.menu = TrackMenu(top[i].first) }) { play(i) }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                    Artwork(top[i].first, 54.dp, 11.dp)
                    Column { Label(top[i].first.name, 15.sp, FontWeight.SemiBold, lines = 1); Note("${top[i].second} plays") }
                }
            }
        }
    }
}

@Composable
private fun ArtistsRow(artists: List<Pair<String, Track>>) {
    val screens = LocalScreens.current
    Title("Your artists", Modifier.padding(start = 20.dp, bottom = 12.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(artists, key = { it.first }) { (name, track) ->
            Column(Modifier.width(92.dp).clickable { screens.open(Page.Artist(name)) }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                ArtistPhoto(name, Modifier.size(92.dp), track)
                Label(name, 13.sp, FontWeight.SemiBold, lines = 1)
            }
        }
    }
}

@Composable
private fun MixCard(source: TrackSource) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    Column(Modifier.width(152.dp).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).clickable { screens.open(source) }) {
        Cover(source, Modifier.size(152.dp).clip(RoundedCornerShape(18.dp)))
        Label(hum.library.title(source), 15.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 9.dp))
        Label(when (source) {
            TrackSource.Daily, TrackSource.Fresh -> hum.recommender.ready(source).map { it.track.leadArtist }.distinct().take(3).joinToString(", ").ifEmpty { "Being made for you" }
            is TrackSource.Mix -> "Based on ${source.seed.name}"
            is TrackSource.Search -> if (source.parts.size > 1) source.parts.dropLast(1).joinToString(", ") { it.removeSuffix(" " + Recommender.moods[source.name]) } + " and more" else if (source.name == "Slow Morning") "Soft and acoustic" else "High energy"
            else -> ""
        }, 13.sp, color = Soft, lines = 1)
    }
}

/** Picture for a page of tracks: its first song, or a coloured tile while nothing is known. */
@Composable
fun Cover(source: TrackSource, modifier: Modifier = Modifier) {
    val hum = LocalHum.current
    val cover by produceState<Track?>(null, source) { if (source is TrackSource.Search) value = hum.catalog.cover(source) }
    val suggested = if (source.isSuggested) hum.recommender.ready(source).firstOrNull()?.track else null
    @Composable fun tile(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) =
        Box(modifier.background(color), Alignment.Center) { Icon(icon, null, Modifier.fillMaxSize(0.32f), Color.White.copy(alpha = 0.92f)) }
    when {
        source == TrackSource.Liked -> tile(Icons.heartFilled, Accent)
        source == TrackSource.Songs -> tile(Icons.note, Color(0xFFD8436F))
        source == TrackSource.Podcasts && hum.library.podcasts.isEmpty() -> tile(Icons.mic, Color(0xFF5A4BB0))
        suggested != null -> Picture(suggested, modifier, large = true)
        source == TrackSource.Daily -> tile(Icons.sparkle, Accent)
        source == TrackSource.Fresh -> tile(Icons.sparkle, Color(0xFF5A4BB0))
        source is TrackSource.Search -> if (cover != null) Picture(cover, modifier, large = true) else when (source.name) {
            "Fast Lane" -> tile(Icons.bolt, Color(0xFFE08A1E)); "Slow Morning" -> tile(Icons.sun, Color(0xFF2B8C8C)); else -> tile(Icons.list, Color(0xFF7A3FA0))
        }
        source is TrackSource.Mix -> Picture(source.seed, modifier, large = true)
        source is TrackSource.Online -> Picture(source.list.cover, modifier, large = true)
        else -> Picture(hum.library.tracks(source).firstOrNull(), modifier, large = true)
    }
}

@Composable
private fun Because(track: Track) {
    val hum = LocalHum.current
    val mix = load(track.id) { hum.catalog.tracks(TrackSource.Mix("Daily Mix", track)) }
    val model = hum.library.model
    val tracks = mix.value.orEmpty().filter { it.id != track.id && !model.isHidden(it) }.take(5)
    // YouTube has nothing like this song. Trying again wouldn't help.
    if (mix.value != null && tracks.isEmpty()) return
    Title("Because you played ${track.name}", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
    if (mix.error != null) TextAction("Couldn't load. Try again", Modifier.padding(horizontal = 16.dp), icon = Icons.refresh, onClick = mix.retry)
    if (mix.isLoading) Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) { repeat(5) { Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(10.dp)).background(Raised)) } }
    tracks.forEach { TrackRow(it) { hum.player.play(listOf(it), source = "Because you played ${track.name}") } }
}

@Composable
private fun Shelf(source: TrackSource.Search, isMixed: Boolean = false) {
    val hum = LocalHum.current
    val screens = LocalScreens.current
    val shelf = load(source) { hum.catalog.tracks(source) }
    // Mixed rows come in another order a few times a day.
    val tracks = remember(shelf.value, hum.library.taste) { shelf.value?.let(hum.library::visible).orEmpty().let { if (isMixed) MusicRows.mixed(it) else it } }
    Row(Modifier.padding(start = 16.dp).clip(RoundedCornerShape(12.dp)).clickable { screens.open(source) }.padding(4.dp).heightIn(min = 40.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Title(source.name)
        Icon(Icons.right, null, Modifier.size(18.dp), Soft)
    }
    if (shelf.error != null) return TextAction("Couldn't load. Try again", Modifier.padding(horizontal = 16.dp), icon = Icons.refresh, onClick = shelf.retry)
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (tracks.isEmpty()) items(6) { Box(Modifier.size(145.dp, 190.dp)) { Box(Modifier.size(145.dp).clip(RoundedCornerShape(14.dp)).background(Raised)) } }
        itemsIndexed(tracks, key = { _, track -> track.id }) { i, track ->
            Column(Modifier.width(145.dp).height(190.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).combinedClickable(onLongClick = { screens.menu = TrackMenu(track) }) { hum.player.play(tracks, i, source = source.name) }, Arrangement.spacedBy(3.dp)) {
                Artwork(track, 145.dp, 14.dp)
                Label(track.name, 13.sp, FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 5.dp))
                Byline(track, 12.sp)
            }
        }
    }
}
