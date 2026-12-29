package io.github.imafdi.hum

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/** Loads a song piece by piece. YouTube often answers 403 when asked for all of it at once. */
@androidx.annotation.OptIn(UnstableApi::class)
class Pieces(private val http: HttpDataSource) : DataSource {
    /** What was asked for, or null if it's loaded in one go because its size isn't known. */
    private var whole: DataSpec? = null
    private var at = 0L
    private var end = 0L

    override fun open(spec: DataSpec): Long {
        at = spec.position
        end = if (spec.length != C.LENGTH_UNSET.toLong()) at + spec.length else spec.uri.getQueryParameter("clen")?.toLongOrNull() ?: 0
        whole = spec.takeIf { at < end } ?: return http.open(spec)
        openPiece(spec)
        return end - at
    }

    private fun openPiece(spec: DataSpec) { http.open(spec.buildUpon().setPosition(at).setLength(minOf(SIZE, end - at)).build()) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val spec = whole ?: return http.read(buffer, offset, length)
        if (length == 0) return 0
        if (at >= end) return C.RESULT_END_OF_INPUT
        var count = http.read(buffer, offset, length)
        if (count == C.RESULT_END_OF_INPUT) {
            http.close()
            openPiece(spec)
            count = http.read(buffer, offset, length)
        }
        if (count > 0) at += count
        return count
    }

    override fun close() = http.close()
    override fun getUri() = http.uri
    override fun getResponseHeaders() = http.responseHeaders
    override fun addTransferListener(listener: TransferListener) = http.addTransferListener(listener)

    private companion object { const val SIZE = 512 * 1024L }
}
