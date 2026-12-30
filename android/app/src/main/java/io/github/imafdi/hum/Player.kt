package io.github.imafdi.hum

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.UnknownHostException
import kotlin.math.abs

/** Plays the queue. All of it runs on the main thread, except looking up addresses. */
@androidx.annotation.OptIn(UnstableApi::class)
class Player(
    context: Context,
    private val library: Library,
    private val streams: AudioStream,
    private val matcher: Matcher,
    private val gate: Gate,
    private val store: Store,
    private val scope: CoroutineScope,
    /** Chooses what follows when the queue ends. */
    private val continuation: suspend (Track, List<Track>) -> List<Track>,
) {
    var queue by mutableStateOf(PlayQueue())
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var position by mutableDoubleStateOf(0.0)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    /** The previous song, while it keeps playing until the new one is ready. */
    var outgoing by mutableStateOf<Track?>(null)
        private set
    var source by mutableStateOf<String?>(null)
        private set
    /** The song being corrected with "Wrong Song?". */
    var fixing by mutableStateOf<Track?>(null)
    /** The song whose name is being edited. */
    var renaming by mutableStateOf<Track?>(null)

    fun rename(track: Track, name: Names.Name?) {
        library.rename(track, name)
        // The notification and the lock screen show it too.
        for (i in 0 until exo.mediaItemCount) {
            val entry = queue.entries.firstOrNull { it.id.toString() == exo.getMediaItemAt(i).mediaId } ?: continue
            if (entry.track.id == track.id) exo.replaceMediaItem(i, item(entry))
        }
    }

    private var sleepState by mutableStateOf<Sleep>(Sleep.Off)
    var sleepsAt by mutableLongStateOf(0L)
        private set
    var sleep: Sleep
        get() = sleepState
        set(value) {
            sleepState = value
            sleepsAt = if (value is Sleep.Minutes) System.currentTimeMillis() + value.minutes * 60_000L else 0
            syncNext()
        }

    private var speedState by mutableFloatStateOf(1f)
    var speed: Float
        get() = speedState
        set(value) { speedState = value; exo.setPlaybackSpeed(value) }

    val current get() = queue.current?.track
    val duration get() = current?.duration ?: 0.0
    val progress get() = if (duration > 0) (position / duration).coerceIn(0.0, 1.0).toFloat() else 0f

    private val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(15_000).setReadTimeoutMs(15_000)

    /** Its playlist is the current song and the next one, so the next is buffered and follows without a gap. */
    val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(
            ResolvingDataSource.Factory({ Pieces(http.createDataSource()) }) { spec ->
                if (spec.uri.scheme == SCHEME) spec.withUri(Uri.parse(address(spec.uri.schemeSpecificPart.toLong()))) else spec
            }).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1)))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        // Headphones unplugged or Bluetooth gone: don't blast the speaker.
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    /** So that an update doesn't throw away a queue that was only paused for a moment. */
    var pausedAt = 0L
        private set
    private var switching: Job? = null
    private var announced: Long? = null
    private var failures = 0
    private var startedAt = 0.0
    private var rememberedAt = 0.0
    /** Seconds of the current track heard so far, or null once it has been counted as a play. */
    private var heard: Double? = 0.0

    init {
        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPlaying = playWhenReady
                if (!playWhenReady) { rememberPosition(); pausedAt = System.currentTimeMillis() }
            }

            override fun onPlaybackStateChanged(state: Int) {
                updateLoading()
                if (state == androidx.media3.common.Player.STATE_READY) begun()
                if (state == androidx.media3.common.Player.STATE_ENDED) ended()
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                val byItself = reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (!byItself || item == null) return
                current?.let(library::finished)
                queue = queue.jump(item.mediaId.toLong())
                fresh(0.0)
                announced = null
                begun()
            }

            override fun onPlayerError(error: PlaybackException) = failed(error)
        })
        scope.launch { while (true) { delay(250); tick() } }
    }

    // Controls

    fun play(tracks: List<Track>, at: Int = 0, from: Double = 0.0, source: String? = null) {
        if (at !in tracks.indices) return
        queue = queue.start(tracks, at)
        this.source = source
        failures = 0
        load(from)
    }

    fun toggle() = if (isPlaying) pause() else resume()
    fun pause() = exo.pause()

    fun resume() {
        if (current == null) return
        if (exo.mediaItemCount == 0 && switching?.isActive != true) load(position) else exo.play()
    }

    fun next() { noteSkip(); failures = 0; advance() }

    fun previous() {
        if (position > 3 || queue.index == 0) return seek(0.0)
        queue = queue.goBack()
        load()
    }

    fun seek(seconds: Double) {
        position = seconds.coerceIn(0.0, maxOf(duration, 0.0))
        startedAt = position
        if (switching?.isActive != true && exo.mediaItemCount > 0) exo.seekTo((position * 1000).toLong()) // otherwise switchTo() starts from `position`
    }

    fun jump(entry: PlayQueue.Entry) { noteSkip(); queue = queue.jump(entry.id); load() }
    fun toggleShuffle() = change(queue.toggleShuffle())
    fun cycleRepeat() = change(queue.copy(repeat = when (queue.repeat) { Repeat.OFF -> Repeat.ALL; Repeat.ALL -> Repeat.ONE; Repeat.ONE -> Repeat.OFF }))
    fun clearUpcoming() = change(queue.clearUpcoming())
    fun removeUpcoming(entry: PlayQueue.Entry) = change(queue.removeUpcoming { it.id == entry.id })
    fun moveUpcoming(from: Int, to: Int) = change(queue.moveUpcoming(from, to))
    fun playNext(track: Track) = if (current == null) play(listOf(track)) else change(queue.playNext(track))
    fun addToQueue(track: Track) = if (current == null) play(listOf(track)) else change(queue.append(listOf(track)))
    private fun change(new: PlayQueue) { queue = new; syncNext() }

    /** "Not for me": also leaves the queue, and stops if it's playing. */
    fun drop(isUnwanted: (Track) -> Boolean) {
        change(queue.removeUpcoming { isUnwanted(it.track) })
        if (current?.let(isUnwanted) == true) advance()
    }

    /** Gets songs ready in the background so they start at once when tapped. */
    fun prepare(tracks: List<Track>) {
        // Of songs without a video only the first is looked up. That changes the list, which then prepares it.
        tracks.firstOrNull()?.takeIf { it.needsMatch }?.let { first -> scope.launch { try { optionally { matched(first) } } catch (_: IOException) {} } }
        streams.prepare(tracks.filterNot { it.needsMatch }.map { it.id })
    }

    fun correct(track: Track, video: Track) {
        val wanted = library.wanted(track) ?: return
        val found = Matcher.named(video, wanted)
        val isCurrent = current?.id == track.id
        library.match(wanted, found)
        queue = queue.replace(track.id, found)
        if (isCurrent && found.id != track.id) load() else syncNext()
    }

    // Loading

    private fun load(from: Double = 0.0) {
        val entry = queue.current ?: return
        switching?.cancel()
        errorMessage = null
        fresh(from)
        announced = null
        val sounding = exo.currentMediaItem?.mediaId?.toLong()
        val keeps = exo.isPlaying && sounding != null && sounding != entry.id
        exo.playWhenReady = true
        if (!keeps) return switchTo(entry, from)
        // The old song goes on until the new one is ready, instead of silence.
        if (outgoing == null) outgoing = exo.currentMediaItem?.localConfiguration?.tag as? Track
        if (exo.mediaItemCount > exo.currentMediaItemIndex + 1) exo.removeMediaItems(exo.currentMediaItemIndex + 1, exo.mediaItemCount)
        switching = scope.launch {
            try {
                streams.address(matched(entry.track).id)
                switching = null
                queue.current?.takeIf { it.id == entry.id }?.let { switchTo(it, position) }
            } catch (e: IOException) { switching = null; failed(e) }
        }
        updateLoading()
    }

    private fun fresh(from: Double) { position = from; startedAt = from; rememberedAt = from; heard = 0.0 }

    private fun switchTo(entry: PlayQueue.Entry, from: Double) {
        outgoing = null
        exo.setMediaItem(item(entry), (from * 1000).toLong())
        exo.prepare()
        updateLoading()
    }

    private fun item(entry: PlayQueue.Entry) = MediaItem.Builder().setMediaId(entry.id.toString()).setUri("$SCHEME:${entry.id}").setTag(entry.track)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(entry.track.name).setArtist(entry.track.by)
            .setArtworkUri(if (entry.track.needsMatch) null else Uri.parse(entry.track.artwork)).build()).build()

    /** Called by the audio player, on its own thread, when it's about to open a song. */
    private fun address(entry: Long): String = runBlocking {
        val track = queue.entries.firstOrNull { it.id == entry }?.track ?: throw IOException("This song left the queue.")
        streams.address((if (track.needsMatch) withContext(Dispatchers.Main) { matched(track) } else track).id)
    }

    /** Songs from Spotify get their video the first time they're needed. */
    private suspend fun matched(track: Track): Track {
        if (!track.needsMatch) return track
        val found = matcher.find(track)
        library.match(track, found)
        queue = queue.replace(track.id, found)
        return found
    }

    private fun updateLoading() { isLoading = switching?.isActive == true || exo.playbackState == androidx.media3.common.Player.STATE_BUFFERING }

    /** The current song can be heard. */
    private fun begun() {
        val entry = queue.current ?: return
        if (switching?.isActive == true || announced == entry.id || exo.currentMediaItem?.mediaId != entry.id.toString()) return
        announced = entry.id
        library.played(entry.track)
        syncNext()
        // Endless playback: when the last song starts, more like it follow.
        if (queue.following == null) scope.launch {
            val more = continuation(entry.track, queue.entries.map { it.track })
            if (queue.current?.id == entry.id && queue.following == null) change(queue.append(more))
        }
    }

    /** Keeps the audio player's second place in step with the queue. */
    private fun syncNext() {
        if (switching?.isActive == true || exo.mediaItemCount == 0) return
        if (exo.currentMediaItemIndex > 0) exo.removeMediaItems(0, exo.currentMediaItemIndex)
        val following = queue.following.takeUnless { sleep == Sleep.EndOfTrack }
        if (exo.mediaItemCount > 1) {
            if (exo.mediaItemCount == 2 && exo.getMediaItemAt(1).mediaId == following?.id?.toString()) return
            exo.removeMediaItems(1, exo.mediaItemCount)
        }
        if (following == null) return
        exo.addMediaItem(item(following))
        if (following.track.needsMatch) scope.launch { try { streams.prepare(listOf(matched(following.track).id)) } catch (_: IOException) {} }
        else streams.prepare(listOf(following.track.id))
    }

    private fun ended() {
        if (switching?.isActive == true) { outgoing = null; return }
        current?.let(library::finished)
        if (sleep == Sleep.EndOfTrack) { sleep = Sleep.Off; pause(); return seek(0.0) }
        val next = queue.advance(automatically = true)
        if (next == null) { pause(); seek(0.0) } else { queue = next; load() }
    }

    private fun advance() {
        val next = queue.advance(automatically = false)
        if (next == null) { pause(); seek(0.0) } else { queue = next; load() }
    }

    private fun failed(error: Throwable) {
        val track = current ?: return
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        failures++
        Diary.note("Playing ${track.id} failed ($failures): ${causes.joinToString(" < ") { "${it.javaClass.simpleName} ${it.message}" }.take(400)}")
        streams.forget(track.id)
        // Trying one song after another would only make YouTube's block last longer.
        if (gate.isPaused) failures = 5
        // Searching again for a song that isn't there gives the same answer.
        if (causes.any { it is Matcher.NotFound }) failures = maxOf(failures, 2)
        val isOffline = causes.any { it is UnknownHostException }
        when {
            failures == 1 -> load(position) // Usually an expired address. A fresh one fixes it.
            failures in 2..4 && queue.upcoming.isNotEmpty() && !isOffline -> advance()
            else -> {
                exo.stop()
                exo.clearMediaItems()
                pause()
                outgoing = null
                updateLoading()
                val reason = causes.firstOrNull { it is Matcher.NotFound || it is Limited }?.message
                    ?: if (isOffline) "Check your internet connection." else causes.lastOrNull { it is IOException }?.message
                errorMessage = "Couldn't play “${track.name}”. ${reason.orEmpty()}".trim()
            }
        }
    }

    // Time

    private fun tick() {
        if (sleepsAt in 1..System.currentTimeMillis()) { sleep = Sleep.Off; pause() }
        if (switching?.isActive == true || !exo.isPlaying) return
        val now = exo.currentPosition / 1000.0
        val step = now - position
        position = now
        if (now > startedAt + 5) failures = 0
        if (abs(now - rememberedAt) > 5) rememberPosition()
        val total = heard ?: return
        if (step <= 0 || step >= 2) return // bigger steps are seeks
        heard = total + step
        val track = current ?: return
        if (total + step >= minOf(30.0, track.duration / 2)) { heard = null; library.counted(track) }
    }

    /** Moving on in the first seconds says something about taste. Doing it while the song still loads doesn't. */
    private fun noteSkip() {
        val track = current ?: return
        if (!isLoading && (heard ?: return) in 1.0..20.0) library.skipped(track)
    }

    private fun rememberPosition() {
        val track = current ?: return
        rememberedAt = position
        store.putString("resume", "${track.id} $position")
    }

    /** Where `track` was left, or 0 if something else played since or it was nearly over. */
    fun savedPosition(track: Track): Double {
        val saved = store.getString("resume")?.split(' ') ?: return 0.0
        val seconds = saved.getOrNull(1)?.toDoubleOrNull() ?: return 0.0
        return if (saved[0] == track.id && seconds < track.duration - 10) seconds else 0.0
    }

    private companion object { const val SCHEME = "hum" }
}
