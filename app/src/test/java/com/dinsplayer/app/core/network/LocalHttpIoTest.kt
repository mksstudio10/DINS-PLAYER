package com.dinsplayer.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class LocalHttpIoTest {

    @Test
    fun readsMultiByteUtf8BodyMatchingByteContentLength() {
        val json = """{"name":"TV Arab العربية 🔥","url":"https://example.com/live.m3u8"}"""
        val bodyBytes = json.toByteArray(Charsets.UTF_8)
        assertTrue(bodyBytes.size > json.length)

        val request = buildString {
            append("POST /api/playlist HTTP/1.1\r\n")
            append("Host: 192.168.1.10:8080\r\n")
            append("X-Session-Token: tok123abc\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1) + bodyBytes

        ByteArrayInputStream(request).use { input ->
            val head = LocalHttpIo.readHead(input)
            assertNotNull(head)
            assertEquals("POST", head!!.method)
            assertEquals("/api/playlist", head.path)
            assertEquals(bodyBytes.size, head.contentLength)
            assertEquals("tok123abc", head.sessionToken)

            val parsedBody = LocalHttpIo.readBody(input, head.contentLength)
            assertEquals(json, parsedBody)
        }
    }

    @Test
    fun privateIpv4CheckFollowsRfc1918Ranges() {
        assertTrue(LocalHttpIo.isRfc1918PrivateIpv4("192.168.0.15"))
        assertTrue(LocalHttpIo.isRfc1918PrivateIpv4("10.0.2.15"))
        assertTrue(LocalHttpIo.isRfc1918PrivateIpv4("172.16.0.1"))
        assertTrue(LocalHttpIo.isRfc1918PrivateIpv4("172.31.255.254"))

        assertFalse(LocalHttpIo.isRfc1918PrivateIpv4("172.15.0.1"))
        assertFalse(LocalHttpIo.isRfc1918PrivateIpv4("172.32.0.1"))
        assertFalse(LocalHttpIo.isRfc1918PrivateIpv4("8.8.8.8"))
    }
}
