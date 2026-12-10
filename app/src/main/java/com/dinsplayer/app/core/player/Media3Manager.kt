package com.dinsplayer.app.core.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.dinsplayer.app.data.models.PlayerState
import com.dinsplayer.app.data.models.StreamSource
import com.dinsplayer.app.features.player.ChannelItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object Media3Manager {

    private var player: ExoPlayer? = null
    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    val state: StateFlow<PlayerState> = _state

    private val _currentTitle = MutableStateFlow("")
    val currentTitle: StateFlow<String> = _currentTitle

    private val _currentUrl = MutableStateFlow("")
    val currentUrl: StateFlow<String> = _currentUrl

    private val _currentDrmScheme = MutableStateFlow<String?>(null)
    val currentDrmScheme: StateFlow<String?> = _currentDrmScheme

    private val _currentDrmLicenseUri = MutableStateFlow<String?>(null)
    val currentDrmLicenseUri: StateFlow<String?> = _currentDrmLicenseUri

    // Shared channel list for PlayerScreen in-player menu
    private val _activeChannels = MutableStateFlow<List<ChannelItem>>(emptyList())
    val activeChannels: StateFlow<List<ChannelItem>> = _activeChannels

    private val _activeChannelId = MutableStateFlow("")
    val activeChannelId: StateFlow<String> = _activeChannelId

    private val _streamFormat = MutableStateFlow("")
    val streamFormat: StateFlow<String> = _streamFormat

    private val _streamSources = MutableStateFlow<List<StreamSource>>(emptyList())
    val streamSources: StateFlow<List<StreamSource>> = _streamSources

    private val _currentSourceIndex = MutableStateFlow(0)
    val currentSourceIndex: StateFlow<Int> = _currentSourceIndex

    private val _fallbackStatus = MutableStateFlow("")
    val fallbackStatus: StateFlow<String> = _fallbackStatus

    private val _isActivePlaylistProtected = MutableStateFlow(false)
    val isActivePlaylistProtected: StateFlow<Boolean> = _isActivePlaylistProtected

    @Volatile
    private var activePlaylist: com.dinsplayer.app.data.models.Playlist? = null

    fun setActivePlaylist(playlist: com.dinsplayer.app.data.models.Playlist?) {
        activePlaylist = playlist
    }

    fun setActivePlaylistProtected(protected: Boolean) {
        _isActivePlaylistProtected.value = protected
    }

    /**
     * [currentChannelId] is optional on purpose: callers that only refresh the list
     * (e.g. LiveTvScreen after re-parsing the playlist) must not clear the channel
     * that is currently playing, or Prev/Next and the menu highlight reset to index 0.
     */
    fun setActiveChannels(channels: List<ChannelItem>, currentChannelId: String = "") {
        _activeChannels.value = channels
        if (currentChannelId.isNotBlank()) {
            _activeChannelId.value = currentChannelId
            return
        }
        if (channels.any { it.id == _activeChannelId.value }) return
        // M3uParser assigns fresh ids on every parse, so id matching alone loses the
        // playing channel on refresh. Fall back to any URL belonging to the channel.
        val playingUrl = _currentUrl.value
        _activeChannelId.value = channels.firstOrNull { ch ->
            ch.url == playingUrl || ch.streamSources.any { it.url == playingUrl }
        }?.id ?: ""
    }

    fun setActiveChannelId(channelId: String) {
        _activeChannelId.value = channelId
    }

    private var baseOkHttpClient: okhttp3.OkHttpClient? = null
    private var baseDrmProvider: androidx.media3.exoplayer.drm.DrmSessionManagerProvider? = null
    private var baseRetryPolicy: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy? = null
    private var appContext: android.content.Context? = null
    private var activeBufferPreset: Int = -1
    @Volatile
    private var attachedPlaySequence: Long = 0L

    private val mainHandler: Handler by lazy(LazyThreadSafetyMode.NONE) {
        Handler(Looper.getMainLooper())
    }
    private var pendingFallbackRunnable: Runnable? = null

    // Swapping the video output (2D <-> 360 <-> cinema) can make the codec fail for a moment
    // even though the stream is healthy. Such errors are retried quietly on the same source.
    private var lastSurfaceSwitchMs = 0L
    private var surfaceRecoveryCount = 0

    fun noteVideoSurfaceSwitch() {
        lastSurfaceSwitchMs = android.os.SystemClock.elapsedRealtime()
        surfaceRecoveryCount = 0
    }

    private fun isSurfaceSwitchError(errorCode: Int): Boolean {
        val recent = android.os.SystemClock.elapsedRealtime() - lastSurfaceSwitchMs < 5_000L
        val decoderFamily = errorCode in 4000..4999 ||
            errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_UNSPECIFIED
        return recent && decoderFamily && surfaceRecoveryCount < 2
    }
    private var bufferingTimeoutRunnable: Runnable? = null
    private var currentBaseHeaders: Map<String, String> = emptyMap()
    private var drmRetryCount: Int = 0
    @Volatile
    private var playlistRefreshAttempts: Int = 0
    @Volatile
    private var lastPlaylistRefreshElapsedMs: Long = 0L

    private const val MAX_PLAYLIST_REFRESH_ATTEMPTS = 1
    private const val PLAYLIST_REFRESH_COOLDOWN_MS = 5_000L

    private val playExecutor: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newFixedThreadPool(3) { r ->
        Thread(r, "Media3PlayWorker").apply { isDaemon = true }
    }

    /** Inserted into the audio pipeline by [AudioThroughFfmpegRenderersFactory]. */
    private val audioOffsetProcessor = AudioOffsetProcessor()

    private fun cancelPendingTimers() {
        pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFallbackRunnable = null
        bufferingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        bufferingTimeoutRunnable = null
    }

    fun init(context: Context) {
        if (player != null) return
        this.appContext = context.applicationContext
        com.dinsplayer.app.data.PlayerSettings.load(context)
        audioOffsetProcessor.offsetMs =
            com.dinsplayer.app.data.PlayerSettings.audioSyncMs.coerceIn(-500L, 500L)

        val okHttpClient = StreamPlaybackFactory.createBaseOkHttpClient()
        this.baseOkHttpClient = okHttpClient
        this.baseDrmProvider = StreamPlaybackFactory.createDrmProvider(okHttpClient)

        activeBufferPreset = com.dinsplayer.app.data.PlayerSettings.bufferPreset
        val maxBufferMs = when (activeBufferPreset) {
            com.dinsplayer.app.data.PlayerSettings.BUFFER_16S -> 16_000
            com.dinsplayer.app.data.PlayerSettings.BUFFER_64S -> 64_000
            else -> 32_000
        }
        val loadControl = StreamPlaybackFactory.createDefaultLoadControl(
            maxBufferMs = maxBufferMs,
            targetBufferBytes = StreamPlaybackFactory.adaptiveTargetBufferBytes(context),
        )

        val fastRetryPolicy = StreamPlaybackFactory.createFastRetryPolicy()
        this.baseRetryPolicy = fastRetryPolicy

        val renderersFactory = StreamPlaybackFactory.createRenderersFactory(context, audioOffsetProcessor)
        val trackSelector = StreamPlaybackFactory.createTrackSelector(context, cap720p = false)

        player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build().apply {
                setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
                setHandleAudioBecomingNoisy(true)

                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (attachedPlaySequence != playSequence.get()) return
                        if (playbackState == Player.STATE_IDLE &&
                            (player?.playerError != null || pendingFallbackRunnable != null)
                        ) {
                            return
                        }

                        if (playbackState == Player.STATE_READY) {
                            cancelPendingTimers()
                            drmRetryCount = 0
                            playlistRefreshAttempts = 0
                            _fallbackStatus.value = ""
                        }

                        _state.value = when (playbackState) {
                            Player.STATE_IDLE -> PlayerState.Idle
                            Player.STATE_BUFFERING -> PlayerState.Loading
                            Player.STATE_READY -> if (playWhenReady) PlayerState.Playing else PlayerState.Paused
                            Player.STATE_ENDED -> {
                                val p = player
                                if (p != null && p.mediaItemCount > 0 && p.isCurrentMediaItemLive) {
                                    p.seekToDefaultPosition()
                                    p.prepare()
                                    p.play()
                                    PlayerState.Loading
                                } else {
                                    PlayerState.Idle
                                }
                            }
                            else -> _state.value
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (attachedPlaySequence != playSequence.get()) return
                        if (playbackState == Player.STATE_READY) {
                            _state.value = if (isPlaying) PlayerState.Playing else PlayerState.Paused
                        }
                    }

                    // Diagnostics: proves whether an audio track was detected and who decodes it.
                    override fun onTracksChanged(tracks: Tracks) {
                        tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }.forEach { group ->
                            val f = group.getTrackFormat(0)
                            android.util.Log.i(
                                "Media3Manager",
                                "AUDIO track: ${f.sampleMimeType} lang=${f.language} " +
                                    "supported=${group.isTrackSupported(0)} support=${group.getTrackSupport(0)} " +
                                    "selected=${group.isSelected}"
                            )
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val errSeq = attachedPlaySequence
                        if (errSeq != playSequence.get()) return
                        val cause = error.cause?.message ?: ""
                        val httpEx = StreamPlaybackFactory.findNestedHttpException(error)
                        val httpCode = httpEx?.responseCode ?: 0
                        val failedUrl = httpEx?.dataSpec?.uri?.toString() ?: ""

                        val detail = StreamPlaybackFactory.mapPlaybackError(error, activeStreamCount = 1)
                        android.util.Log.e("Media3Manager", "ExoPlayer Error: [${error.errorCodeName}] ${error.message} cause=$cause httpCode=$httpCode failedUrl=${failedUrl.take(120)}", error)
                        if (isSurfaceSwitchError(error.errorCode)) {
                            surfaceRecoveryCount++
                            android.util.Log.w("Media3Manager", "Decoder error right after surface switch, re-preparing same source (#$surfaceRecoveryCount)")
                            _state.value = PlayerState.Loading
                            player?.let { p ->
                                p.prepare()
                                p.playWhenReady = true
                            }
                            return
                        }
                        handleSourceFailure(error.errorCode, httpCode, detail, errSeq)
                    }
                })
            }
    }

    private val playSequence = java.util.concurrent.atomic.AtomicLong(0L)

    fun play(
        url: String,
        title: String = "",
        userAgent: String = "",
        headers: Map<String, String> = emptyMap(),
        drmScheme: String? = null,
        drmLicenseUri: String? = null,
        manifestType: String? = null
    ) {
        val singleSource = StreamSource(
            url = url,
            serverName = "Server 1",
            userAgent = userAgent,
            drmScheme = drmScheme.orEmpty(),
            drmLicenseUri = drmLicenseUri,
            manifestType = manifestType.orEmpty(),
        )
        playSources(
            sources = listOf(singleSource),
            title = title,
            startIndex = 0,
            extraHeaders = headers,
        )
    }

    fun playSources(
        sources: List<StreamSource>,
        title: String = "",
        startIndex: Int = 0,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val p = player ?: return
        if (sources.isEmpty()) return
        cancelPendingTimers()
        // Clear previous channel's track overrides so quality/audio/subtitle picks never leak.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverrides().build()
        _streamSources.value = sources
        _currentTitle.value = title
        currentBaseHeaders = extraHeaders
        drmRetryCount = 0
        playlistRefreshAttempts = 0
        _fallbackStatus.value = ""
        startSource(startIndex.coerceIn(0, sources.lastIndex))
    }

    fun switchSource(index: Int) {
        val sources = _streamSources.value
        if (player == null || index !in sources.indices) return
        cancelPendingTimers()
        drmRetryCount = 0
        playlistRefreshAttempts = 0
        _fallbackStatus.value = ""
        startSource(index)
    }

    fun retryCurrentChannel() {
        val sources = _streamSources.value
        if (sources.isNotEmpty()) {
            playSources(sources = sources, title = _currentTitle.value, startIndex = 0, extraHeaders = currentBaseHeaders)
        } else {
            val url = _currentUrl.value
            if (url.isNotBlank()) {
                play(
                    url = url,
                    title = _currentTitle.value,
                    headers = currentBaseHeaders,
                    drmScheme = _currentDrmScheme.value,
                    drmLicenseUri = _currentDrmLicenseUri.value,
                )
            }
        }
    }

    private fun buildMergedHeaders(source: StreamSource): Map<String, String> =
        buildMap {
            putAll(currentBaseHeaders)
            if (source.referer.isNotBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                put("Referer", source.referer)
            }
            if (source.origin.isNotBlank() && keys.none { it.equals("Origin", ignoreCase = true) }) {
                put("Origin", source.origin)
            }
        }

    private fun refreshActiveChannelFromPlaylist(context: Context): List<StreamSource>? {
        val playlist = activePlaylist ?: return null
        if (playlist.type != com.dinsplayer.app.data.models.PlaylistType.M3U_URL) return null

        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (nowElapsed - lastPlaylistRefreshElapsedMs < PLAYLIST_REFRESH_COOLDOWN_MS) {
            return null
        }
        lastPlaylistRefreshElapsedMs = nowElapsed

        val refreshedChannels = runCatching {
            kotlinx.coroutines.runBlocking {
                com.dinsplayer.app.core.network.M3uParser.parsePlaylist(playlist, context)
            }
        }.getOrElse { e ->
            android.util.Log.w("Media3Manager", "Playlist refresh failed: ${e.message}")
            return null
        }
        if (refreshedChannels.isEmpty()) return null
        com.dinsplayer.app.core.network.LiveTvChannelCache.clear()

        val currentChannelId = _activeChannelId.value
        val currentTvgId = _activeChannels.value
            .firstOrNull { it.id == currentChannelId }
            ?.tvgId
            .orEmpty()
        val matched = DrmLicenseUtils.findMatchingChannel(
            channels = refreshedChannels,
            currentTitle = _currentTitle.value,
            currentTvgId = currentTvgId,
            currentUrl = _currentUrl.value,
        ) ?: return null

        val refreshedItems = refreshedChannels.map { ch ->
            ChannelItem(
                id = ch.id.toString(),
                name = ch.name,
                groupTitle = ch.groupTitle,
                logoUrl = ch.logoUrl,
                url = ch.url,
                userAgent = ch.userAgent,
                referer = ch.referer,
                origin = ch.origin,
                drmScheme = ch.drmScheme.takeIf { it.isNotBlank() },
                drmLicenseUri = ch.drmLicenseUri?.takeIf { it.isNotBlank() },
                manifestType = ch.manifestType,
                tvgId = ch.tvgId,
                streamSources = ch.resolvedSources(),
            )
        }
        mainHandler.post {
            if (activePlaylist?.id == playlist.id) {
                _activeChannels.value = refreshedItems
                _activeChannelId.value = matched.id.toString()
            }
        }
        return matched.resolvedSources().takeIf { it.isNotEmpty() }
    }

    private fun isTokenOrAuthFailure(errorCode: Int, httpCode: Int): Boolean =
        httpCode == 401 ||
            httpCode == 403 ||
            errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ||
            errorCode == PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED

    private fun hasRefreshedStreamData(
        oldSources: List<StreamSource>,
        newSources: List<StreamSource>?,
    ): Boolean {
        if (newSources.isNullOrEmpty()) return false
        if (oldSources.size != newSources.size) return true
        return oldSources.zip(newSources).any { (oldS, newS) ->
            oldS.url != newS.url ||
                oldS.drmLicenseUri != newS.drmLicenseUri ||
                oldS.drmKey != newS.drmKey
        }
    }

    private fun startSource(index: Int) {
        val p = player ?: return
        val sources = _streamSources.value
        val source = sources.getOrNull(index) ?: return
        val seq = playSequence.incrementAndGet()

        _currentSourceIndex.value = index
        _state.value = PlayerState.Loading
        _currentUrl.value = source.url
        _currentDrmScheme.value = source.drmScheme.takeIf { it.isNotBlank() }
        _currentDrmLicenseUri.value = source.drmLicenseUri

        scheduleBufferingTimeout(seq)

        val mergedHeaders = buildMergedHeaders(source)

        android.util.Log.i(
            "Media3Manager",
            "startSource() (#$seq, ${index + 1}/${sources.size} ${source.serverName}): " +
                "url=${source.url} drmScheme=${source.drmScheme} manifestType=${source.manifestType}"
        )

        playExecutor.execute {
            try {
                val pContext = appContext ?: throw IllegalStateException("appContext is null")
                val okClient = baseOkHttpClient ?: throw IllegalStateException("baseOkHttpClient is null")
                val drmProv = baseDrmProvider ?: throw IllegalStateException("baseDrmProvider is null")
                val retryPol = baseRetryPolicy ?: throw IllegalStateException("baseRetryPolicy is null")

                var activeSource = source
                var activeHeaders = mergedHeaders
                if (playlistRefreshAttempts < MAX_PLAYLIST_REFRESH_ATTEMPTS &&
                    activePlaylist?.type == com.dinsplayer.app.data.models.PlaylistType.M3U_URL &&
                    (DrmLicenseUtils.isTokenExpired(source.drmLicenseUri) || DrmLicenseUtils.isTokenExpired(source.url))
                ) {
                    playlistRefreshAttempts++
                    android.util.Log.i("Media3Manager", "Detected expired token before play (#$seq), refreshing M3U_URL playlist")
                    val refreshedSources = refreshActiveChannelFromPlaylist(pContext)
                    if (seq != playSequence.get()) return@execute
                    if (!refreshedSources.isNullOrEmpty()) {
                        activeSource = refreshedSources.getOrNull(index) ?: refreshedSources.first()
                        activeHeaders = buildMergedHeaders(activeSource)
                        val updatedIndex = refreshedSources.indexOf(activeSource).coerceAtLeast(0)
                        mainHandler.post {
                            if (seq == playSequence.get()) {
                                _streamSources.value = refreshedSources
                                _currentSourceIndex.value = updatedIndex
                                _currentUrl.value = activeSource.url
                                _currentDrmScheme.value = activeSource.drmScheme.takeIf { it.isNotBlank() }
                                _currentDrmLicenseUri.value = activeSource.drmLicenseUri
                            }
                        }
                    }
                }

                val built = StreamPlaybackFactory.resolveAndBuildMediaSource(
                    context = pContext,
                    okClient = okClient,
                    drmProvider = drmProv,
                    retryPolicy = retryPol,
                    url = activeSource.url,
                    userAgent = activeSource.userAgent,
                    headers = activeHeaders,
                    drmScheme = activeSource.drmScheme.takeIf { it.isNotBlank() },
                    drmLicenseUri = activeSource.drmLicenseUri,
                    manifestType = activeSource.manifestType.takeIf { it.isNotBlank() },
                )

                if (seq != playSequence.get()) return@execute

                mainHandler.post {
                    if (seq != playSequence.get()) return@post
                    _streamFormat.value = built.streamFormat
                    attachedPlaySequence = seq
                    p.setMediaSource(built.mediaSource)
                    p.prepare()
                    p.playWhenReady = true
                }
            } catch (e: Exception) {
                if (seq != playSequence.get()) return@execute
                android.util.Log.e("Media3Manager", "Worker failed during startSource() (#$seq)!", e)
                mainHandler.post {
                    if (seq != playSequence.get()) return@post
                    handleSourceFailure(0, 0, "Gagal mempersiapkan channel: ${e.message}", seq)
                }
            }
        }
    }

    private fun scheduleBufferingTimeout(seq: Long) {
        bufferingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        if (_currentSourceIndex.value + 1 >= _streamSources.value.size) {
            bufferingTimeoutRunnable = null
            return
        }
        val runnable = Runnable {
            if (seq != playSequence.get()) return@Runnable
            if (_state.value is PlayerState.Loading) {
                android.util.Log.w(
                    "Media3Manager",
                    "Buffering timeout on source #${_currentSourceIndex.value + 1} — switching to backup"
                )
                handleSourceFailure(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    0,
                    "Timeout",
                    seq,
                )
            }
        }
        bufferingTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, 25_000L)
    }

    private fun handleSourceFailure(errorCode: Int, httpCode: Int, detail: String, seq: Long) {
        if (seq != playSequence.get()) return
        cancelPendingTimers()

        val shouldRefreshPlaylist = activePlaylist?.type == com.dinsplayer.app.data.models.PlaylistType.M3U_URL &&
            playlistRefreshAttempts < MAX_PLAYLIST_REFRESH_ATTEMPTS &&
            isTokenOrAuthFailure(errorCode, httpCode)
        val pContext = appContext
        if (shouldRefreshPlaylist && pContext != null) {
            playlistRefreshAttempts++
            val currentSources = _streamSources.value
            _state.value = PlayerState.Loading
            _fallbackStatus.value = com.dinsplayer.app.core.i18n.S.fmtRetryingStream(1, 1)
            playExecutor.execute {
                val refreshedSources = refreshActiveChannelFromPlaylist(pContext)
                if (seq != playSequence.get()) return@execute
                val changed = hasRefreshedStreamData(currentSources, refreshedSources)
                mainHandler.post {
                    if (seq != playSequence.get()) return@post
                    if (changed && !refreshedSources.isNullOrEmpty()) {
                        _streamSources.value = refreshedSources
                        drmRetryCount = 0
                        startSource(0)
                    } else {
                        applyFallbackPolicyDecision(errorCode, detail, seq)
                    }
                }
            }
            return
        }

        applyFallbackPolicyDecision(errorCode, detail, seq)
    }

    private fun applyFallbackPolicyDecision(errorCode: Int, detail: String, seq: Long) {
        if (seq != playSequence.get()) return
        val p = player ?: return
        val sources = _streamSources.value
        val curIdx = _currentSourceIndex.value
        val strings = com.dinsplayer.app.core.i18n.S

        when (StreamFallbackPolicy.decide(errorCode, curIdx, sources.size, drmRetryCount)) {
            FallbackAction.REPREPARE_LIVE_WINDOW -> {
                android.util.Log.w("Media3Manager", "Live stream behind window, re-preparing...")
                p.seekToDefaultPosition()
                p.prepare()
                p.play()
            }
            FallbackAction.RETRY_SAME_SOURCE -> {
                drmRetryCount++
                _state.value = PlayerState.Loading
                _fallbackStatus.value = strings.fmtRetryingStream(
                    drmRetryCount,
                    StreamFallbackPolicy.MAX_TRANSIENT_DRM_RETRIES,
                )
                val retryRunnable = Runnable {
                    if (seq != playSequence.get()) return@Runnable
                    startSource(curIdx)
                }
                pendingFallbackRunnable = retryRunnable
                mainHandler.postDelayed(retryRunnable, 1500L)
            }
            FallbackAction.SWITCH_NEXT_SOURCE -> {
                drmRetryCount = 0
                val nextIdx = curIdx + 1
                _state.value = PlayerState.Loading
                _fallbackStatus.value = strings.fmtSwitchingBackupServer(curIdx + 1, nextIdx + 1)
                val switchRunnable = Runnable {
                    if (seq != playSequence.get()) return@Runnable
                    startSource(nextIdx)
                }
                // Assign before p.stop() so its synchronous STATE_IDLE callback does not flash Idle.
                pendingFallbackRunnable = switchRunnable
                p.stop()
                mainHandler.postDelayed(switchRunnable, 1200L)
            }
            FallbackAction.FAIL_ALL -> {
                playSequence.incrementAndGet()
                _fallbackStatus.value = ""
                _state.value = PlayerState.Error(
                    if (sources.size > 1) "${strings.allServersFailed}\n($detail)" else detail
                )
            }
        }
    }

    fun pause()  { player?.pause() }
    fun resume() { player?.play() }

    fun stop() {
        playSequence.incrementAndGet()
        playlistRefreshAttempts = 0
        cancelPendingTimers()
        player?.let {
            it.stop()
            // seekTo(0) on a live stream lands outside the moving live window and
            // re-prepare then fails with BEHIND_LIVE_WINDOW. Default position handles both.
            it.seekToDefaultPosition()
        }
        // Keep the URL/title around and the player's retry path will re-prepare a file
        // that may already be deleted from disk. Clear them so Idle really means idle.
        _currentUrl.value = ""
        _currentTitle.value = ""
        _streamSources.value = emptyList()
        _currentSourceIndex.value = 0
        _fallbackStatus.value = ""
        _state.value = PlayerState.Idle
    }

    fun getPlayer(): ExoPlayer? = player

    fun launchPlayer(context: android.content.Context) {
        val intent = android.content.Intent(context, com.dinsplayer.app.features.player.PlayerActivity::class.java)
        // Gunakan NEW_TASK | SINGLE_TOP agar tidak membuat double activity jika sudah jalan
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(intent)
    }

    fun setAudioSyncMs(offsetMs: Long) {
        audioOffsetProcessor.offsetMs = offsetMs.coerceIn(-500L, 500L)
        // The processor recomputes its target every queueInput() call, so a live slider drag
        // converges on the new offset without re-preparing the stream.
    }

    /** Rebuilds the idle ExoPlayer so updated buffer presets apply without an app restart. */
    fun applyBufferPresetIfIdle() {
        mainHandler.post {
            val ctx = appContext ?: return@post
            if (player == null) return@post
            if (activeBufferPreset == com.dinsplayer.app.data.PlayerSettings.bufferPreset) return@post
            if (_state.value != PlayerState.Idle) return@post
            release()
            init(ctx)
        }
    }

    fun release() {
        playSequence.incrementAndGet()
        attachedPlaySequence = 0L
        playlistRefreshAttempts = 0
        activePlaylist = null
        cancelPendingTimers()
        player?.release()
        player = null
        (baseDrmProvider as? BoundedDrmSessionManagerProvider)?.releaseAll()
        baseOkHttpClient = null
        baseDrmProvider = null
        baseRetryPolicy = null
        appContext = null
        activeBufferPreset = -1
        _streamSources.value = emptyList()
        _currentSourceIndex.value = 0
        _fallbackStatus.value = ""
        _state.value = PlayerState.Idle
    }
}

