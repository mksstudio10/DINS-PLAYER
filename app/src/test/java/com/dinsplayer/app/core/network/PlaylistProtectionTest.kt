package com.dinsplayer.app.core.network

import com.dinsplayer.app.data.models.Playlist
import com.dinsplayer.app.data.models.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistProtectionTest {

    @Test
    fun nonPremiumFetchChainNeverIncludesPremiumAgent() {
        val leakedPremium = UserAgents.premiumAgent()
        val chain = UserAgents.nonPremiumFetchChain(
            preferred = leakedPremium,
            legacy = listOf("TiviMate", leakedPremium, "VLC/3.0"),
        )
        assertTrue(chain.none { UserAgents.isPremium(it) })
        assertTrue(chain.contains(UserAgents.GLOBAL_1))
        assertTrue(chain.contains(UserAgents.GLOBAL_2))
        assertTrue(chain.contains("TiviMate"))
    }

    @Test
    fun playlistKeysNormalizeUrlsAndIgnoreLocalFiles() {
        assertEquals(
            "m3u:https://example.com/list.m3u",
            PlaylistProtection.m3uSourceKey("  HTTPS://Example.COM/list.m3u/ "),
        )
        assertEquals(
            "xtream:https://panel.test|alice",
            PlaylistProtection.xtreamSourceKey("https://Panel.Test///", " alice "),
        )

        val localFile = Playlist(
            id = 1L,
            name = "Local",
            type = PlaylistType.M3U_FILE,
            source = "/data/user/0/test/list.m3u",
        )
        assertNull(PlaylistProtection.playlistKey(localFile))

        val rawM3u = Playlist(
            id = 2L,
            name = "Raw",
            type = PlaylistType.M3U_URL,
            source = "#EXTM3U\n#EXTINF:-1,CH1\nhttps://a/b.m3u8",
        )
        assertNull(PlaylistProtection.playlistKey(rawM3u))

        val remoteM3u = Playlist(
            id = 3L,
            name = "VIP",
            type = PlaylistType.M3U_URL,
            source = "https://vip.example.com/sub.m3u/",
        )
        assertEquals("m3u:https://vip.example.com/sub.m3u", PlaylistProtection.playlistKey(remoteM3u))
    }

    @Test
    fun markAndUnmarkToggleProtectionState() {
        val url = "https://locked.example.com/channels.m3u"
        val key = PlaylistProtection.m3uSourceKey(url)

        PlaylistProtection.unmarkProtectedKey(null, key)
        assertFalse(PlaylistProtection.isProtectedM3uUrl(url))

        PlaylistProtection.markProtectedKey(null, key)
        assertTrue(PlaylistProtection.isProtectedM3uUrl(url))

        PlaylistProtection.unmarkProtectedKey(null, key)
        assertFalse(PlaylistProtection.isProtectedM3uUrl(url))
    }

    @Test
    fun protectedMessagesNeverRevealTriggerMechanism() {
        val messages = listOf(
            PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE,
            PlaylistProtection.VERIFIED_M3U_PROTECTED_MESSAGE,
            PlaylistProtection.VERIFIED_XTREAM_PROTECTED_MESSAGE,
        )
        val forbiddenTerms = listOf("user-agent", "user agent", "useragent", "header", "\uD83D\uDD12")
        for (msg in messages) {
            val lower = msg.lowercase()
            for (term in forbiddenTerms) {
                assertFalse("Protected message should not contain '$term': $msg", lower.contains(term))
            }
        }
    }
}
