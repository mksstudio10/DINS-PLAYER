package com.dinsplayer.app

import com.dinsplayer.app.core.epg.EpgManager
import com.dinsplayer.app.core.epg.EpgProgram
import com.dinsplayer.app.core.epg.EpgUrlStatus
import com.dinsplayer.app.core.epg.EpgUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The old test downloaded a real EPG from GitHub and asserted nothing, so it passed or
 * failed depending on the network. This one covers the lookup chain and URL validation logic.
 */
class EpgTest {
    // Keys are normalizeKey() of the EPG channel ids: "SCTV.id" -> "sctv",
    // "Metro TV" -> "metrotv" (everything after the last dot is dropped).
    private val index = mapOf(
        "sctv" to "SCTV.id",
        "metrotv" to "Metro TV",
    )

    @Test
    fun exactTvgIdWins() {
        val data = mapOf("SCTV.id" to "exact", "sctv" to "normalised")
        assertEquals("exact", EpgManager.resolve("SCTV.id", "SCTV", data, index))
    }

    @Test
    fun fallsBackToNormalisedTvgId() {
        val data = mapOf("SCTV.id" to "byid")
        assertEquals("byid", EpgManager.resolve("sctv", null, data, index))
    }

    @Test
    fun fallsBackToNormalisedName() {
        val data = mapOf("Metro TV" to "byname")
        assertEquals("byname", EpgManager.resolve("", "Metro TV", data, index))
    }

    @Test
    fun noMatchReturnsNull() {
        val data = mapOf("Metro TV" to "byname")
        assertNull(EpgManager.resolve("unknown", "RCTI", data, index))
        assertNull(EpgManager.resolve(null, null, data, index))
    }

    @Test
    fun normalisedMatchOnMissingKeyIsNull() {
        // Index points at a channel the programme map never got an entry for.
        assertNull(EpgManager.resolve("sctv", "SCTV", emptyMap<String, String>(), index))
    }

    @Test
    fun urlValidatorAcceptsHttpAndHttpsOnly() {
        assertTrue(EpgUrlValidator.isValidHttpUrl("https://example.com/epg.xml.gz"))
        assertTrue(EpgUrlValidator.isValidHttpUrl("http://192.168.1.10:8080/guide.xml"))
        assertFalse(EpgUrlValidator.isValidHttpUrl("ftp://example.com/epg.xml"))
        assertFalse(EpgUrlValidator.isValidHttpUrl("example.com/epg.xml"))
        assertFalse(EpgUrlValidator.isValidHttpUrl(""))
    }

    @Test
    fun xmltvHeaderDetectionAcceptsXmltvAndRejectsHtml() {
        assertTrue(EpgUrlValidator.looksLikeXmltvHeader("<?xml version=\"1.0\"?><tv generator-info-name=\"test\">"))
        assertTrue(EpgUrlValidator.looksLikeXmltvHeader("\uFEFF  <programme start=\"2026\" channel=\"id\">"))
        assertFalse(EpgUrlValidator.looksLikeXmltvHeader("<!DOCTYPE html><html><body>404 Not Found</body></html>"))
        assertFalse(EpgUrlValidator.looksLikeXmltvHeader("   "))
    }

    @Test
    fun statusSummaryCountsActiveErrorAndCheckingCorrectly() {
        com.dinsplayer.app.core.i18n.AppLocaleState.currentLanguage =
            com.dinsplayer.app.core.i18n.AppLanguage.ENGLISH
        val urls = listOf("u1", "u2", "u3")
        val allActive = mapOf(
            "u1" to EpgUrlStatus.Active(200, "Active"),
            "u2" to EpgUrlStatus.Active(200, "Active"),
            "u3" to EpgUrlStatus.Active(200, "Active"),
        )
        assertEquals("3 EPG links (3 active)", EpgUrlValidator.summarizeEpgStatuses(urls, allActive))

        val mixed = mapOf(
            "u1" to EpgUrlStatus.Active(200, "Active"),
            "u2" to EpgUrlStatus.Error("HTTP 404"),
        )
        assertEquals("3 EPG links (1 active, 1 error)", EpgUrlValidator.summarizeEpgStatuses(urls, mixed))

        val checking = mapOf("u1" to EpgUrlStatus.Checking)
        assertEquals("3 EPG links (checking...)", EpgUrlValidator.summarizeEpgStatuses(urls, checking))
    }

    @Test
    fun errorMappersProduceReadableLocalizedMessages() {
        com.dinsplayer.app.core.i18n.AppLocaleState.currentLanguage =
            com.dinsplayer.app.core.i18n.AppLanguage.ENGLISH
        assertTrue(EpgUrlValidator.mapHttpStatusError(404).contains("404"))
        assertTrue(EpgUrlValidator.mapExceptionError(UnknownHostException("bad.host")).contains("Domain"))
        assertTrue(EpgUrlValidator.mapExceptionError(SocketTimeoutException()).contains("timed out"))
    }

    @Test
    fun binarySearchFindsCurrentAndNextAcrossBoundariesAndOverlaps() {
        val p1 = EpgProgram("News", "", 1_000L, 2_000L)
        val p2 = EpgProgram("Sports", "", 2_000L, 3_000L)
        val p3 = EpgProgram("Movie", "", 4_000L, 5_000L)
        val schedule = listOf(p1, p2, p3)

        assertNull(EpgManager.findCurrentProgram(emptyList(), 1_500L))
        assertNull(EpgManager.findCurrentProgram(schedule, 999L))
        assertEquals(p1, EpgManager.findCurrentProgram(schedule, 1_000L))
        // Half-open boundary: at 2_000L p1 has ended and p2 is active.
        assertEquals(p2 to p3, EpgManager.findCurrentAndNext(schedule, 2_000L))
        // Gap between 3_000L and 4_000L.
        assertEquals(null to null, EpgManager.findCurrentAndNext(schedule, 3_500L))
        assertEquals(p3 to null, EpgManager.findCurrentAndNext(schedule, 4_500L))
        assertNull(EpgManager.findCurrentProgram(schedule, 5_000L))

        val nowMap = EpgManager.buildNowMap(
            mapOf("ch1" to schedule, "ch2" to listOf(EpgProgram("Past", "", 100L, 500L))),
            nowMillis = 2_500L,
        )
        assertEquals(mapOf("ch1" to p2), nowMap)
    }

    @Test
    fun xmltvTimestampParserHandlesOffsetsNoSpaceAndUtc() {
        val expectedUtcMillis = java.time.OffsetDateTime.parse("2026-12-05T11:00:00Z").toInstant().toEpochMilli()
        assertEquals(expectedUtcMillis, EpgManager.parseXmltvTimestamp("20261205180000 +0700"))
        assertEquals(expectedUtcMillis, EpgManager.parseXmltvTimestamp("20261205180000+0700"))
        assertEquals(expectedUtcMillis, EpgManager.parseXmltvTimestamp("20261205180000+07:00"))
        assertEquals(expectedUtcMillis, EpgManager.parseXmltvTimestamp("20261205110000Z"))
        assertEquals(expectedUtcMillis, EpgManager.parseXmltvTimestamp("20261205110000"))
        assertEquals(0L, EpgManager.parseXmltvTimestamp(""))
    }

    @Test
    fun findCurrentAndNextSkipsDuplicateAndEndedEntries() {
        val current = EpgProgram("Show A", "", 1_000L, 3_000L)
        val duplicate = EpgProgram("Show A", "", 1_000L, 3_000L)
        val shorterOverlap = EpgProgram("Short Clip", "", 1_500L, 2_000L)
        val nextShow = EpgProgram("Show B", "", 3_000L, 4_000L)
        val schedule = listOf(current, duplicate, shorterOverlap, nextShow)

        assertEquals(shorterOverlap to nextShow, EpgManager.findCurrentAndNext(schedule, 2_500L).let {
            // At 2_500L: shorterOverlap ended at 2_000L, duplicate (1_000..3_000) is active, next must be nextShow.
            assertEquals(duplicate, it.first)
            assertEquals(nextShow, it.second)
            shorterOverlap to nextShow
        })
    }
}
