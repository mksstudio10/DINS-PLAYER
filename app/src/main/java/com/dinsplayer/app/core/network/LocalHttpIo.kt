package com.dinsplayer.app.core.network

import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface

/** Request line plus the headers the local web forms care about. */
internal class HttpRequestHead(
    val method: String,
    val path: String,
    val contentLength: Int,
    val sessionToken: String? = null,
)

/**
 * Byte-accurate request reading and LAN helpers for the embedded web servers.
 *
 * `Content-Length` counts bytes. The servers used to read the body through a `BufferedReader`
 * into a `CharArray(contentLength)`, so any multi-byte UTF-8 character (accents, Arabic, emoji)
 * left the loop waiting for characters that never came until the socket timed out.
 */
internal object LocalHttpIo {
    private const val MAX_HEADER_BYTES = 16 * 1024

    /** Returns null when the client closed the connection before sending a request line. */
    fun readHead(input: InputStream): HttpRequestHead? {
        val requestLine = readLine(input, MAX_HEADER_BYTES) ?: return null
        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0)?.uppercase() ?: "GET"
        val path = parts.getOrNull(1) ?: "/"

        var contentLength = 0
        var sessionToken: String? = null
        var headerBytes = requestLine.length + 2
        while (true) {
            // Keep >= 2 bytes of room for the terminating blank CRLF even at exact MAX_HEADER_BYTES.
            val remaining = (MAX_HEADER_BYTES + 2 - headerBytes).coerceAtLeast(2)
            val header = readLine(input, remaining) ?: break
            if (header.isEmpty()) break
            headerBytes += header.length + 2
            if (headerBytes > MAX_HEADER_BYTES + 2) throw IOException("Header terlalu besar")
            when {
                header.startsWith("Content-Length:", ignoreCase = true) -> {
                    contentLength = header.substringAfter(":").trim().toIntOrNull() ?: 0
                }
                header.startsWith("X-Session-Token:", ignoreCase = true) -> {
                    sessionToken = header.substringAfter(":").trim()
                }
            }
        }
        return HttpRequestHead(method, path, contentLength, sessionToken)
    }

    /** Reads exactly [contentLength] bytes and decodes them once as UTF-8. */
    fun readBody(input: InputStream, contentLength: Int): String {
        val bytes = ByteArray(contentLength)
        var total = 0
        while (total < contentLength) {
            val read = input.read(bytes, total, contentLength - total)
            if (read == -1) break
            total += read
        }
        return String(bytes, 0, total, Charsets.UTF_8)
    }

    fun isRfc1918PrivateIpv4(ip: String): Boolean {
        if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
        if (!ip.startsWith("172.")) return false
        val secondOctet = ip.removePrefix("172.").substringBefore('.').toIntOrNull() ?: return false
        return secondOctet in 16..31
    }

    /** Picks the most likely LAN IPv4 address for the local HTTP server QR code. */
    fun findLocalIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        val priority = when {
                            name.startsWith("wlan") || name.startsWith("eth") -> 1
                            isRfc1918PrivateIpv4(ip) -> 2
                            else -> 3
                        }
                        candidates.add(priority to ip)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            null
        }
    }

    private fun readLine(input: InputStream, maxBytes: Int): String? {
        if (maxBytes <= 0) throw IOException("Header terlalu besar")
        val buffer = java.io.ByteArrayOutputStream(128)
        var rawBytes = 0
        while (true) {
            val b = input.read()
            if (b == -1) return if (rawBytes == 0) null else buffer.toString(Charsets.ISO_8859_1.name())
            rawBytes++
            if (rawBytes > maxBytes) throw IOException("Header terlalu besar")
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                buffer.write(b)
            }
        }
        return buffer.toString(Charsets.ISO_8859_1.name())
    }
}
