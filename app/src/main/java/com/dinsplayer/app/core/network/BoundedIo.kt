package com.dinsplayer.app.core.network

import okhttp3.ResponseBody
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

internal class PayloadTooLargeException(limit: Long) :
    IOException("Ukuran data melebihi batas ${limit / 1_000_000} MB")

/**
 * Throws once more than [limit] bytes have been read.
 *
 * `ResponseBody.contentLength()` is -1 for chunked and gzip responses, so a header check alone
 * never stops an oversized playlist. Counting the bytes actually read does.
 */
internal class LimitedInputStream(
    delegate: InputStream,
    private val limit: Long,
) : FilterInputStream(delegate) {

    private var count = 0L

    private fun account(read: Int): Int {
        if (read > 0) {
            count += read
            if (count > limit) throw PayloadTooLargeException(limit)
        }
        return read
    }

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) account(1)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = account(super.read(b, off, len))

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0) account(skipped.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        return skipped
    }

    override fun markSupported(): Boolean = false
}

internal object BoundedIo {
    const val MAX_PLAYLIST_BYTES = 50_000_000L

    /** Reads the whole body as UTF-8 text, failing instead of growing past [maxBytes]. */
    fun readText(body: ResponseBody, maxBytes: Long = MAX_PLAYLIST_BYTES): String {
        if (body.contentLength() > maxBytes) {
            throw PayloadTooLargeException(maxBytes)
        }
        val text = LimitedInputStream(body.byteStream(), maxBytes)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        return if (text.startsWith('\uFEFF')) text.substring(1) else text
    }
}
