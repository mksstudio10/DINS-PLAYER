package com.dinsplayer.app.core.network

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttpClient base sharing a single ConnectionPool and Dispatcher thread pool across
 * parsers, Coil image loading, EPG sync, and Media3 playback so threads and sockets stay bounded.
 */
object SharedHttpClient {

    private val baseClient: OkHttpClient by lazy {
        FallbackDns.configure(
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        ).build()
    }

    /** Returns a builder inheriting the shared ConnectionPool, Dispatcher, and FallbackDns. */
    fun newBuilder(): OkHttpClient.Builder = baseClient.newBuilder()

    /** Drops idle keep-alive sockets under OS memory pressure. */
    fun evictIdleConnections() {
        runCatching { baseClient.connectionPool.evictAll() }
    }
}
