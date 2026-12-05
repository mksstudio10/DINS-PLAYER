package com.dinsplayer.app.core.network

import android.util.Log
import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.data.models.Playlist
import com.dinsplayer.app.data.models.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

object M3uParser {
    private const val TAG = "M3uParser"

    private val PATTERN_TVG_LOGO  = java.util.regex.Pattern.compile("""tvg-logo=["']([^"']*)["']""")
    private val PATTERN_GROUP     = java.util.regex.Pattern.compile("""group-title=["']([^"']*)["']""")
    private val PATTERN_TVG_ID    = java.util.regex.Pattern.compile("""tvg-id=["']([^"']*)["']""")
    private val PATTERN_TVG_NAME  = java.util.regex.Pattern.compile("""tvg-name=["']([^"']*)["']""")

    private val client = FallbackDns.configure(
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
    ).build()

    // Tried after the global and premium agents in UserAgents.fetchChain.
    internal val legacyAgents: List<String> get() = IPTV_USER_AGENTS

    private val IPTV_USER_AGENTS = listOf(
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36",
        // IPTV app UAs: some servers whitelist these
        "TiviMate",
        "IPTV Smarters Pro",
        "VLC/3.0.21 LibVLC/3.0.21",
        // Legacy / no-UA fallback
        "okhttp/4.9.0",
        ""
    )

    private suspend fun fetchWithFallback(url: String, specificUa: String? = null): Pair<String, String>? = withContext(Dispatchers.IO) {
        val agentsToTry = UserAgents.fetchChain(specificUa, IPTV_USER_AGENTS)

        for (ua in agentsToTry) {
            ensureActive()
            try {
                val requestBuilder = Request.Builder().url(url)
                if (ua.isNotEmpty()) requestBuilder.header("User-Agent", ua)

                val response = suspendCancellableCoroutine<okhttp3.Response> { continuation ->
                    val call = client.newCall(requestBuilder.build())
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(object : okhttp3.Callback {
                        override fun onResponse(call: okhttp3.Call, resp: okhttp3.Response) {
                            // A response that arrives after cancellation has no owner; close it
                            // here or its socket stays checked out of the connection pool.
                            continuation.resume(resp) { resp.close() }
                        }
                        override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                            if (continuation.isCancelled) return
                            continuation.resumeWith(Result.failure(e))
                        }
                    })
                }

                response.use { resp ->
                    if (resp.isSuccessful) {
                        val responseBody = resp.body ?: return@use
                        val body = try {
                            BoundedIo.readText(responseBody)
                        } catch (e: java.io.IOException) {
                            Log.w(TAG, "Playlist rejected: ${e.message}")
                            return@use
                        }
                        if (isPlaylistContent(body)) {
                            return@withContext Pair(WebPlaylistExtractor.normalizeIfEmbedded(body), ua)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
        }
        return@withContext null
    }

    private fun isPlaylistContent(body: String): Boolean =
        WebPlaylistExtractor.isPlaylistContent(body)

    suspend fun parsePlaylist(
        playlist: Playlist,
        context: android.content.Context? = null,
        onProgress: suspend (String) -> Unit = {}
    ): List<Channel> = withContext(Dispatchers.IO) {
        var content = ""
        var localReader: (() -> java.io.BufferedReader)? = null
        var localSize = -1L
        var fallbackUa: String? = null
        val playlist = playlist.copy(source = playlist.source.trim())

        when {
            playlist.source.startsWith("http://", ignoreCase = true) ||
                playlist.source.startsWith("https://", ignoreCase = true) -> {
                onProgress("Mengunduh playlist dari URL...")
                val customUa = playlist.userAgent?.trim()?.takeIf { it.isNotBlank() && it != "EMPTY_UA" }
                val result = fetchWithFallback(playlist.source, customUa)
                    ?: throw Exception("Gagal mengambil playlist. URL tidak bisa diakses atau format tidak didukung.")
                content = result.first
                val usedPremium = UserAgents.isPremium(result.second)
                if (usedPremium) {
                    PlaylistProtection.markProtected(context, playlist)
                } else {
                    PlaylistProtection.unmarkProtected(context, playlist)
                }
                // The premium agent only unlocks the download; it must not be copied onto channels.
                fallbackUa = result.second.takeIf { it.isNotBlank() && !usedPremium }
            }
            playlist.source.startsWith("content://", ignoreCase = true) -> {
                onProgress("Membaca file playlist...")
                val ctx = context ?: throw Exception("Konteks aplikasi diperlukan untuk membaca file lokal.")
                val uri = android.net.Uri.parse(playlist.source)
                // Fail early with a clear message, then reopen when parsing starts.
                (ctx.contentResolver.openInputStream(uri) ?: throw Exception("Gagal membaca file dari penyimpanan."))
                    .close()
                localReader = {
                    openUtf8Reader(
                        ctx.contentResolver.openInputStream(uri)
                            ?: throw Exception("Gagal membaca file dari penyimpanan.")
                    )
                }
            }
            playlist.source.startsWith("file://", ignoreCase = true) || playlist.source.startsWith("/") -> {
                onProgress("Membaca file playlist...")
                val path = if (playlist.source.startsWith("file://", ignoreCase = true)) {
                    android.net.Uri.parse(playlist.source).path ?: playlist.source.substring(7)
                } else {
                    playlist.source
                }
                val file = java.io.File(path)
                if (!file.exists() || !file.canRead()) {
                    throw Exception("File tidak ditemukan atau tidak dapat dibaca: $path")
                }
                localSize = file.length()
                localReader = { openUtf8Reader(file.inputStream()) }
            }
            playlist.source.contains("#EXTM3U", ignoreCase = true) ||
                playlist.source.contains("#EXTINF:", ignoreCase = true) -> {
                onProgress("Memproses konten M3U...")
                content = playlist.source
            }
            else -> {
                val ctx = context
                val internalFile = if (ctx != null) java.io.File(ctx.filesDir, "playlists/${playlist.source}") else null
                if (internalFile != null && internalFile.exists() && internalFile.canRead()) {
                    onProgress("Membaca file playlist lokal...")
                    localSize = internalFile.length()
                    localReader = { openUtf8Reader(internalFile.inputStream()) }
                } else {
                    throw Exception("Format sumber playlist tidak didukung atau file tidak ditemukan.")
                }
            }
        }

        // File, pasted and internal playlists never go through fetchWithFallback, so the
        // playlist's own User-Agent was silently dropped and channels played with the default.
        if (fallbackUa == null) {
            fallbackUa = playlist.userAgent?.trim()
                ?.takeIf { it.isNotBlank() && it != "EMPTY_UA" && !UserAgents.isPremium(it) }
        }

        onProgress("Memulai parsing playlist...")
        val opener = localReader
        val channels = if (opener != null) {
            var streamedChannels: List<Channel>? = null
            var htmlWrappedContent: String? = null
            opener().use { reader ->
                val headBuf = CharArray(2048)
                reader.mark(headBuf.size)
                var headLen = 0
                while (headLen < headBuf.size) {
                    val n = reader.read(headBuf, headLen, headBuf.size - headLen)
                    if (n < 0) break
                    headLen += n
                }
                reader.reset()
                if (headLen > 0 && WebPlaylistExtractor.looksLikeHtml(String(headBuf, 0, headLen))) {
                    htmlWrappedContent = readBoundedText(reader)
                } else {
                    streamedChannels = parseM3uReader(playlist.id, reader, fallbackUa, onProgress, localSize)
                }
            }
            streamedChannels ?: parseM3uString(playlist.id, htmlWrappedContent.orEmpty(), fallbackUa, onProgress)
        } else {
            parseM3uString(playlist.id, content.removePrefix("\uFEFF"), fallbackUa, onProgress)
        }
        return@withContext channels
    }

    /** UTF-8 reader that drops a leading byte-order mark without copying the content. */
    private fun openUtf8Reader(stream: java.io.InputStream): java.io.BufferedReader {
        val reader = java.io.BufferedReader(java.io.InputStreamReader(stream, Charsets.UTF_8), 64 * 1024)
        reader.mark(1)
        if (reader.read() != 0xFEFF) reader.reset()
        return reader
    }

    /** Reads bounded text from a local HTML-wrapped playlist so normalization avoids OOM. */
    private fun readBoundedText(reader: java.io.BufferedReader): String {
        val maxChars = BoundedIo.MAX_PLAYLIST_BYTES.toInt()
        val sb = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            if (sb.length + n > maxChars) {
                throw PayloadTooLargeException(BoundedIo.MAX_PLAYLIST_BYTES)
            }
            sb.append(buf, 0, n)
        }
        return sb.toString()
    }

    internal suspend fun parseM3uString(
        playlistId: Long,
        m3u: String,
        fallbackUa: String? = null,
        onProgress: suspend (String) -> Unit = {}
    ): List<Channel> {
        val normalized = WebPlaylistExtractor.normalizeIfEmbedded(m3u)
        return parseM3uReader(
            playlistId,
            java.io.BufferedReader(java.io.StringReader(normalized)),
            fallbackUa,
            onProgress,
            totalChars = normalized.length.toLong(),
        )
    }

    private val PIPE_HEADER_SPLIT = Regex(
        """\||&(?=(?:referer|referrer|origin|user-agent|useragent|http-user-agent)\s*=)""",
        RegexOption.IGNORE_CASE
    )

    /** Parses line by line, so local files never have to be held in memory as one String. */
    internal suspend fun parseM3uReader(
        playlistId: Long,
        reader: java.io.BufferedReader,
        fallbackUa: String? = null,
        onProgress: suspend (String) -> Unit = {},
        // Size of the source in characters or bytes when known; -1 shows a count only.
        totalChars: Long = -1L,
    ): List<Channel> {
        val channels = mutableListOf<Channel>()

        // State for the *current* channel being built
        var currentName: String? = null
        var currentLogo: String? = null
        var currentCategory: String? = null
        var currentTvgId: String? = null
        var currentDrmKey: String? = null
        var userAgent: String? = fallbackUa
        var referer: String? = null
        var origin: String? = null
        var drmLicenseUri: String? = null
        var drmScheme: String? = null
        var manifestType: String? = null
        var fromExtInf = false
        var pendingSources = mutableListOf<StreamSource>()
        var nextChannelId = 9000L

        // Pending state from tags that appear BEFORE EXTINF (Style B) or between backup URLs
        var pendingUserAgent: String? = null
        var pendingReferer: String? = null
        var pendingOrigin: String? = null
        var pendingDrmScheme: String? = null
        var pendingDrmLicenseUri: String? = null
        var pendingManifestType: String? = null
        var pendingDrmKey: String? = null

        // Split pipe-suffix headers from URL (supports both "|Key=Val|Key2=Val2" and "|Key=Val&Key2=Val2")
        fun splitPipeSuffix(rawUrl: String): Pair<String, List<String>> {
            val firstPipe = rawUrl.indexOf('|')
            if (firstPipe < 0) return rawUrl to emptyList()
            val url = rawUrl.substring(0, firstPipe)
            val suffix = rawUrl.substring(firstPipe + 1)
            val headers = suffix
                .split(PIPE_HEADER_SPLIT)
                .map { it.trim() }
                .filter { it.contains('=') }
            return url to headers
        }

        fun clearPendingState() {
            pendingUserAgent = null
            pendingReferer = null
            pendingOrigin = null
            pendingDrmScheme = null
            pendingDrmLicenseUri = null
            pendingManifestType = null
            pendingDrmKey = null
        }

        fun applyPendingState() {
            if (pendingUserAgent != null) userAgent = pendingUserAgent
            if (pendingReferer != null) referer = pendingReferer
            if (pendingOrigin != null) origin = pendingOrigin
            if (pendingDrmScheme != null) drmScheme = pendingDrmScheme
            if (pendingDrmLicenseUri != null) drmLicenseUri = pendingDrmLicenseUri
            if (pendingManifestType != null) manifestType = pendingManifestType
            if (pendingDrmKey != null) currentDrmKey = pendingDrmKey
            clearPendingState()
        }

        val parseAndApplyLicenseKey: (String) -> Unit = { rawKey ->
            val key = rawKey.trim()
            val writeToCurrent = currentName != null && pendingSources.isEmpty()
            val isInlineClearKeyJson = key.startsWith("{") && key.contains("\"keys\"")
            if (key.startsWith("http://", ignoreCase = true) ||
                key.startsWith("https://", ignoreCase = true)
            ) {
                if (writeToCurrent) {
                    drmLicenseUri = key
                } else {
                    pendingDrmLicenseUri = key
                }
            } else if (key.startsWith("data:", ignoreCase = true) || isInlineClearKeyJson) {
                if (writeToCurrent) {
                    drmLicenseUri = key
                    if (drmScheme.isNullOrBlank()) drmScheme = "clearkey"
                } else {
                    pendingDrmLicenseUri = key
                    if (pendingDrmScheme.isNullOrBlank()) pendingDrmScheme = "clearkey"
                }
            } else if (key.contains(":")) {
                if (writeToCurrent) {
                    currentDrmKey = key
                    if (drmScheme.isNullOrBlank()) drmScheme = "clearkey"
                } else {
                    pendingDrmKey = key
                    if (pendingDrmScheme.isNullOrBlank()) pendingDrmScheme = "clearkey"
                }
                try {
                    // Support multiple "kid:key" pairs separated by comma
                    val pairs = key.split(",").map { it.trim() }.filter { it.contains(":") }
                    val b64UrlEncoder = java.util.Base64.getUrlEncoder().withoutPadding()
                    val zeroKid64 = b64UrlEncoder.encodeToString(
                        hexStringToByteArray("00000000000000000000000000000000")
                    )
                    val keysJsonList = mutableListOf<String>()
                    for (pair in pairs) {
                        val kid = pair.substringBefore(":").trim().trim('"').replace("-", "")
                        val k = pair.substringAfter(":").trim().trim('"').replace("-", "")
                        val kidBytes = hexStringToByteArray(kid)
                        val kBytes = hexStringToByteArray(k)
                        if (kidBytes.isNotEmpty() && kBytes.isNotEmpty()) {
                            val kid64 = b64UrlEncoder.encodeToString(kidBytes)
                            val k64 = b64UrlEncoder.encodeToString(kBytes)
                            keysJsonList.add("""{"kty":"oct","k":"$k64","kid":"$kid64"}""")
                            if (!kid.equals("00000000000000000000000000000000", ignoreCase = true)) {
                                keysJsonList.add("""{"kty":"oct","k":"$k64","kid":"$zeroKid64"}""")
                            }
                        }
                    }
                    if (keysJsonList.isNotEmpty()) {
                        val json = """{"keys":[${keysJsonList.joinToString(",")}],"type":"temporary"}"""
                        val licenseUri = "data:application/json,${java.net.URLEncoder.encode(json, "UTF-8")}"
                        if (writeToCurrent) {
                            drmLicenseUri = licenseUri
                        } else {
                            pendingDrmLicenseUri = licenseUri
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Gagal parse ClearKey: $key", e)
                }
            }
        }

        fun resetChannelState() {
            currentName = null
            currentLogo = null
            currentCategory = null
            currentTvgId = null
            currentDrmKey = null
            userAgent = fallbackUa
            referer = null
            origin = null
            drmScheme = null
            drmLicenseUri = null
            manifestType = null
            fromExtInf = false
            pendingSources = mutableListOf()
        }

        fun flushChannel() {
            if (currentName == null || pendingSources.isEmpty()) {
                resetChannelState()
                return
            }
            val first = pendingSources.first()
            channels.add(
                Channel(
                    id = nextChannelId++,
                    playlistId = playlistId,
                    name = currentName!!,
                    url = first.url,
                    logoUrl = currentLogo ?: "",
                    groupTitle = currentCategory ?: "Umum",
                    tvgId = currentTvgId ?: "",
                    drmKey = first.drmKey,
                    drmScheme = first.drmScheme,
                    userAgent = first.userAgent,
                    referer = first.referer,
                    origin = first.origin,
                    drmLicenseUri = first.drmLicenseUri,
                    manifestType = first.manifestType,
                    streamSources = pendingSources.toList(),
                )
            )
            resetChannelState()
        }

        var lineCount = 0
        var charsRead = 0L
        var inHtmlIgnoredBlock = false
        var line = reader.readLine()
        
        while (line != null) {
            lineCount++
            charsRead += line.length + 1 // +1 for newline character
            
            if (lineCount % 1500 == 0) {
                if (totalChars > 0) {
                    val percent = (charsRead * 100 / totalChars).toInt().coerceIn(0, 100)
                    onProgress("Memparsing playlist... $percent%\n(Ditemukan ${channels.size} saluran)")
                } else {
                    onProgress("Memparsing playlist...\n(Ditemukan ${channels.size} saluran)")
                }
                kotlinx.coroutines.yield()
            }

            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                line = reader.readLine()
                continue
            }
            if (inHtmlIgnoredBlock) {
                if (trimmed.contains("</script>", ignoreCase = true) ||
                    trimmed.contains("</style>", ignoreCase = true)
                ) {
                    inHtmlIgnoredBlock = false
                }
                line = reader.readLine()
                continue
            }
            if ((trimmed.startsWith("<script", ignoreCase = true) && !trimmed.contains("</script>", ignoreCase = true)) ||
                (trimmed.startsWith("<style", ignoreCase = true) && !trimmed.contains("</style>", ignoreCase = true))
            ) {
                inHtmlIgnoredBlock = true
                line = reader.readLine()
                continue
            }

            when {
                trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                    // Flush previous entry (along with any consecutive backup URLs) before starting new one
                    flushChannel()
                    // Apply any pending state from tags before this EXTINF
                    applyPendingState()
                    fromExtInf = true

                    // Cari koma pertama di luar tanda kutip (setelah atribut #EXTINF)
                    // Format: #EXTINF:-1 attr1="v1" attr2="v2",Channel Name
                    // Koma pemisah adalah koma pertama yang tidak ada di dalam tanda kutip
                    val commaIdx = run {
                        var inQuote = false
                        var quoteChar = ' '
                        var idx = -1
                        for (i in trimmed.indices) {
                            val c = trimmed[i]
                            if (inQuote) { if (c == quoteChar) inQuote = false }
                            else if (c == '"' || c == '\'') { inQuote = true; quoteChar = c }
                            else if (c == ',') { idx = i; break }
                        }
                        idx
                    }
                    currentName = if (commaIdx != -1) trimmed.substring(commaIdx + 1).trim() else "Unknown"

                    val tvgNameMatcher = PATTERN_TVG_NAME.matcher(trimmed)
                    val tvgName = if (tvgNameMatcher.find()) tvgNameMatcher.group(1)?.takeIf { it.isNotBlank() } else null
                    if (currentName == "Unknown" || currentName.isNullOrBlank()) {
                        if (tvgName != null) currentName = tvgName
                    }

                    val logoMatcher = PATTERN_TVG_LOGO.matcher(trimmed)
                    currentLogo = if (logoMatcher.find()) logoMatcher.group(1)?.takeIf { it.isNotBlank() } else null

                    val groupMatcher = PATTERN_GROUP.matcher(trimmed)
                    currentCategory = if (groupMatcher.find()) groupMatcher.group(1)?.takeIf { it.isNotBlank() } else "Umum"

                    val tvgIdMatcher = PATTERN_TVG_ID.matcher(trimmed)
                    currentTvgId = if (tvgIdMatcher.find()) tvgIdMatcher.group(1)?.takeIf { it.isNotBlank() } else null
                }
                trimmed.startsWith("#KODIPROP:inputstream.adaptive.manifest_type=", ignoreCase = true) -> {
                    val value = trimmed.substringAfter("=").trim().lowercase()
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    if (writeToCurrent) {
                        manifestType = value
                    } else {
                        pendingManifestType = value
                    }
                }
                trimmed.startsWith("#KODIPROP:inputstream.adaptive.license_type=", ignoreCase = true) -> {
                    val scheme = trimmed.substringAfter("=").trim().lowercase()
                    val parsedScheme = when {
                        scheme.contains("widevine") -> "widevine"
                        scheme.contains("playready") -> "playready"
                        scheme.contains("clearkey") -> "clearkey"
                        else -> scheme
                    }
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    if (writeToCurrent) {
                        drmScheme = parsedScheme
                    } else {
                        pendingDrmScheme = parsedScheme
                    }
                }
                trimmed.startsWith("#KODIPROP:inputstream.adaptive.license_key=", ignoreCase = true) -> {
                    val key = trimmed.substringAfter("=").trim()
                    parseAndApplyLicenseKey(key)
                }
                trimmed.startsWith("#KVP:", ignoreCase = true) -> {
                    val kvp = trimmed.substringAfter(":").trim()
                    val keyName = kvp.substringBefore("=").trim().lowercase()
                    val value = kvp.substringAfter("=").trim()
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    when (keyName) {
                        "drm_type", "license_type" -> {
                            val parsedScheme = when {
                                value.contains("widevine", ignoreCase = true) -> "widevine"
                                value.contains("playready", ignoreCase = true) -> "playready"
                                value.contains("clearkey", ignoreCase = true) -> "clearkey"
                                else -> value.lowercase()
                            }
                            if (writeToCurrent) drmScheme = parsedScheme else pendingDrmScheme = parsedScheme
                        }
                        "clearkey", "license_key" -> {
                            parseAndApplyLicenseKey(value)
                        }
                        "manifest_type" -> {
                            val mt = value.lowercase()
                            if (writeToCurrent) manifestType = mt else pendingManifestType = mt
                        }
                    }
                }
                trimmed.startsWith("#KODIPROP:inputstream.adaptive.stream_headers=", ignoreCase = true) -> {
                    val rawHeaders = trimmed.substringAfter("=").trim()
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    // Format: Referer=https://...&Origin=https://...&User-Agent=...
                    val pairs = rawHeaders.split(PIPE_HEADER_SPLIT)
                    for (pair in pairs) {
                        if (pair.contains("=")) {
                            val k = pair.substringBefore("=").trim().lowercase()
                            val rawV = pair.substringAfter("=").trim()
                            val v = if ('%' in rawV) {
                                try {
                                    java.net.URLDecoder.decode(rawV.replace("+", "%2B"), "UTF-8")
                                } catch (e: Exception) {
                                    rawV
                                }
                            } else {
                                rawV
                            }
                            when (k) {
                                "referer", "referrer" -> if (writeToCurrent) referer = v else pendingReferer = v
                                "origin" -> if (writeToCurrent) origin = v else pendingOrigin = v
                                "user-agent", "useragent", "http-user-agent" -> if (writeToCurrent) userAgent = v else pendingUserAgent = v
                            }
                        }
                    }
                }
                trimmed.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                    val jsonStr = trimmed.substringAfter(":").trim()
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    try {
                        val json = org.json.JSONObject(jsonStr)
                        val ref = json.optString("Referer").ifBlank { json.optString("referer") }
                        val org = json.optString("Origin").ifBlank { json.optString("origin") }
                        val ua = json.optString("User-Agent").ifBlank { json.optString("user-agent") }
                        if (ref.isNotBlank()) {
                            if (writeToCurrent) referer = ref else pendingReferer = ref
                        }
                        if (org.isNotBlank()) {
                            if (writeToCurrent) origin = org else pendingOrigin = org
                        }
                        if (ua.isNotBlank()) {
                            if (writeToCurrent) userAgent = ua else pendingUserAgent = ua
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Gagal parse EXTHTTP json: $jsonStr", e)
                    }
                }
                trimmed.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val value = trimmed.substringAfter(":").trim()
                    val writeToCurrent = currentName != null && pendingSources.isEmpty()
                    when {
                        value.startsWith("http-user-agent=", ignoreCase = true) -> {
                            val ua = value.substringAfter("=").trim().trim('"')
                            if (writeToCurrent) userAgent = ua else pendingUserAgent = ua
                        }
                        value.startsWith("http-referrer=", ignoreCase = true) ||
                        value.startsWith("http-referer=", ignoreCase = true) -> {
                            val ref = value.substringAfter("=").trim().trim('"')
                            if (writeToCurrent) referer = ref else pendingReferer = ref
                        }
                        value.startsWith("http-origin=", ignoreCase = true) -> {
                            val org = value.substringAfter("=").trim().trim('"')
                            if (writeToCurrent) origin = org else pendingOrigin = org
                        }
                    }
                }
                !trimmed.startsWith("#") &&
                    !trimmed.startsWith("<") &&
                    !trimmed.startsWith("-->") &&
                    (trimmed.contains("://") || trimmed.startsWith("/")) -> {
                    // Parse pipe-suffix headers (e.g. "url|Referer=...|User-Agent=...|Origin=...")
                    // Kept local to this URL so URL 1's pipe headers never leak onto backup URL 2.
                    val (cleanUrl, pipeHeaders) = splitPipeSuffix(trimmed)
                    var pipeUa: String? = null
                    var pipeReferer: String? = null
                    var pipeOrigin: String? = null
                    for (header in pipeHeaders) {
                        val hName = header.substringBefore("=").trim()
                        val hValue = header.substringAfter("=").trim()
                        when (hName.lowercase()) {
                            "referer", "referrer" -> pipeReferer = hValue
                            "origin" -> pipeOrigin = hValue
                            "user-agent", "useragent", "http-user-agent" -> pipeUa = hValue
                        }
                    }
                    if (currentName == null) {
                        // Plain URL tanpa EXTINF — terapkan pending state lalu flush langsung
                        applyPendingState()
                        fromExtInf = false
                        currentName = "Channel ${nextChannelId - 8999}"
                        val trimmedUrl = cleanUrl.trim()
                        if (trimmedUrl.isNotBlank()) {
                            pendingSources.add(
                                StreamSource(
                                    url = trimmedUrl,
                                    serverName = "Server 1",
                                    userAgent = pipeUa ?: userAgent ?: "",
                                    referer = pipeReferer ?: referer ?: "",
                                    origin = pipeOrigin ?: origin ?: "",
                                    drmKey = currentDrmKey ?: "",
                                    drmScheme = drmScheme ?: "",
                                    drmLicenseUri = drmLicenseUri,
                                    manifestType = manifestType ?: "",
                                )
                            )
                        }
                        flushChannel()
                    } else {
                        val trimmedUrl = cleanUrl.trim()
                        if (trimmedUrl.isNotBlank() && pendingSources.none { it.url == trimmedUrl }) {
                            val source = StreamSource(
                                url = trimmedUrl,
                                serverName = "Server ${pendingSources.size + 1}",
                                userAgent = pipeUa ?: pendingUserAgent ?: userAgent ?: "",
                                referer = pipeReferer ?: pendingReferer ?: referer ?: "",
                                origin = pipeOrigin ?: pendingOrigin ?: origin ?: "",
                                drmKey = pendingDrmKey ?: currentDrmKey ?: "",
                                drmScheme = pendingDrmScheme ?: drmScheme ?: "",
                                drmLicenseUri = pendingDrmLicenseUri ?: drmLicenseUri,
                                manifestType = pendingManifestType ?: manifestType ?: "",
                            )
                            pendingSources.add(source)
                        }
                        clearPendingState()
                        if (!fromExtInf) {
                            flushChannel()
                        }
                    }
                }
            }
            line = reader.readLine()
        }
        // Flush final channel along with any accumulated backup URLs
        flushChannel()
        return channels
    }

    private fun hexStringToByteArray(s: String): ByteArray {
        val clean = s.replace("-", "").trim()
        val len = clean.length
        if (len % 2 != 0) return ByteArray(0)
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len - 1) {
            val high = Character.digit(clean[i], 16)
            val low = Character.digit(clean[i + 1], 16)
            if (high == -1 || low == -1) return ByteArray(0)
            data[i / 2] = ((high shl 4) + low).toByte()
            i += 2
        }
        return data
    }
}
