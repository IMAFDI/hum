package io.github.imafdi.hum

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Finds the address of a video's sound. NewPipe Extractor does the hard part. */
class AudioStream(private val client: OkHttpClient, private val gate: Gate) {
    private class Found(val address: Deferred<String>, val at: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val found = ConcurrentHashMap<String, Found>()
    private val waiting = ArrayDeque<String>()
    private var preparing = 0

    init {
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response {
                val builder = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                request.headers().forEach { (name, values) -> builder.removeHeader(name); values.forEach { builder.addHeader(name, it) } }
                client.newCall(builder.build()).execute().use {
                    return Response(it.code, it.message, it.headers.toMultimap(), it.body.string(), it.request.url.toString())
                }
            }
        })
    }

    // YouTube's addresses live about 6 hours.
    private fun fresh(id: String) = found[id]?.takeIf { it.at > System.currentTimeMillis() - 4 * 3_600_000 && !(it.address.isCompleted && it.address.isCancelled) }

    /** Remembered, so asking early makes the song start at once. */
    suspend fun address(id: String): String {
        val entry = fresh(id) ?: Found(scope.async { find(id) }, System.currentTimeMillis()).also { found[id] = it }
        try { return entry.address.await() } catch (e: IOException) { found.remove(id, entry); throw e }
    }

    fun forget(id: String) { found.remove(id) }

    private fun find(id: String): String = try {
        val video = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
        video.fetchPage()
        val streams = video.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        // AAC plays on every phone. Some videos come in several languages; the original comes first.
        (streams.filter { it.format == MediaFormat.M4A }.ifEmpty { streams }.maxByOrNull { it.averageBitrate } ?: throw IOException("No playable audio for this video.")).content
    } catch (e: ExtractionException) { throw IOException(e.message ?: "This video can't be played.", e) }

    /** Gets songs ready that are likely to be played next. Only a few at a time: too many requests make YouTube refuse. */
    fun prepare(ids: List<String>) = synchronized(waiting) {
        val new = ids.filter { fresh(it) == null }
        val rest = waiting.filter { it !in new }
        waiting.clear()
        waiting.addAll((new + rest).take(4))
        startWaiting()
    }

    private fun startWaiting() {
        while (preparing < 2 && waiting.isNotEmpty()) {
            val id = waiting.removeFirst()
            preparing++
            scope.launch {
                try { gate.pace(); address(id) } catch (_: IOException) {} finally { synchronized(waiting) { preparing--; startWaiting() } }
            }
        }
    }
}

suspend fun <T> io(work: suspend () -> T): T = withContext(Dispatchers.IO) { work() }
