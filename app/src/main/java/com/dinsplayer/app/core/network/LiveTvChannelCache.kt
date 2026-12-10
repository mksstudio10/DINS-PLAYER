package com.dinsplayer.app.core.network

import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.features.player.ChannelItem

/**
 * In-memory cache of the latest active Live TV playlist snapshot so switching tabs back to
 * Live TV avoids re-downloading and re-parsing the same M3U/Xtream feed within a short window.
 * Kept strictly to a single entry and capped at 8 minutes (below 10-minute short-lived JWTs).
 */
object LiveTvChannelCache {

    internal const val CACHE_TTL_MS = 8 * 60_000L

    data class Entry(
        val reloadKey: String,
        val channels: List<Channel>,
        val items: List<ChannelItem>,
        val groups: List<String>,
        val loadedAtMs: Long,
    )

    private var cached: Entry? = null

    @Synchronized
    fun get(
        reloadKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Entry? {
        if (reloadKey.isBlank()) return null
        val entry = cached ?: return null
        if (entry.reloadKey != reloadKey) return null
        if (nowMs - entry.loadedAtMs > CACHE_TTL_MS) {
            cached = null
            return null
        }
        return entry
    }

    @Synchronized
    fun put(entry: Entry) {
        if (entry.reloadKey.isBlank() || entry.channels.isEmpty()) return
        cached = entry
    }

    @Synchronized
    fun clear() {
        cached = null
    }
}
