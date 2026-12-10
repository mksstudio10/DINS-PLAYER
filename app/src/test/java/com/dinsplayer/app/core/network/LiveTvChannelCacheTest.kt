package com.dinsplayer.app.core.network

import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.features.player.ChannelItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LiveTvChannelCacheTest {

    @Before
    fun setUp() {
        LiveTvChannelCache.clear()
    }

    private fun sampleEntry(key: String, loadedAtMs: Long): LiveTvChannelCache.Entry {
        val ch = Channel(
            id = 1L,
            playlistId = 10L,
            name = "Test TV",
            url = "https://cdn.example.com/live.m3u8",
            groupTitle = "General",
        )
        val item = ChannelItem(
            id = "1",
            name = ch.name,
            groupTitle = ch.groupTitle,
            logoUrl = "",
            url = ch.url,
        )
        return LiveTvChannelCache.Entry(
            reloadKey = key,
            channels = listOf(ch),
            items = listOf(item),
            groups = listOf("Semua", "General"),
            loadedAtMs = loadedAtMs,
        )
    }

    @Test
    fun returnsEntryWithinTtlForMatchingKey() {
        val t0 = 1_000_000L
        LiveTvChannelCache.put(sampleEntry("1|M3U_URL|https://a.m3u", t0))

        val hit = LiveTvChannelCache.get("1|M3U_URL|https://a.m3u", nowMs = t0 + 60_000L)
        assertNotNull(hit)
        assertEquals(1, hit?.channels?.size)
        assertNull(LiveTvChannelCache.get("2|M3U_URL|https://b.m3u", nowMs = t0 + 60_000L))
    }

    @Test
    fun expiresAfterTtlAndClearsOnDemand() {
        val t0 = 1_000_000L
        val key = "1|M3U_URL|https://a.m3u"
        LiveTvChannelCache.put(sampleEntry(key, t0))

        // Past 8-minute TTL
        assertNull(LiveTvChannelCache.get(key, nowMs = t0 + LiveTvChannelCache.CACHE_TTL_MS + 1L))

        // Re-insert and clear manually
        LiveTvChannelCache.put(sampleEntry(key, t0))
        LiveTvChannelCache.clear()
        assertNull(LiveTvChannelCache.get(key, nowMs = t0 + 1_000L))
    }
}
