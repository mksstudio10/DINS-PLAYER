package com.dinsplayer.app.core.network

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.datastore.preferences.core.edit
import com.dinsplayer.app.data.KEY_PROTECTED_PLAYLIST_KEYS
import com.dinsplayer.app.data.models.Playlist
import com.dinsplayer.app.data.models.PlaylistType
import com.dinsplayer.app.data.settingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object PlaylistProtection {

    private const val TAG = "PlaylistProtection"
    private const val MAX_PLAYLIST_BYTES = 50_000_000L
    private const val MAX_HTML_PEEK_BYTES = 524_288L
    private val HTML_PEEK_STEPS = longArrayOf(4_096L, 16_384L, 65_536L, 131_072L, 262_144L, MAX_HTML_PEEK_BYTES)

    const val BLOCKED_DOWNLOAD_MESSAGE =
        "Playlist terproteksi (VVIP/Premium). Isi playlist dilindungi dan tidak dapat diunduh atau disimpan ke perangkat."

    const val VERIFIED_M3U_PROTECTED_MESSAGE =
        "Playlist VVIP/Premium terverifikasi dan siap digunakan. Isi playlist dilindungi sehingga tidak dapat diunduh atau disimpan."

    const val VERIFIED_XTREAM_PROTECTED_MESSAGE =
        "Akun Xtream VVIP/Premium aktif dan siap digunakan. Isi playlist dilindungi sehingga tidak dapat diunduh atau disimpan."

    data class M3uProbeResult(
        val ok: Boolean,
        val isPremiumOnly: Boolean,
        val message: String,
    )

    data class XtreamProbeResult(
        val ok: Boolean,
        val isPremiumOnly: Boolean,
        val message: String,
    )

    sealed class SafeDownloadResult {
        data class Allowed(val content: String) : SafeDownloadResult()
        data object BlockedPremiumOnly : SafeDownloadResult()
        data class Failed(val reason: String) : SafeDownloadResult()
    }

    private val _protectedKeys = MutableStateFlow<Set<String>>(emptySet())
    val protectedKeys: StateFlow<Set<String>> = _protectedKeys.asStateFlow()

    // Prevents preloadAsync's initial DataStore merge from resurrecting a key unmarked mid-boot.
    private val pendingUnmarks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistMutex = Mutex()

    private val probeClient: OkHttpClient by lazy {
        FallbackDns.configure(
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
        ).build()
    }

    private val downloadClient: OkHttpClient by lazy {
        FallbackDns.configure(
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .callTimeout(150, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
        ).build()
    }

    fun m3uSourceKey(url: String): String =
        "m3u:${url.trim().trimEnd('/').lowercase()}"

    fun xtreamSourceKey(serverUrl: String, username: String): String =
        "xtream:${serverUrl.trim().trimEnd('/').lowercase()}|${username.trim()}"

    fun playlistKey(playlist: Playlist): String? = when (playlist.type) {
        PlaylistType.XTREAM -> {
            val server = playlist.serverUrl.trim()
            val user = playlist.username.trim()
            if (server.isNotBlank() && user.isNotBlank()) xtreamSourceKey(server, user) else null
        }
        PlaylistType.M3U_URL -> {
            val src = playlist.source.trim()
            if (src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true)) {
                m3uSourceKey(src)
            } else null
        }
        PlaylistType.M3U_FILE -> null
    }

    fun isProtectedKey(key: String?): Boolean = key != null && key in _protectedKeys.value

    fun isProtected(playlist: Playlist): Boolean = isProtectedKey(playlistKey(playlist))

    fun isProtectedM3uUrl(url: String): Boolean {
        val trimmed = url.trim()
        return (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) &&
            isProtectedKey(m3uSourceKey(trimmed))
    }

    fun isProtectedXtream(serverUrl: String, username: String): Boolean =
        serverUrl.isNotBlank() && username.isNotBlank() &&
            isProtectedKey(xtreamSourceKey(serverUrl, username))

    fun preloadAsync(context: Context) {
        val appCtx = context.applicationContext
        ioScope.launch {
            runCatching {
                persistMutex.withLock {
                    val saved = appCtx.settingsDataStore.data.first()[KEY_PROTECTED_PLAYLIST_KEYS] ?: emptySet()
                    val filteredSaved = saved - pendingUnmarks
                    pendingUnmarks.clear()
                    if (filteredSaved.isNotEmpty()) {
                        _protectedKeys.update { it + filteredSaved }
                    }
                    val merged = _protectedKeys.value
                    if (merged != saved) {
                        appCtx.settingsDataStore.edit { prefs ->
                            prefs[KEY_PROTECTED_PLAYLIST_KEYS] = merged
                        }
                    }
                }
            }.onFailure {
                Log.w(TAG, "preloadAsync failed: ${it.message}")
            }
        }
    }

    fun markProtectedKey(context: Context?, key: String) {
        pendingUnmarks.remove(key)
        var changed = false
        _protectedKeys.update { current ->
            if (key in current) current else {
                changed = true
                current + key
            }
        }
        if (changed) persistKeys(context)
    }

    fun unmarkProtectedKey(context: Context?, key: String) {
        pendingUnmarks.add(key)
        var changed = false
        _protectedKeys.update { current ->
            if (key !in current) current else {
                changed = true
                current - key
            }
        }
        if (changed) persistKeys(context)
    }

    fun markProtected(context: Context?, playlist: Playlist) {
        playlistKey(playlist)?.let { markProtectedKey(context, it) }
    }

    fun unmarkProtected(context: Context?, playlist: Playlist) {
        playlistKey(playlist)?.let { unmarkProtectedKey(context, it) }
    }

    private fun persistKeys(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        ioScope.launch {
            runCatching {
                persistMutex.withLock {
                    appCtx.settingsDataStore.edit { prefs ->
                        prefs[KEY_PROTECTED_PLAYLIST_KEYS] = _protectedKeys.value
                    }
                }
            }.onFailure {
                Log.w(TAG, "persistKeys failed: ${it.message}")
            }
        }
    }

    private fun peekPlaylistHead(source: okio.BufferedSource): String {
        var lastSnapshot = ""
        for ((idx, targetBytes) in HTML_PEEK_STEPS.withIndex()) {
            val hasMore = source.request(targetBytes)
            lastSnapshot = source.buffer.snapshot().utf8()
            val kind = WebPlaylistExtractor.classifyPeek(lastSnapshot)
            if (kind != WebPlaylistExtractor.PeekKind.HTML_NEED_MORE) {
                if (kind == WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U && hasMore) {
                    val m3uStart = WebPlaylistExtractor.findM3uStart(lastSnapshot)
                    if (m3uStart >= 0 && lastSnapshot.length - m3uStart < 512) {
                        source.request(minOf(source.buffer.size + 4_096L, MAX_HTML_PEEK_BYTES + 8_192L))
                        return source.buffer.snapshot().utf8()
                    }
                }
                return lastSnapshot
            }
            if (!hasMore) {
                return lastSnapshot
            }
            // Pull one extra slice if #EXTM3U landed right on the final buffer boundary.
            if (idx == HTML_PEEK_STEPS.lastIndex &&
                lastSnapshot.takeLast(256).contains("#EXTM3U", ignoreCase = true)
            ) {
                source.request(minOf(source.buffer.size + 4_096L, MAX_HTML_PEEK_BYTES + 8_192L))
                return source.buffer.snapshot().utf8()
            }
        }
        return lastSnapshot
    }

    private fun executePeekM3u(url: String, ua: String): Result<String> = runCatching {
        val reqBuilder = Request.Builder().url(url)
        if (ua.isNotBlank() && ua != "EMPTY_UA") {
            reqBuilder.header("User-Agent", ua)
        }
        probeClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: Server menolak request")
            }
            val source = response.body?.source() ?: throw IOException("Body kosong")
            peekPlaylistHead(source)
        }
    }

    fun probeM3uUrl(
        url: String,
        preferredUa: String?,
        context: Context? = null,
    ): M3uProbeResult {
        val cleanUrl = url.trim()
        val key = m3uSourceKey(cleanUrl)
        var lastError = "Gagal terhubung"
        var nonM3uSnippet: String? = null

        val nonPremiumUas = UserAgents.nonPremiumFetchChain(preferredUa, M3uParser.legacyAgents)
        for (ua in nonPremiumUas) {
            val res = executePeekM3u(cleanUrl, ua)
            res.onSuccess { peek ->
                val kind = WebPlaylistExtractor.classifyPeek(peek)
                val trimmed = peek.removePrefix("\uFEFF").trimStart()
                when (kind) {
                    WebPlaylistExtractor.PeekKind.M3U,
                    WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U -> {
                        unmarkProtectedKey(context, key)
                        val snippet = WebPlaylistExtractor.extractSnippet(peek, 150)
                        return M3uProbeResult(
                            ok = true,
                            isPremiumOnly = false,
                            message = "Format M3U valid, siap digunakan\n\nSnippet:\n$snippet...",
                        )
                    }
                    WebPlaylistExtractor.PeekKind.URL_LIST -> {
                        unmarkProtectedKey(context, key)
                        return M3uProbeResult(
                            ok = true,
                            isPremiumOnly = false,
                            message = "Format daftar URL valid",
                        )
                    }
                    WebPlaylistExtractor.PeekKind.HTML_NEED_MORE,
                    WebPlaylistExtractor.PeekKind.NOT_PLAYLIST -> {
                        nonM3uSnippet = trimmed.take(100)
                    }
                }
            }.onFailure { err ->
                lastError = err.message?.take(80) ?: "Gagal terhubung"
            }
        }

        // Non-premium UAs failed or got blocked: try the internal Premium/VVIP agent
        val premiumRes = executePeekM3u(cleanUrl, UserAgents.premiumAgent())
        premiumRes.onSuccess { peek ->
            val kind = WebPlaylistExtractor.classifyPeek(peek)
            if (kind == WebPlaylistExtractor.PeekKind.M3U ||
                kind == WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U ||
                kind == WebPlaylistExtractor.PeekKind.URL_LIST
            ) {
                markProtectedKey(context, key)
                return M3uProbeResult(
                    ok = true,
                    isPremiumOnly = true,
                    message = VERIFIED_M3U_PROTECTED_MESSAGE,
                )
            }
        }

        val badSnippet = nonM3uSnippet
        return if (badSnippet != null) {
            M3uProbeResult(
                ok = false,
                isPremiumOnly = false,
                message = "URL dapat diakses, tetapi isinya bukan playlist M3U.\n\nSnippet:\n$badSnippet...",
            )
        } else {
            M3uProbeResult(
                ok = false,
                isPremiumOnly = false,
                message = lastError,
            )
        }
    }

    private sealed class XtreamProbeStep {
        data class Active(val message: String) : XtreamProbeStep()
        data class AccountRejected(val message: String) : XtreamProbeStep()
        data class TransportRejected(val reason: String) : XtreamProbeStep()
    }

    private fun executeProbeXtream(testUrl: String, ua: String): XtreamProbeStep {
        return try {
            val reqBuilder = Request.Builder().url(testUrl)
            if (ua.isNotBlank() && ua != "EMPTY_UA") {
                reqBuilder.header("User-Agent", ua)
            }
            probeClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return XtreamProbeStep.TransportRejected("HTTP ${response.code}: Gagal akses panel")
                }
                val respBody = response.body
                    ?: return XtreamProbeStep.TransportRejected("Respon server kosong.")
                val bodyStr = BoundedIo.readText(respBody, 2_000_000L)
                if (bodyStr.isBlank()) {
                    return XtreamProbeStep.TransportRejected("Respon server kosong.")
                }
                val parsed = JSONTokener(bodyStr).nextValue()
                val userInfo = (parsed as? JSONObject)?.optJSONObject("user_info")
                if (userInfo != null) {
                    val auth = userInfo.optInt("auth", 1)
                    val status = userInfo.optString("status", "")
                    when {
                        auth == 0 -> XtreamProbeStep.AccountRejected("Login ditolak. Periksa username dan password.")
                        status.equals("Active", ignoreCase = true) ->
                            XtreamProbeStep.Active("Login berhasil. Status akun: Active")
                        else -> XtreamProbeStep.AccountRejected("Akun tidak aktif (Status: $status)")
                    }
                } else {
                    XtreamProbeStep.TransportRejected("Respon server tidak valid atau diblokir.")
                }
            }
        } catch (e: Exception) {
            XtreamProbeStep.TransportRejected("Gagal terhubung: ${e.message?.take(60)}")
        }
    }

    fun probeXtream(
        serverUrl: String,
        username: String,
        password: String,
        preferredUa: String?,
        context: Context? = null,
    ): XtreamProbeResult {
        val cleanServer = serverUrl.trim().trimEnd('/')
        val cleanUser = username.trim()
        val key = xtreamSourceKey(cleanServer, cleanUser)
        val testUrl = "$cleanServer/player_api.php?username=${Uri.encode(cleanUser)}&password=${Uri.encode(password)}"

        var lastTransportError = "Server menolak permintaan."
        for (ua in UserAgents.nonPremiumFetchChain(preferredUa)) {
            when (val step = executeProbeXtream(testUrl, ua)) {
                is XtreamProbeStep.Active -> {
                    unmarkProtectedKey(context, key)
                    return XtreamProbeResult(ok = true, isPremiumOnly = false, message = step.message)
                }
                is XtreamProbeStep.AccountRejected -> {
                    return XtreamProbeResult(ok = false, isPremiumOnly = false, message = step.message)
                }
                is XtreamProbeStep.TransportRejected -> {
                    lastTransportError = step.reason
                }
            }
        }

        // All non-premium UAs failed transport/HTTP: try internal Premium/VVIP agent
        return when (val premStep = executeProbeXtream(testUrl, UserAgents.premiumAgent())) {
            is XtreamProbeStep.Active -> {
                markProtectedKey(context, key)
                XtreamProbeResult(
                    ok = true,
                    isPremiumOnly = true,
                    message = VERIFIED_XTREAM_PROTECTED_MESSAGE,
                )
            }
            is XtreamProbeStep.AccountRejected ->
                XtreamProbeResult(ok = false, isPremiumOnly = false, message = premStep.message)
            is XtreamProbeStep.TransportRejected ->
                XtreamProbeResult(ok = false, isPremiumOnly = false, message = lastTransportError)
        }
    }

    fun fetchM3uForDeviceDownload(
        url: String,
        preferredUa: String?,
        context: Context? = null,
    ): SafeDownloadResult {
        val cleanUrl = url.trim()
        val key = m3uSourceKey(cleanUrl)

        if (UserAgents.isPremium(preferredUa)) {
            markProtectedKey(context, key)
            return SafeDownloadResult.BlockedPremiumOnly
        }

        var lastError = "Gagal mengunduh playlist"
        val nonPremiumUas = UserAgents.nonPremiumFetchChain(preferredUa, M3uParser.legacyAgents)
        for (ua in nonPremiumUas) {
            try {
                val reqBuilder = Request.Builder().url(cleanUrl)
                if (ua.isNotBlank() && ua != "EMPTY_UA") {
                    reqBuilder.header("User-Agent", ua)
                }
                downloadClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = "Gagal mengunduh: HTTP ${response.code}"
                        return@use
                    }
                    val responseBody = response.body
                    if (responseBody == null) {
                        lastError = "Respons server kosong"
                        return@use
                    }
                    // Check the first bytes before reading the rest: a non-playlist page should
                    // be dropped without downloading it, and an oversized body must stop at the
                    // limit even when the server sends no Content-Length (chunked or gzip).
                    val head = peekPlaylistHead(responseBody.source().peek())
                    val kind = WebPlaylistExtractor.classifyPeek(head)
                    if (kind != WebPlaylistExtractor.PeekKind.M3U &&
                        kind != WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U &&
                        kind != WebPlaylistExtractor.PeekKind.URL_LIST
                    ) {
                        lastError = "Isi URL bukan format playlist M3U"
                        return@use
                    }
                    val body = try {
                        BoundedIo.readText(responseBody, MAX_PLAYLIST_BYTES)
                    } catch (e: PayloadTooLargeException) {
                        return SafeDownloadResult.Failed("File terlalu besar (>50 MB), tidak dapat disimpan")
                    }
                    val normalized = WebPlaylistExtractor.normalizeIfEmbedded(body)
                    if (normalized.isNotBlank() && WebPlaylistExtractor.isPlaylistContent(normalized)) {
                        unmarkProtectedKey(context, key)
                        return SafeDownloadResult.Allowed(normalized)
                    }
                    lastError = "Isi URL bukan format playlist M3U"
                }
            } catch (e: Exception) {
                lastError = e.message?.take(80) ?: "Gagal terhubung"
            }
        }

        // Check whether the URL opens exclusively under Premium/VVIP agent
        val premiumPeek = executePeekM3u(cleanUrl, UserAgents.premiumAgent()).getOrNull()
        if (premiumPeek != null) {
            val kind = WebPlaylistExtractor.classifyPeek(premiumPeek)
            if (kind == WebPlaylistExtractor.PeekKind.M3U ||
                kind == WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U ||
                kind == WebPlaylistExtractor.PeekKind.URL_LIST
            ) {
                markProtectedKey(context, key)
                return SafeDownloadResult.BlockedPremiumOnly
            }
        }

        return SafeDownloadResult.Failed(lastError)
    }
}
