package com.dinsplayer.app.core.player

import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.data.models.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DrmLicenseUtilsTest {

    private fun buildTestJwt(expEpochSec: Long): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"ES256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString("""{"sub":"ch-01","exp":$expEpochSec}""".toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig_placeholder_123"
    }

    @Test
    fun parsesKodiLicenseKeyWithJwtAndPipeHeaders() {
        val jwt = buildTestJwt(expEpochSec = 2_000_000_000L)
        val raw = "https://drm.example.com/widevine?Authorization=$jwt" +
            "|Content-Type=application/octet-stream&User-Agent=CustomPlayer/2.5.1&Referer=https://portal.example.com/"

        val parsed = DrmLicenseUtils.parseKodiLicenseKey(raw)

        assertEquals("https://drm.example.com/widevine?Authorization=$jwt", parsed.uri)
        assertEquals(
            mapOf(
                "Content-Type" to "application/octet-stream",
                "User-Agent" to "CustomPlayer/2.5.1",
                "Referer" to "https://portal.example.com/",
            ),
            parsed.headers,
        )
    }

    @Test
    fun parsesFourPartKodiLicenseKeyAndPreservesPlusOnUrlDecode() {
        val raw = "https://lic.example.com/wv|referer=https%3A%2F%2Fexample.com%2F&user-agent=My%20Agent+1|R{SSM}|"

        val parsed = DrmLicenseUtils.parseKodiLicenseKey(raw)

        assertEquals("https://lic.example.com/wv", parsed.uri)
        assertEquals("https://example.com/", parsed.headers["Referer"])
        assertEquals("My Agent+1", parsed.headers["User-Agent"])
        assertEquals(2, parsed.headers.size)
    }

    @Test
    fun leavesInlineClearKeyDataUriAndPlainHttpUntouched() {
        val plainHttp = DrmLicenseUtils.parseKodiLicenseKey("https://lic.example.com/widevine?token=abc")
        assertEquals("https://lic.example.com/widevine?token=abc", plainHttp.uri)
        assertTrue(plainHttp.headers.isEmpty())

        val clearKeyHex = DrmLicenseUtils.parseKodiLicenseKey("00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100")
        assertEquals("00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100", clearKeyHex.uri)
        assertTrue(clearKeyHex.headers.isEmpty())

        val dataUri = DrmLicenseUtils.parseKodiLicenseKey("data:application/json;base64,e30=")
        assertEquals("data:application/json;base64,e30=", dataUri.uri)
        assertTrue(dataUri.headers.isEmpty())
    }

    @Test
    fun mergeHeadersCaseInsensitiveReplacesExistingKeysWithoutDuplicates() {
        val base = mapOf(
            "User-Agent" to "BaseAgent/1.0",
            "Origin" to "https://base.example.com",
            "X-Custom" to "one",
        )
        val overrides = mapOf(
            "user-agent" to "LicenseAgent/2.0",
            "Referer" to "https://lic.example.com/",
        )

        val merged = DrmLicenseUtils.mergeHeadersCaseInsensitive(base, overrides)

        assertFalse(merged.containsKey("User-Agent"))
        assertEquals("LicenseAgent/2.0", merged["user-agent"])
        assertEquals("https://base.example.com", merged["Origin"])
        assertEquals("one", merged["X-Custom"])
        assertEquals("https://lic.example.com/", merged["Referer"])
    }

    @Test
    fun detectsExpiredAndValidJwtAndAkamaiTokens() {
        val expiredJwt = buildTestJwt(expEpochSec = 1000L)
        val nearExpiryJwt = buildTestJwt(expEpochSec = 2010L)
        val validJwt = buildTestJwt(expEpochSec = 2600L)

        assertTrue(
            DrmLicenseUtils.isTokenExpired(
                "https://drm.example.com/widevine?Authorization=$expiredJwt|Content-Type=application/octet-stream",
                nowEpochSec = 2000L,
                leewaySec = 30L,
            )
        )
        assertTrue(
            DrmLicenseUtils.isTokenExpired(
                "https://drm.example.com/widevine?Authorization=$nearExpiryJwt",
                nowEpochSec = 2000L,
                leewaySec = 30L,
            )
        )
        assertFalse(
            DrmLicenseUtils.isTokenExpired(
                "https://drm.example.com/widevine?Authorization=$validJwt|User-Agent=Test",
                nowEpochSec = 2000L,
                leewaySec = 30L,
            )
        )

        assertTrue(
            DrmLicenseUtils.isTokenExpired(
                "https://cdn.example.com/live.m3u8?hdntl=exp=1999~acl=/*",
                nowEpochSec = 2000L,
                leewaySec = 30L,
            )
        )
        assertFalse(
            DrmLicenseUtils.isTokenExpired(
                "https://cdn.example.com/live.m3u8?hdntl=exp=2600~acl=/*",
                nowEpochSec = 2000L,
                leewaySec = 30L,
            )
        )
        assertFalse(DrmLicenseUtils.isTokenExpired("not-a-valid-token-url", nowEpochSec = 2000L))
        assertFalse(DrmLicenseUtils.isTokenExpired(null, nowEpochSec = 2000L))
    }

    @Test
    fun findMatchingChannelUsesTvgIdNameThenNormalizedUrl() {
        val channels = listOf(
            Channel(
                id = 1L,
                playlistId = 10L,
                name = "Channel One HD",
                url = "https://cdn.example.com/ch1/index.mpd?token=fresh1",
                tvgId = "ch-001",
                streamSources = listOf(StreamSource(url = "https://cdn.example.com/ch1/index.mpd?token=fresh1")),
            ),
            Channel(
                id = 2L,
                playlistId = 10L,
                name = "Channel Two",
                url = "https://cdn.example.com/ch2/index.mpd?token=fresh2",
                tvgId = "dup-id",
            ),
            Channel(
                id = 3L,
                playlistId = 10L,
                name = "Channel Three",
                url = "https://cdn.example.com/ch3/index.mpd?token=fresh3",
                tvgId = "dup-id",
            ),
        )

        // Exact tvgId + name
        assertEquals(
            1L,
            DrmLicenseUtils.findMatchingChannel(channels, "Channel One HD", "ch-001", "")?.id,
        )
        // Unique tvgId even when name changed slightly
        assertEquals(
            1L,
            DrmLicenseUtils.findMatchingChannel(channels, "Channel 1", "ch-001", "")?.id,
        )
        // Ambiguous tvgId disambiguated by name
        assertEquals(
            3L,
            DrmLicenseUtils.findMatchingChannel(channels, "Channel Three", "dup-id", "")?.id,
        )
        // Normalized URL fallback when neither name nor tvgId matches
        assertEquals(
            1L,
            DrmLicenseUtils.findMatchingChannel(
                channels,
                "Other Title",
                "other-id",
                "https://cdn.example.com/ch1/index.mpd?token=expired_old",
            )?.id,
        )
        assertNull(
            DrmLicenseUtils.findMatchingChannel(channels, "Missing", "missing", "https://cdn.example.com/none.mpd")
        )
    }
}
