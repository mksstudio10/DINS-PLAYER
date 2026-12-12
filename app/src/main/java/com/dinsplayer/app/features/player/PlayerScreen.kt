package com.dinsplayer.app.features.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.onFocusChanged
import com.dinsplayer.app.features.mobile.tvFocusRing
import com.dinsplayer.app.features.mobile.tvMarquee
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.edit
import androidx.media3.exoplayer.video.spherical.SphericalGLSurfaceView
import androidx.media3.exoplayer.video.spherical.applyVrMode
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import android.text.Layout
import android.graphics.Typeface
import com.dinsplayer.app.core.player.Media3Manager
import com.dinsplayer.app.features.multistream.MultiPlayerActivity
import com.dinsplayer.app.data.KEY_AUDIO_SYNC
import com.dinsplayer.app.data.KEY_BUFFER_SIZE
import com.dinsplayer.app.data.KEY_HW_DECODING
import com.dinsplayer.app.data.KEY_INITIAL_SETUP_DONE
import com.dinsplayer.app.data.KEY_SEEN_TUTORIAL_TABS
import com.dinsplayer.app.data.settingsDataStore
import com.dinsplayer.app.features.onboarding.ScreenTutorialDialog
import com.dinsplayer.app.features.onboarding.TutorialTarget
import com.dinsplayer.app.features.onboarding.markAllTutorialsSeen
import com.dinsplayer.app.features.onboarding.markTutorialSeen
import com.dinsplayer.app.features.onboarding.shouldShowPlayerTutorial
import com.dinsplayer.app.data.models.PlayerState
import com.dinsplayer.app.data.models.StreamSource
import com.dinsplayer.app.ui.theme.AccentBlue
import com.dinsplayer.app.ui.theme.BgDialog
import com.dinsplayer.app.ui.theme.ElectricBlue
import com.dinsplayer.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational

@Composable
fun PlayerScreen(
    title: String = "",
    isPipMode: Boolean = false,
    onBack: () -> Unit,
) {
    val playerState by Media3Manager.state.collectAsState()
    val context = LocalContext.current
    val activity = context as? androidx.activity.ComponentActivity

    // Handle system back button to prevent closing the whole app
    BackHandler {
        // Reset orientation before leaving player
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onBack()
    }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var showControls     by remember { mutableStateOf(true) }
    var showSettings     by remember { mutableStateOf(false) }
    var showChannelMenu  by remember { mutableStateOf(false) }
    var showVrDialog     by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var currentVrMode    by remember { mutableStateOf(VrMode.NORMAL) }
    var isLocked         by remember { mutableStateOf(false) }
    var showUnlock       by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isScrubbing      by remember { mutableStateOf(false) }
    var seekAnimation    by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // Pair(isForward, text)
    val latestIsPipMode  by androidx.compose.runtime.rememberUpdatedState(isPipMode)

    // Entering PiP must drop the overlay and exit VR GL surfaces so video never freezes on ON_PAUSE.
    LaunchedEffect(isPipMode) {
        if (isPipMode) {
            showControls = false
            showChannelMenu = false
            showSettings = false
            showVrDialog = false
            showServerDialog = false
            if (currentVrMode != VrMode.NORMAL) {
                currentVrMode = VrMode.NORMAL
            }
        }
    }

    val qScrollState     = rememberScrollState()
    var activeTab        by remember { mutableIntStateOf(0) }

    var duration         by remember { mutableLongStateOf(0L) }
    var isLive           by remember { mutableStateOf(false) }
    var isMuted          by remember { mutableStateOf(false) }
    
    val configuration    = LocalConfiguration.current
    val isLandscape      = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val isTv             = remember(context) {
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)
            ?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val pm = context.packageManager
        uiMode ||
            pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) ||
            !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
    }
    
    // Aspect ratio cycles: FIT → FILL → ZOOM
    val aspectRatioCycle = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
    )
    val aspectRatioLabels = listOf("Fit", "Fill", "Zoom")
    var aspectRatioIndex by remember { mutableIntStateOf(0) }
    // Read channels and active channel from shared state
    val channels by Media3Manager.activeChannels.collectAsState()
    val activeChannelId by Media3Manager.activeChannelId.collectAsState()
    val streamFormat by Media3Manager.streamFormat.collectAsState()
    val streamSources by Media3Manager.streamSources.collectAsState()
    val currentSourceIndex by Media3Manager.currentSourceIndex.collectAsState()
    val fallbackStatus by Media3Manager.fallbackStatus.collectAsState()
    val isPlaylistProtected by Media3Manager.isActivePlaylistProtected.collectAsState()
    
    val epgData by com.dinsplayer.app.core.epg.EpgManager.epgData.collectAsState()
    val normalizedIndex by com.dinsplayer.app.core.epg.EpgManager.normalizedIndex.collectAsState()
    
    val activeChannel = remember(activeChannelId, channels) { channels.find { it.id == activeChannelId } }
    val isLiveTvMultiEligible = channels.isNotEmpty() &&
        activeChannelId.isNotBlank() &&
        activeChannel != null &&
        !activeChannel.groupTitle.equals("Lokal", ignoreCase = true) &&
        !com.dinsplayer.app.core.player.isVodUrl(activeChannel.url)
    val openMultiViewFromPlayer: () -> Unit = {
        MultiPlayerActivity.launch(
            context = context,
            initialChannelIds = listOf(activeChannelId),
            autoPickSlot = 1,
        )
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onBack()
    }
    
    var epgNowTrigger by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(30_000L)
            epgNowTrigger = System.currentTimeMillis() / 60_000L
        }
    }
    
    val currentAndNextEpg = remember(epgData, normalizedIndex, activeChannel, epgNowTrigger) {
        if (activeChannel != null) {
            val programs = com.dinsplayer.app.core.epg.EpgManager
                .resolve(activeChannel.tvgId, activeChannel.name, epgData, normalizedIndex)
                ?: emptyList()

            val nowMillis = System.currentTimeMillis()
            com.dinsplayer.app.core.epg.EpgManager.findCurrentAndNext(programs, nowMillis)
        } else Pair(null, null)
    }
    val currentEpg = currentAndNextEpg.first
    val nextEpg = currentAndNextEpg.second
    val timeFormat = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }

    val currentChannelIndex = remember(activeChannelId, channels) {
        channels.indexOfFirst { it.id == activeChannelId }
    }

    val playChannel: (ChannelItem) -> Unit = { ch ->
        Media3Manager.setActiveChannelId(ch.id)
        Media3Manager.playSources(
            sources = ch.resolvedSources(),
            title   = ch.name,
        )
    }

    val playNextChannel: () -> Unit = {
        if (channels.isNotEmpty()) {
            val nextIdx = if (currentChannelIndex in 0 until channels.size - 1) currentChannelIndex + 1 else 0
            playChannel(channels[nextIdx])
        }
    }

    val playPrevChannel: () -> Unit = {
        if (channels.isNotEmpty()) {
            val prevIdx = if (currentChannelIndex > 0) currentChannelIndex - 1 else channels.size - 1
            playChannel(channels[prevIdx])
        }
    }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val nextChannelFocusRequester = remember { FocusRequester() }
    val menuFocusRequester = remember { FocusRequester() }
    val errorRetryFocusRequester = remember { FocusRequester() }
    val unlockFocusRequester = remember { FocusRequester() }
    val primaryControlsFocusRequester: () -> FocusRequester = {
        if (playerState is PlayerState.Error && channels.isNotEmpty()) nextChannelFocusRequester else playPauseFocusRequester
    }

    androidx.activity.compose.BackHandler(enabled = isLocked) {
        showUnlock = !showUnlock
        lastInteractionTime = System.currentTimeMillis()
    }

    LaunchedEffect(Unit) {
        rootFocusRequester.requestFocus()
    }

    LaunchedEffect(isLocked, showUnlock) {
        if (isLocked) {
            if (showUnlock) {
                for (delayMs in listOf(40L, 120L, 250L)) {
                    delay(delayMs)
                    if (runCatching { unlockFocusRequester.requestFocus() }.isSuccess) break
                }
            } else {
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) {
            if (!showChannelMenu && !showSettings && !showVrDialog && !showServerDialog && !isLocked) {
                delay(120L)
                try {
                    primaryControlsFocusRequester().requestFocus()
                } catch (_: Exception) {}
            }
        } else if (!showChannelMenu && !showSettings && !showVrDialog && !showServerDialog && !(isLocked && showUnlock)) {
            try {
                rootFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(showChannelMenu, showSettings, showVrDialog, showServerDialog) {
        if (showChannelMenu || showSettings || showVrDialog || showServerDialog) {
            showControls = false
        } else {
            delay(100L)
            try {
                if (showControls) {
                    primaryControlsFocusRequester().requestFocus()
                } else {
                    rootFocusRequester.requestFocus()
                }
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(playerState, channels.isNotEmpty()) {
        if (playerState is PlayerState.Error) {
            if (channels.isNotEmpty() && !showChannelMenu && !showSettings && !showVrDialog && !showServerDialog && !isLocked) {
                showControls = true
                for (delayMs in listOf(120L, 220L, 380L)) {
                    delay(delayMs)
                    if (runCatching { nextChannelFocusRequester.requestFocus() }.isSuccess) break
                }
            } else {
                delay(150L)
                runCatching { errorRetryFocusRequester.requestFocus() }
            }
        }
    }

    // PlayerView reference for AspectRatio control
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    val currentTitle by Media3Manager.currentTitle.collectAsState()
    val currentUrl by Media3Manager.currentUrl.collectAsState()

    // Reset deteksi dan mode saat saluran atau URL media berganti
    var is360FromTracks by remember(activeChannelId, currentUrl) { mutableStateOf(false) }
    var videoWidth by remember(activeChannelId, currentUrl) { mutableIntStateOf(16) }
    var videoHeight by remember(activeChannelId, currentUrl) { mutableIntStateOf(9) }

    LaunchedEffect(activeChannelId, currentUrl) {
        currentVrMode = VrMode.NORMAL
    }

    // Evaluasi apakah suatu Format video adalah format 360°/VR
    fun isFormat360(format: androidx.media3.common.Format): Boolean {
        // 1. Proyeksi spherical resmi (Google sv3d / equirectangular projectionData)
        if (format.projectionData != null) return true

        // 2. Stereo mode VR (Top-Bottom, Left-Right, Stereo Mesh)
        // Perhatian: Format non-VR defaultnya adalah Format.NO_VALUE (-1) dan MONO (0)
        val isStereoVr = format.stereoMode == androidx.media3.common.C.STEREO_MODE_TOP_BOTTOM ||
                format.stereoMode == androidx.media3.common.C.STEREO_MODE_LEFT_RIGHT ||
                format.stereoMode == androidx.media3.common.C.STEREO_MODE_STEREO_MESH
        if (isStereoVr) return true

        // 3. Rasio aspek 2:1 presisi equirectangular 360 (misal 3840x1920, 2880x1440, 1920x960)
        if (format.width > 0 && format.height > 0 && format.width >= 1920 && (format.width == 2 * format.height)) {
            return true
        }

        return false
    }

    // Deteksi metadata 360 / stereo VR dari trek video ExoPlayer & tangkap subtitle cues
    DisposableEffect(activeChannelId, currentUrl) {
        val player = Media3Manager.getPlayer()
        fun checkTracks(tracks: androidx.media3.common.Tracks) {
            var has360 = false
            for (group in tracks.groups) {
                if (group.type == androidx.media3.common.C.TRACK_TYPE_VIDEO) {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        if (isFormat360(format)) {
                            has360 = true
                            break
                        }
                    }
                }
                if (has360) break
            }
            is360FromTracks = has360
        }

        fun normalizeCues(cues: List<Cue>): List<Cue> {
            return cues.map { cue ->
                if (cue.text != null) {
                    // Normalisasi semua cue agar selalu terfokus simetris di tengah horizontal
                    cue.buildUpon()
                        .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setPosition(0.5f)
                        .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
                        .build()
                } else {
                    cue
                }
            }
        }

        player?.currentTracks?.let { checkTracks(it) }
        player?.videoSize?.let { size ->
            if (size.width > 0 && size.height > 0) {
                videoWidth = size.width
                videoHeight = size.height
            }
        }
        player?.currentCues?.let {
            playerViewRef?.subtitleView?.setCues(normalizeCues(it.cues))
        }

        val trackListener = object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                checkTracks(tracks)
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    if (videoSize.width >= 1920 && (videoSize.width == 2 * videoSize.height)) {
                        is360FromTracks = true
                    }
                }
            }
            override fun onCues(cueGroup: CueGroup) {
                val normalized = normalizeCues(cueGroup.cues)
                playerViewRef?.subtitleView?.setCues(normalized)
            }
        }
        player?.addListener(trackListener)
        onDispose {
            player?.removeListener(trackListener)
            playerViewRef?.subtitleView?.setCues(emptyList())
        }
    }

    // Heuristik deteksi cerdas jika judul atau URL mengindikasikan video 360/VR
    // (Aman dari bentrok kata resolusi 360p seperti 360p-av1 atau 360p.mp4)
    val vrRegex = remember {
        Regex("""(?i)(360\s*(?:°|deg|degree|panorama)|360\s*[-_]?vr|vr\s*[-_]?360|180\s*[-_]?vr|vr\s*[-_]?180|equirectangular|spherical|\bvr\s*(?:box|mode|video|experience)\b|(?<!\w)vr(?!\w)|(?<!\w)360(?![a-zA-Z0-9]))""")
    }

    val isHeuristic360 = remember(title, currentTitle, activeChannel, currentUrl) {
        val combined = "$title $currentTitle ${activeChannel?.name ?: ""} $currentUrl"
        vrRegex.containsMatchIn(combined)
    }

    val is360Detected = is360FromTracks || isHeuristic360
    val renderSurface = resolveVrRenderSurface(currentVrMode, is360Detected)
    var cinemaViewRef by remember { mutableStateOf<CinemaGLSurfaceView?>(null) }
    var sphericalViewRef by remember { mutableStateOf<SphericalGLSurfaceView?>(null) }

    // Saat kembali ke NORMAL_2D, pastikan PlayerView mendapat player kembali
    LaunchedEffect(renderSurface) {
        Media3Manager.noteVideoSurfaceSwitch()
        if (renderSurface == VrRenderSurface.NORMAL_2D) {
            playerViewRef?.player = Media3Manager.getPlayer()
        }
    }

    DisposableEffect(cinemaViewRef, activity) {
        val view = cinemaViewRef
        val lifecycle = activity?.lifecycle
        if (view != null && lifecycle != null) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> view.onResume()
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> view.onPause()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
            }
        } else {
            onDispose {}
        }
    }

    DisposableEffect(sphericalViewRef, activity) {
        val view = sphericalViewRef
        val lifecycle = activity?.lifecycle
        if (view != null && lifecycle != null) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> view.onResume()
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> view.onPause()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
            }
        } else {
            onDispose {}
        }
    }

    val scope = rememberCoroutineScope()
    val playerPrefsFlow = remember(context) {
        context.settingsDataStore.data
            .map { prefs ->
                Pair(
                    prefs[KEY_INITIAL_SETUP_DONE] ?: false,
                    prefs[KEY_SEEN_TUTORIAL_TABS] ?: emptySet(),
                )
            }
            .distinctUntilChanged()
    }
    val playerPrefsSnapshot by playerPrefsFlow.collectAsState(initial = null)
    val seenTutorialTabs = playerPrefsSnapshot?.second ?: emptySet()
    val showPlayerTutorial = shouldShowPlayerTutorial(
        prefsLoaded = playerPrefsSnapshot != null,
        initialSetupDone = playerPrefsSnapshot?.first ?: false,
        seenKeys = seenTutorialTabs,
        isPipMode = isPipMode,
        hasBlockingOverlay = showChannelMenu || showSettings || showVrDialog || showServerDialog || isLocked,
    )

    LaunchedEffect(showPlayerTutorial) {
        if (!showPlayerTutorial && !showChannelMenu && !showSettings && !showVrDialog && !showServerDialog) {
            delay(100L)
            try {
                if (showControls) {
                    primaryControlsFocusRequester().requestFocus()
                } else {
                    rootFocusRequester.requestFocus()
                }
            } catch (_: Exception) {}
        }
    }

    // Hide system bars (status + nav) in fullscreen/landscape; restore in portrait
    DisposableEffect(isLandscape) {
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            if (isLandscape) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            // Restore bars when leaving PlayerScreen
            val w = activity?.window ?: return@onDispose
            WindowInsetsControllerCompat(w, w.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Auto-hide controls or unlock button after 3.5 seconds of no interaction
    LaunchedEffect(showControls, showUnlock, lastInteractionTime, showPlayerTutorial, isScrubbing, playerState) {
        if ((showControls || showUnlock) && !isScrubbing && playerState !is PlayerState.Error) {
            delay(3500L)
            if (!isScrubbing && !showSettings && !showChannelMenu && !showPlayerTutorial && playerState !is PlayerState.Error) {
                showControls = false
                showUnlock = false
            }
        }
    }
    
    // Auto-hide seek animation
    LaunchedEffect(seekAnimation) {
        if (seekAnimation != null) {
            delay(800L)
            seekAnimation = null
        }
    }

    // Track live vs VOD status cleanly; VOD seek progress polls only inside PlayerVodSeekBar when controls are visible.
    LaunchedEffect(showControls) {
        while (coroutineContext.isActive) {
            val player = Media3Manager.getPlayer()
            if (player != null) {
                val live = player.isCurrentMediaItemLive
                isLive = live
                duration = if (live) 0L else player.duration.coerceAtLeast(0L)
            }
            delay(if (showControls) 1000L else 2500L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    lastInteractionTime = System.currentTimeMillis()

                    when {
                        showVrDialog -> {
                            if (event.key == Key.Back || event.key == Key.Escape) {
                                showVrDialog = false
                                return@onPreviewKeyEvent true
                            }
                            return@onPreviewKeyEvent false
                        }
                        showSettings -> {
                            if (event.key == Key.Back || event.key == Key.Escape) {
                                showSettings = false
                                activeTab = 0
                                return@onPreviewKeyEvent true
                            }
                            return@onPreviewKeyEvent false
                        }
                        showChannelMenu -> {
                            if (event.key == Key.Back || event.key == Key.Escape) {
                                showChannelMenu = false
                                return@onPreviewKeyEvent true
                            }
                            return@onPreviewKeyEvent false
                        }
                        isLocked -> {
                            if (!showUnlock) {
                                showUnlock = true
                                lastInteractionTime = System.currentTimeMillis()
                                return@onPreviewKeyEvent true
                            }
                            when (event.key) {
                                Key.DirectionCenter, Key.Enter -> {
                                    isLocked = false
                                    showUnlock = false
                                    showControls = true
                                    lastInteractionTime = System.currentTimeMillis()
                                    return@onPreviewKeyEvent true
                                }
                                Key.Back, Key.Escape -> {
                                    showUnlock = false
                                    return@onPreviewKeyEvent true
                                }
                                else -> {
                                    lastInteractionTime = System.currentTimeMillis()
                                    runCatching { unlockFocusRequester.requestFocus() }
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                        !showControls -> {
                            when (event.key) {
                                Key.DirectionCenter, Key.Enter -> {
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.DirectionUp -> {
                                    showChannelMenu = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.DirectionDown -> {
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.DirectionLeft -> {
                                    if (!isLive && duration > 0) {
                                        val p = Media3Manager.getPlayer()
                                        if (p != null) {
                                            val newPos = (p.currentPosition - 10_000L).coerceAtLeast(0L)
                                            p.seekTo(newPos)
                                            seekAnimation = Pair(false, "-10s")
                                        }
                                    } else {
                                        playPrevChannel()
                                    }
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.DirectionRight -> {
                                    if (!isLive && duration > 0) {
                                        val p = Media3Manager.getPlayer()
                                        if (p != null) {
                                            val newPos = (p.currentPosition + 10_000L).coerceAtMost(duration)
                                            p.seekTo(newPos)
                                            seekAnimation = Pair(true, "+10s")
                                        }
                                    } else {
                                        playNextChannel()
                                    }
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.MediaPlay, Key.MediaPause, Key.MediaPlayPause -> {
                                    val isPlaying = playerState is PlayerState.Playing
                                    if (isPlaying) Media3Manager.pause() else Media3Manager.resume()
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.MediaNext, Key.ChannelUp -> {
                                    playNextChannel()
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.MediaPrevious, Key.ChannelDown -> {
                                    playPrevChannel()
                                    showControls = true
                                    return@onPreviewKeyEvent true
                                }
                                Key.Back, Key.Escape -> {
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    onBack()
                                    return@onPreviewKeyEvent true
                                }
                                else -> return@onPreviewKeyEvent false
                            }
                        }
                        else -> {
                            if (event.key == Key.Back || event.key == Key.Escape) {
                                showControls = false
                                return@onPreviewKeyEvent true
                            }
                            if (event.key == Key.MediaPlayPause) {
                                val isPlaying = playerState is PlayerState.Playing
                                if (isPlaying) Media3Manager.pause() else Media3Manager.resume()
                                return@onPreviewKeyEvent true
                            }
                            if (event.key == Key.ChannelUp || event.key == Key.MediaNext) {
                                playNextChannel()
                                return@onPreviewKeyEvent true
                            }
                            if (event.key == Key.ChannelDown || event.key == Key.MediaPrevious) {
                                playPrevChannel()
                                return@onPreviewKeyEvent true
                            }
                            return@onPreviewKeyEvent false
                        }
                    }
                }
                false
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        lastInteractionTime = System.currentTimeMillis()
                        if (showChannelMenu) {
                            showChannelMenu = false
                        } else if (!latestIsPipMode) {
                            if (isLocked) {
                                showUnlock = !showUnlock
                            } else {
                                showControls = !showControls
                                if (showControls) showSettings = false
                            }
                        }
                    },
                    onDoubleTap = { offset ->
                        if (!isLocked && !showChannelMenu && !latestIsPipMode) {
                            lastInteractionTime = System.currentTimeMillis()
                            val player = Media3Manager.getPlayer() ?: return@detectTapGestures
                            if (player.isCurrentMediaItemLive || player.duration == androidx.media3.common.C.TIME_UNSET) return@detectTapGestures

                            val isForward = offset.x > size.width.toFloat() / 2f
                            val seekBy = 10_000L
                            if (isForward) {
                                player.seekTo((player.currentPosition + seekBy).coerceAtMost(player.duration))
                                seekAnimation = Pair(true, "+10s")
                            } else {
                                player.seekTo((player.currentPosition - seekBy).coerceAtLeast(0L))
                                seekAnimation = Pair(false, "-10s")
                            }
                        }
                    }
                )
            }
    ) {
        // Video surface
        val videoHeightFraction by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (showChannelMenu && !isLandscape) 0.35f else 1f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = if (showChannelMenu) 280 else 240,
                easing = if (showChannelMenu) androidx.compose.animation.core.FastOutSlowInEasing else androidx.compose.animation.core.FastOutLinearInEasing
            ),
            label = "videoHeight"
        )
        
        when (renderSurface) {
            VrRenderSurface.NORMAL_2D -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = Media3Manager.getPlayer()
                            useController = false
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            subtitleView?.apply {
                                setUserDefaultStyle()
                                setUserDefaultTextSize()
                                setStyle(
                                    CaptionStyleCompat(
                                        android.graphics.Color.WHITE,
                                        android.graphics.Color.TRANSPARENT,
                                        android.graphics.Color.TRANSPARENT,
                                        CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                        android.graphics.Color.BLACK,
                                        Typeface.DEFAULT_BOLD
                                    )
                                )
                            }
                            playerViewRef = this
                        }
                    },
                    update = { pv ->
                        pv.resizeMode = aspectRatioCycle[aspectRatioIndex]
                        if (pv.player == null) {
                            pv.player = Media3Manager.getPlayer()
                        }
                    },
                    onRelease = { pv ->
                        if (playerViewRef === pv) playerViewRef = null
                        pv.player = null
                    },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .fillMaxHeight(videoHeightFraction)
                )
            }
            VrRenderSurface.SPHERICAL_360 -> {
                AndroidView(
                    factory = { ctx ->
                        SphericalGLSurfaceView(ctx).apply {
                            // Copot player dari PlayerView agar tidak rebutan surface
                            playerViewRef?.player = null
                            // VideoSurfaceListener: begitu GL surface siap, pasang ke player
                            addVideoSurfaceListener(object : SphericalGLSurfaceView.VideoSurfaceListener {
                                override fun onVideoSurfaceCreated(surface: android.view.Surface) {
                                    val p = Media3Manager.getPlayer() ?: return
                                    if (!surface.isValid) return
                                    Media3Manager.noteVideoSurfaceSwitch()
                                    p.setVideoSurface(surface)
                                    // Pasang listener frame setelah surface terpasang
                                    p.setVideoFrameMetadataListener(videoFrameMetadataListener)
                                    p.setCameraMotionListener(cameraMotionListener)
                                }
                                override fun onVideoSurfaceDestroyed(surface: android.view.Surface) {
                                    val p = Media3Manager.getPlayer() ?: return
                                    p.clearVideoFrameMetadataListener(videoFrameMetadataListener)
                                    p.clearCameraMotionListener(cameraMotionListener)
                                    // Only detach our own surface. A no-arg clear here wiped the
                                    // surface that the next renderer had already attached.
                                    p.clearVideoSurface(surface)
                                }
                            })
                            setOnClickListener {
                                lastInteractionTime = System.currentTimeMillis()
                                if (showChannelMenu) {
                                    showChannelMenu = false
                                } else if (!latestIsPipMode) {
                                    if (isLocked) {
                                        showUnlock = !showUnlock
                                    } else {
                                        showControls = !showControls
                                        if (showControls) showSettings = false
                                    }
                                }
                            }
                            applyVrMode(currentVrMode)
                            sphericalViewRef = this
                        }
                    },
                    update = { vrView ->
                        vrView.applyVrMode(currentVrMode)
                    },
                    onRelease = { vrView ->
                        if (sphericalViewRef === vrView) sphericalViewRef = null
                        vrView.onPause()
                    },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .fillMaxHeight(videoHeightFraction)
                )
            }
            VrRenderSurface.CINEMA_THEATER -> {
                AndroidView(
                    factory = { ctx ->
                        CinemaGLSurfaceView(ctx).apply {
                            playerViewRef?.player = null
                            setVideoSurfaceCallback(
                                onCreated = { surface ->
                                    if (surface.isValid) {
                                        Media3Manager.noteVideoSurfaceSwitch()
                                        Media3Manager.getPlayer()?.setVideoSurface(surface)
                                    }
                                },
                                onDestroyed = { surface ->
                                    Media3Manager.getPlayer()?.clearVideoSurface(surface)
                                },
                            )
                            setOnSingleTapListener {
                                lastInteractionTime = System.currentTimeMillis()
                                if (showChannelMenu) {
                                    showChannelMenu = false
                                } else if (!latestIsPipMode) {
                                    if (isLocked) {
                                        showUnlock = !showUnlock
                                    } else {
                                        showControls = !showControls
                                        if (showControls) showSettings = false
                                    }
                                }
                            }
                            applyCinemaMode(currentVrMode)
                            updateVideoAspectRatio(videoWidth, videoHeight)
                            cinemaViewRef = this
                        }
                    },
                    update = { cinemaView ->
                        cinemaViewRef = cinemaView
                        cinemaView.applyCinemaMode(currentVrMode)
                        cinemaView.updateVideoAspectRatio(videoWidth, videoHeight)
                    },
                    onRelease = { cinemaView ->
                        if (cinemaViewRef === cinemaView) cinemaViewRef = null
                        cinemaView.onPause()
                    },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .fillMaxHeight(videoHeightFraction)
                )
            }
        }



        // VR Mode Split-Screen Center Divider (Cinema renders true dual viewports)
        if (currentVrMode == VrMode.VR_SPLIT && renderSurface == VrRenderSurface.CINEMA_THEATER) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(3.dp)
                    .fillMaxHeight(videoHeightFraction)
                    .background(Color.Black)
            )
            if (renderSurface == VrRenderSurface.SPHERICAL_360) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(0.5f)
                        .fillMaxHeight(videoHeightFraction),
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", color = Color.White.copy(alpha = 0.3f), fontSize = 24.sp, fontWeight = FontWeight.Light)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(0.5f)
                        .fillMaxHeight(videoHeightFraction),
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", color = Color.White.copy(alpha = 0.3f), fontSize = 24.sp, fontWeight = FontWeight.Light)
                }
            }
        }

        // Loading overlay
        if (playerState is PlayerState.Loading) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .fillMaxHeight(videoHeightFraction),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = title.ifEmpty { com.dinsplayer.app.core.i18n.S.loading },
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    if (fallbackStatus.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = fallbackStatus,
                            color = ElectricBlue,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    } else if (streamSources.size > 1) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Server ${currentSourceIndex + 1}/${streamSources.size}",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
            }
        }

        // Error overlay
        if (playerState is PlayerState.Error) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .fillMaxHeight(videoHeightFraction),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.ErrorOutline, null, tint = Color.Red, modifier = Modifier.size(48.dp))
                    Text(
                        text = title.ifBlank { activeChannel?.name ?: "Stream" },
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    Text(
                        text = (playerState as PlayerState.Error).message,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = {
                                val ch = activeChannel
                                if (ch != null) {
                                    playChannel(ch)
                                } else {
                                    Media3Manager.retryCurrentChannel()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .tvFocusRing(RoundedCornerShape(10.dp))
                                .focusRequester(errorRetryFocusRequester)
                        ) {
                            Text("Coba Lagi", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = onBack,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(10.dp))
                        ) {
                            Text(com.dinsplayer.app.core.i18n.S.back, color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                }
            }
        }

        // Seek Animation Overlay
        seekAnimation?.let { anim ->
            androidx.compose.animation.AnimatedVisibility(
                visible = true,
                enter = fadeIn(animationSpec = tween(120)),
                exit  = fadeOut(animationSpec = tween(150)),
                modifier = Modifier
                    .align(if (anim.first) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 48.dp)
                    .fillMaxHeight(videoHeightFraction)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        if (anim.first) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(anim.second, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }

        // Lock Screen Unlock Button
        if (isLocked) {
            androidx.compose.animation.AnimatedVisibility(
                visible = showUnlock,
                enter = fadeIn(animationSpec = tween(150)),
                exit  = fadeOut(animationSpec = tween(200)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                var isUnlockFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { 
                        isLocked = false
                        showUnlock = false
                        showControls = true
                        lastInteractionTime = System.currentTimeMillis()
                    },
                    modifier = Modifier
                        .size(68.dp)
                        .focusRequester(unlockFocusRequester)
                        .onFocusChanged { isUnlockFocused = it.isFocused || it.hasFocus }
                        .border(
                            width = if (isUnlockFocused) 2.5.dp else 1.5.dp,
                            color = if (isUnlockFocused) Color.White else AccentBlue.copy(alpha = 0.7f),
                            shape = CircleShape
                        )
                        .clip(CircleShape)
                        .background(
                            if (isUnlockFocused) AccentBlue.copy(alpha = 0.45f)
                            else Color.Black.copy(alpha = 0.72f)
                        )
                ) {
                    Icon(Icons.Filled.LockOpen, "Buka Kunci", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
        }


        // Controls overlay

        AnimatedVisibility(
            visible = showControls && !showChannelMenu && !isLocked,
            enter = fadeIn(animationSpec = tween(180, easing = androidx.compose.animation.core.LinearEasing)),
            exit  = fadeOut(animationSpec = tween(220, easing = androidx.compose.animation.core.LinearEasing)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .fillMaxHeight(videoHeightFraction)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Gradient top scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)
                            )
                        )
                )

                // Gradient bottom scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (is360Detected || currentVrMode != VrMode.NORMAL) 200.dp else 160.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                            )
                        )
                )

                // Top bar: date/time centered
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .align(Alignment.TopCenter),
                ) {
                    // Clock centered (isolated composable so 1s ticks never recompose the full player overlay)
                    PlayerClockText(modifier = Modifier.align(Alignment.Center))
                }

                // LIVE dot (top-left) & Channel Title & EPG Schedule (with '<' button to the left in Portrait mode)
                val displayChannelTitle = title.ifBlank { activeChannel?.name ?: currentTitle }
                val hasChannelInfo = displayChannelTitle.isNotBlank() || isLive || streamFormat.isNotEmpty() || currentEpg != null
                if (!isLandscape || hasChannelInfo) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(start = 12.dp, top = if (isLandscape) 16.dp else 26.dp, end = 16.dp)
                            .fillMaxWidth(if (isLandscape) 0.5f else 0.92f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!isLandscape) {
                            IconButton(
                                onClick = {
                                    Media3Manager.stop()
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    onBack()
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                    .tvFocusRing(CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ChevronLeft,
                                    contentDescription = com.dinsplayer.app.core.i18n.S.back,
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }

                        if (hasChannelInfo) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isLive) {
                                        Box(Modifier.size(7.dp).background(Color.Red, RoundedCornerShape(50)))
                                    }
                                    val liveText = if (isLive) "LIVE" else ""
                                    val serverBadge = if (streamSources.size > 1) "Server ${currentSourceIndex + 1}/${streamSources.size}" else ""
                                    val statusLine = listOf(liveText, streamFormat, serverBadge)
                                        .filter { it.isNotEmpty() }
                                        .joinToString(" • ")
                                    Text(
                                        text = statusLine,
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                // Judul Channel
                                if (displayChannelTitle.isNotBlank()) {
                                    Text(
                                        text = displayChannelTitle,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.tvMarquee()
                                    )
                                }
                                
                                // EPG Sedang Tayang di bawah judul channel
                                if (currentEpg != null) {
                                    val currTime = "${timeFormat.format(java.util.Date(currentEpg.startMillis))}-${timeFormat.format(java.util.Date(currentEpg.stopMillis))}"
                                    Text(
                                        text = "Sedang Tayang: ${currentEpg.title} ($currTime)",
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.tvMarquee()
                                    )
                                    
                                    if (nextEpg != null) {
                                        val nextTime = "${timeFormat.format(java.util.Date(nextEpg.startMillis))}-${timeFormat.format(java.util.Date(nextEpg.stopMillis))}"
                                        Text(
                                            text = "Selanjutnya: ${nextEpg.title} ($nextTime)",
                                            color = Color.White.copy(alpha = 0.7f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.tvMarquee()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom controls — two rows
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Bottom controls: portrait=two rows, landscape=single row
                    val isPlaying  = playerState is PlayerState.Playing
                    val ctrlBg     = Color.White.copy(alpha = 0.14f)
                    val pillBg     = Color.White.copy(alpha = 0.14f)
                    val activeMenuBg = AccentBlue.copy(alpha = 0.25f)
                    val ctrlSize   = 40.dp
                    val iconSize   = 20.dp

                    // VOD progress bar (portrait and landscape, isolated state so 500ms ticks don't recompose parent)
                    if (!isLive && duration > 0) {
                        PlayerVodSeekBar(
                            duration = duration,
                            isScrubbing = isScrubbing,
                            onScrubbingChanged = { isScrubbing = it },
                            onInteraction = { lastInteractionTime = System.currentTimeMillis() },
                        )
                    }

                    if (!isLandscape && (is360Detected || currentVrMode != VrMode.NORMAL)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val modeActive = currentVrMode != VrMode.NORMAL
                            val modeLabel = if (modeActive) {
                                currentVrMode.displayTitle(is360Detected)
                            } else {
                                "360°"
                            }
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (modeActive) AccentBlue.copy(alpha = 0.32f)
                                        else Color.Black.copy(alpha = 0.50f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (modeActive) AccentBlue.copy(alpha = 0.75f)
                                        else Color.White.copy(alpha = 0.20f),
                                        shape = RoundedCornerShape(50),
                                    )
                                    .tvFocusRing(RoundedCornerShape(50))
                                    .clickable { showVrDialog = true }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Vrpano,
                                    contentDescription = "Mode 360 / Bioskop",
                                    tint = if (modeActive) AccentBlue else Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = modeLabel,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (renderSurface == VrRenderSurface.CINEMA_THEATER) {
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.50f))
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.20f),
                                            shape = RoundedCornerShape(50),
                                        )
                                        .tvFocusRing(RoundedCornerShape(50))
                                        .clickable {
                                            cinemaViewRef?.recenterView()
                                            lastInteractionTime = System.currentTimeMillis()
                                        }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CenterFocusStrong,
                                        contentDescription = "Pusatkan Layar",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Pusatkan",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    if (isLandscape) {
                        // LANDSCAPE / TV: single unified row with responsive sizing and tvFocusRing
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                        ) {
                            val compactLs = maxWidth < 740.dp
                            val lsCtrlSize = if (compactLs) 38.dp else 44.dp
                            val lsIconSize = if (compactLs) 19.dp else 22.dp
                            val lsGap = if (compactLs) 6.dp else 10.dp
                            val lsMenuSize = if (compactLs) 42.dp else 48.dp
                            val lsSkipSize = if (compactLs) 40.dp else 46.dp
                            val lsPlaySize = if (compactLs) 48.dp else 56.dp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                // Left: Back (<) + Channel Menu + Server pill + Mode 360/Cinema pill
                                Row(
                                    modifier = Modifier.height(lsPlaySize),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(lsGap),
                                ) {
                                    IconButton(
                                        onClick = {
                                            Media3Manager.stop()
                                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                            onBack()
                                        },
                                        modifier = Modifier
                                            .size(lsCtrlSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                                            .tvFocusRing(CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Filled.ChevronLeft,
                                            contentDescription = com.dinsplayer.app.core.i18n.S.back,
                                            tint = Color.White,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }

                                    IconButton(
                                        onClick = { showChannelMenu = !showChannelMenu },
                                        modifier = Modifier
                                            .size(lsMenuSize)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (showChannelMenu) activeMenuBg else pillBg)
                                            .tvFocusRing(RoundedCornerShape(12.dp))
                                            .focusRequester(menuFocusRequester)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.FormatListBulleted,
                                            contentDescription = "Menu Saluran",
                                            tint = if (showChannelMenu) AccentBlue else Color.White,
                                            modifier = Modifier.size(if (compactLs) 22.dp else 26.dp)
                                        )
                                    }

                                    if (streamSources.size > 1) {
                                        ServerSelectorPillButton(
                                            currentIndex = currentSourceIndex,
                                            totalCount = streamSources.size,
                                            isActive = showServerDialog,
                                            onClick = { showServerDialog = true },
                                        )
                                    }

                                    if (is360Detected || currentVrMode != VrMode.NORMAL) {
                                        val modeActive = currentVrMode != VrMode.NORMAL
                                        Row(
                                            modifier = Modifier
                                                .height(lsCtrlSize)
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    if (modeActive) AccentBlue.copy(alpha = 0.32f)
                                                    else ctrlBg
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (modeActive) AccentBlue.copy(alpha = 0.75f)
                                                    else Color.White.copy(alpha = 0.20f),
                                                    shape = RoundedCornerShape(50),
                                                )
                                                .tvFocusRing(RoundedCornerShape(50))
                                                .clickable { showVrDialog = true }
                                                .padding(horizontal = if (compactLs) 10.dp else 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Vrpano,
                                                contentDescription = "Mode 360 / Bioskop",
                                                tint = if (modeActive) AccentBlue else Color.White,
                                                modifier = Modifier.size(if (compactLs) 16.dp else 18.dp),
                                            )
                                            Text(
                                                text = currentVrMode.compactLabel(is360Detected),
                                                color = Color.White,
                                                fontSize = if (compactLs) 11.sp else 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                // Center: Optional Pusatkan pill directly above Play/Pause + Prev · Play/Pause · Next
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (renderSurface == VrRenderSurface.CINEMA_THEATER) {
                                        Row(
                                            modifier = Modifier
                                                .height(32.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.Black.copy(alpha = 0.50f))
                                                .border(
                                                    width = 1.dp,
                                                    color = Color.White.copy(alpha = 0.20f),
                                                    shape = RoundedCornerShape(50),
                                                )
                                                .tvFocusRing(RoundedCornerShape(50))
                                                .clickable {
                                                    cinemaViewRef?.recenterView()
                                                    lastInteractionTime = System.currentTimeMillis()
                                                }
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CenterFocusStrong,
                                                contentDescription = "Pusatkan Layar",
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = "Pusatkan",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.height(lsPlaySize),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(if (compactLs) 10.dp else 14.dp),
                                    ) {
                                        IconButton(
                                            onClick = playPrevChannel,
                                            modifier = Modifier
                                                .size(lsSkipSize)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (channels.isNotEmpty()) pillBg else pillBg.copy(alpha = 0.5f))
                                                .tvFocusRing(RoundedCornerShape(12.dp))
                                        ) {
                                            Icon(
                                                Icons.Filled.SkipPrevious,
                                                contentDescription = "Saluran Sebelumnya",
                                                tint = Color.White.copy(alpha = if (channels.isNotEmpty()) 1f else 0.4f),
                                                modifier = Modifier.size(if (compactLs) 22.dp else 26.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = { if (isPlaying) Media3Manager.pause() else Media3Manager.resume() },
                                            modifier = Modifier
                                                .size(lsPlaySize)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(pillBg)
                                                .tvFocusRing(RoundedCornerShape(14.dp))
                                                .focusRequester(playPauseFocusRequester)
                                        ) {
                                            if (playerState is PlayerState.Loading) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(24.dp),
                                                    color = Color.White,
                                                    strokeWidth = 2.5.dp
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                    contentDescription = if (isPlaying) com.dinsplayer.app.core.i18n.S.pause else com.dinsplayer.app.core.i18n.S.play,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(if (compactLs) 28.dp else 32.dp)
                                                )
                                            }
                                        }

                                        IconButton(
                                            onClick = playNextChannel,
                                            modifier = Modifier
                                                .size(lsSkipSize)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (channels.isNotEmpty()) pillBg else pillBg.copy(alpha = 0.5f))
                                                .focusRequester(nextChannelFocusRequester)
                                                .tvFocusRing(RoundedCornerShape(12.dp))
                                        ) {
                                            Icon(
                                                Icons.Filled.SkipNext,
                                                contentDescription = "Saluran Berikutnya",
                                                tint = Color.White.copy(alpha = if (channels.isNotEmpty()) 1f else 0.4f),
                                                modifier = Modifier.size(if (compactLs) 22.dp else 26.dp)
                                            )
                                        }
                                    }
                                }

                                // Right: Utilities (Aspect ratio, Lock, PiP, Multi TV, Settings, FullscreenExit)
                                Row(
                                    modifier = Modifier.height(lsPlaySize),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(lsGap),
                                ) {
                                    IconButton(
                                        onClick = { aspectRatioIndex = (aspectRatioIndex + 1) % aspectRatioCycle.size },
                                        modifier = Modifier
                                            .size(lsCtrlSize)
                                            .clip(CircleShape)
                                            .background(ctrlBg)
                                            .tvFocusRing(CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Filled.AspectRatio,
                                            contentDescription = "Rasio: ${aspectRatioLabels[aspectRatioIndex]}",
                                            tint = AccentBlue,
                                            modifier = Modifier.size(lsIconSize)
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            isLocked = true
                                            showControls = false
                                            showUnlock = true
                                            lastInteractionTime = System.currentTimeMillis()
                                        },
                                        modifier = Modifier
                                            .size(lsCtrlSize)
                                            .clip(CircleShape)
                                            .background(ctrlBg)
                                            .tvFocusRing(CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Filled.Lock,
                                            contentDescription = com.dinsplayer.app.core.i18n.S.lockScreen,
                                            tint = Color.White,
                                            modifier = Modifier.size(lsIconSize)
                                        )
                                    }

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                                        IconButton(
                                            onClick = {
                                                try {
                                                    activity?.enterPictureInPictureMode(
                                                        PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                                                    )
                                                } catch (e: Exception) {
                                                    e.printStackTrace()
                                                }
                                            },
                                            modifier = Modifier
                                                .size(lsCtrlSize)
                                                .clip(CircleShape)
                                                .background(ctrlBg)
                                                .tvFocusRing(CircleShape)
                                        ) {
                                            Icon(
                                                Icons.Filled.PictureInPictureAlt,
                                                contentDescription = "PiP",
                                                tint = Color.White,
                                                modifier = Modifier.size(lsIconSize)
                                            )
                                        }
                                    }

                                    // Multi TV - hanya tampil saat Live TV aktif
                                    if (isLiveTvMultiEligible) {
                                        IconButton(
                                            onClick = openMultiViewFromPlayer,
                                            modifier = Modifier
                                                .size(lsCtrlSize)
                                                .clip(CircleShape)
                                                .background(ctrlBg)
                                                .tvFocusRing(CircleShape)
                                        ) {
                                            Icon(
                                                Icons.Filled.Dashboard,
                                                contentDescription = "Multi TV",
                                                tint = Color.White,
                                                modifier = Modifier.size(lsIconSize)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = { showSettings = !showSettings },
                                        modifier = Modifier
                                            .size(lsCtrlSize)
                                            .clip(CircleShape)
                                            .background(ctrlBg)
                                            .tvFocusRing(CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Filled.Settings,
                                            contentDescription = com.dinsplayer.app.core.i18n.S.navSettings,
                                            tint = Color.White,
                                            modifier = Modifier.size(lsIconSize)
                                        )
                                    }

                                    if (!isTv) {
                                        IconButton(
                                            onClick = {
                                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                            },
                                            modifier = Modifier
                                                .size(lsCtrlSize)
                                                .clip(CircleShape)
                                                .background(ctrlBg)
                                                .tvFocusRing(CircleShape)
                                        ) {
                                            Icon(
                                                Icons.Filled.FullscreenExit,
                                                contentDescription = "Keluar Layar Penuh",
                                                tint = Color.White,
                                                modifier = Modifier.size(lsIconSize)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Row 1: utility icons (centered, responsive gap, capped without 360 overflow)
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val compactPortrait = maxWidth < 340.dp
                            val pCtrlSize = if (compactPortrait) 38.dp else ctrlSize
                            val pIconSize = if (compactPortrait) 19.dp else iconSize
                            val pGap = if (compactPortrait) 10.dp else 14.dp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(pGap, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = { aspectRatioIndex = (aspectRatioIndex + 1) % aspectRatioCycle.size },
                                    modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                ) {
                                    Icon(Icons.Filled.AspectRatio, aspectRatioLabels[aspectRatioIndex], tint = AccentBlue, modifier = Modifier.size(pIconSize))
                                }
                                IconButton(
                                    onClick = {
                                        isLocked = true
                                        showControls = false
                                        showUnlock = true
                                        lastInteractionTime = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                ) {
                                    Icon(Icons.Filled.Lock, "Kunci", tint = Color.White, modifier = Modifier.size(pIconSize))
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                                    IconButton(
                                        onClick = {
                                            try {
                                                activity?.enterPictureInPictureMode(
                                                    PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                                                )
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                            }
                                        },
                                        modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                    ) {
                                        Icon(Icons.Filled.PictureInPictureAlt, "PiP", tint = Color.White, modifier = Modifier.size(pIconSize))
                                    }
                                }
                                // Multi TV - hanya tampil saat Live TV aktif
                                if (isLiveTvMultiEligible) {
                                    IconButton(
                                        onClick = openMultiViewFromPlayer,
                                        modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                    ) {
                                        Icon(Icons.Filled.Dashboard, "Multi TV", tint = Color.White, modifier = Modifier.size(pIconSize))
                                    }
                                }
                                IconButton(
                                    onClick = { showSettings = !showSettings },
                                    modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                ) {
                                    Icon(Icons.Filled.Settings, "Setelan", tint = Color.White, modifier = Modifier.size(pIconSize))
                                }
                                if (!isTv) {
                                    IconButton(
                                        onClick = { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE },
                                        modifier = Modifier.size(pCtrlSize).clip(CircleShape).background(ctrlBg).tvFocusRing(CircleShape)
                                    ) {
                                        Icon(Icons.Filled.Fullscreen, "Layar Penuh", tint = Color.White, modifier = Modifier.size(pIconSize))
                                    }
                                }
                            }
                        }
                        
                        Spacer(Modifier.height(16.dp))

                        // Row 2: Menu | Prev · Play · Next
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                        ) {
                            // Menu button on the bottom-left
                            IconButton(
                                onClick = { showChannelMenu = !showChannelMenu },
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (showChannelMenu) activeMenuBg else pillBg)
                                    .focusRequester(menuFocusRequester)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.FormatListBulleted, "Menu", tint = if (showChannelMenu) AccentBlue else Color.White, modifier = Modifier.size(26.dp))
                            }

                            // Prev · Play · Next perfectly centered
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        if (channels.isNotEmpty() && currentChannelIndex > 0) {
                                            playChannel(channels[currentChannelIndex - 1])
                                        }
                                    },
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (channels.isNotEmpty() && currentChannelIndex > 0) pillBg else pillBg.copy(alpha = 0.5f))
                                        .tvFocusRing(RoundedCornerShape(12.dp))
                                ) {
                                    Icon(Icons.Filled.SkipPrevious, "Sebelumnya", tint = Color.White.copy(alpha = if (channels.isNotEmpty() && currentChannelIndex > 0) 1f else 0.4f), modifier = Modifier.size(24.dp))
                                }
                                
                                IconButton(
                                    onClick = { if (isPlaying) Media3Manager.pause() else Media3Manager.resume() },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(pillBg)
                                        .focusRequester(playPauseFocusRequester)
                                        .tvFocusRing(RoundedCornerShape(14.dp))
                                ) {
                                    if (playerState is PlayerState.Loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = Color.White,
                                            strokeWidth = 2.5.dp
                                        )
                                    } else {
                                        Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (isPlaying) "Jeda" else "Putar", tint = Color.White, modifier = Modifier.size(30.dp))
                                    }
                                }
                                
                                IconButton(
                                    onClick = {
                                        if (channels.isNotEmpty() && currentChannelIndex < channels.size - 1) {
                                            playChannel(channels[currentChannelIndex + 1])
                                        }
                                    },
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (channels.isNotEmpty() && currentChannelIndex < channels.size - 1) pillBg else pillBg.copy(alpha = 0.5f))
                                        .focusRequester(nextChannelFocusRequester)
                                        .tvFocusRing(RoundedCornerShape(12.dp))
                                ) {
                                    Icon(Icons.Filled.SkipNext, "Berikutnya", tint = Color.White.copy(alpha = if (channels.isNotEmpty() && currentChannelIndex < channels.size - 1) 1f else 0.4f), modifier = Modifier.size(24.dp))
                                }
                            }

                            if (streamSources.size > 1) {
                                ServerSelectorPillButton(
                                    currentIndex = currentSourceIndex,
                                    totalCount = streamSources.size,
                                    isActive = showServerDialog,
                                    onClick = { showServerDialog = true },
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                )
                            }
                        }

                        // Bottom padding for portrait
                        Spacer(Modifier.height(16.dp))
                    } // end if-else landscape/portrait
                } // end Column
            } // end Box(fillMaxSize) in AnimatedVisibility
        } // end AnimatedVisibility

        // Channel menu overlay (opens when Menu button is pressed)
        PlayerChannelMenu(
            visible         = showChannelMenu,
            channels        = channels,
            // Pass the real id. Deriving it from currentChannelIndex highlighted row 0
            // whenever the playing channel was missing from the list.
            activeChannelId = activeChannelId,
            isLandscape     = isLandscape,
            onChannelClick  = playChannel,
            onDismiss       = { showChannelMenu = false },
        )

        // Quality Selector Dialog
        if (showSettings) {
            val exoPlayer = Media3Manager.getPlayer()

            if (exoPlayer != null) {
                val tabFocusRequesters = remember { List(4) { FocusRequester() } }
                val firstOptionFocusRequester = remember { FocusRequester() }
                val closeSettingsFocusRequester = remember { FocusRequester() }

                LaunchedEffect(Unit) {
                    for (delayMs in listOf(50L, 120L, 250L, 400L)) {
                        delay(delayMs)
                        val targetTab = activeTab.coerceIn(0, 3)
                        if (runCatching { tabFocusRequesters[targetTab].requestFocus() }.isSuccess) {
                            break
                        }
                    }
                }

                LaunchedEffect(activeTab) {
                    qScrollState.scrollTo(0)
                }

                Dialog(
                    onDismissRequest = { showSettings = false; activeTab = 0 },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // Use pointerInput instead of clickable so the backdrop never steals D-pad focus
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    showSettings = false
                                    activeTab = 0
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(min = 320.dp, max = 520.dp)
                                .fillMaxWidth(0.85f)
                                .background(BgDialog, RoundedCornerShape(20.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                                .pointerInput(Unit) {
                                    detectTapGestures { /* consume taps inside dialog panel */ }
                                }
                                .padding(24.dp)
                                .verticalScroll(qScrollState)
                        ) {
                            val videoTracks = exoPlayer.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
                            val audioTracks = exoPlayer.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
                            val textTracks = exoPlayer.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }

                            val videoTrackList = mutableListOf<Triple<androidx.media3.common.TrackGroup, Int, androidx.media3.common.Format>>()
                            videoTracks.forEach { g -> val grp = g.mediaTrackGroup; for (i in 0 until grp.length) videoTrackList.add(Triple(grp, i, grp.getFormat(i))) }

                            val audioTrackList = mutableListOf<Pair<Triple<androidx.media3.common.TrackGroup, Int, androidx.media3.common.Format>, Boolean>>()
                            audioTracks.forEach { g -> val grp = g.mediaTrackGroup; for (i in 0 until grp.length) audioTrackList.add(Pair(Triple(grp, i, grp.getFormat(i)), g.isTrackSelected(i))) }

                            val textTrackList = mutableListOf<Pair<Triple<androidx.media3.common.TrackGroup, Int, androidx.media3.common.Format>, Boolean>>()
                            textTracks.forEach { g -> val grp = g.mediaTrackGroup; for (i in 0 until grp.length) textTrackList.add(Pair(Triple(grp, i, grp.getFormat(i)), g.isTrackSelected(i))) }

                            val currentParams = exoPlayer.trackSelectionParameters
                            val hasVideoOverride = videoTracks.any { currentParams.overrides.containsKey(it.mediaTrackGroup) }
                            val hasAudioOverride = audioTracks.any { currentParams.overrides.containsKey(it.mediaTrackGroup) }
                            val hasTextOverride = textTracks.any { currentParams.overrides.containsKey(it.mediaTrackGroup) }
                            val textDisabled = currentParams.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_TEXT)

                            val currentTabHasOptions = when (activeTab) {
                                0 -> true
                                1 -> audioTrackList.isNotEmpty()
                                2 -> textTrackList.isNotEmpty()
                                3 -> true
                                else -> false
                            }

                            // Header
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Settings, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Pengaturan Kualitas & Audio",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { showSettings = false; activeTab = 0 },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .focusRequester(closeSettingsFocusRequester)
                                        .onPreviewKeyEvent { event ->
                                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                                val targetTab = activeTab.coerceIn(0, 3)
                                                runCatching { tabFocusRequesters[targetTab].requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                            false
                                        }
                                        .tvFocusRing(CircleShape)
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = com.dinsplayer.app.core.i18n.S.close,
                                        tint = Color.White.copy(alpha = 0.75f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            // Tabs
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val tabs = listOf("Video", "Audio", "Subtitle", "Mode VR")
                                tabs.forEachIndexed { index, label ->
                                    val modeColor = AccentBlue
                                    val isSelectedTab = activeTab == index
                                    var isTabFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(tabFocusRequesters[index])
                                            .onFocusChanged { isTabFocused = it.isFocused || it.hasFocus }
                                            .border(
                                                width = if (isTabFocused) 2.5.dp else if (isSelectedTab) 1.dp else 0.dp,
                                                color = if (isTabFocused) Color.White else if (isSelectedTab) modeColor else Color.Transparent,
                                                shape = RoundedCornerShape(9.dp)
                                            )
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                when {
                                                    isTabFocused  -> modeColor.copy(alpha = 0.42f)
                                                    isSelectedTab -> modeColor.copy(alpha = 0.22f)
                                                    else          -> Color.Transparent
                                                }
                                            )
                                            .onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown) {
                                                    when (event.key) {
                                                        Key.DirectionLeft -> {
                                                            if (index > 0) {
                                                                activeTab = index - 1
                                                                runCatching { tabFocusRequesters[index - 1].requestFocus() }
                                                            }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        Key.DirectionRight -> {
                                                            if (index < tabs.lastIndex) {
                                                                activeTab = index + 1
                                                                runCatching { tabFocusRequesters[index + 1].requestFocus() }
                                                            }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        Key.DirectionDown -> {
                                                            if (currentTabHasOptions) {
                                                                runCatching { firstOptionFocusRequester.requestFocus() }
                                                            }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        Key.DirectionUp -> {
                                                            runCatching { closeSettingsFocusRequester.requestFocus() }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        else -> {}
                                                    }
                                                }
                                                false
                                            }
                                            .clickable { activeTab = index }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            color = if (isTabFocused) Color.White else if (isSelectedTab) modeColor else Color.White.copy(alpha = 0.65f),
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelectedTab || isTabFocused) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            @Composable
                            fun TrackOptionRow(
                                label: String,
                                isSelected: Boolean,
                                isFirst: Boolean = false,
                                onClick: () -> Unit
                            ) {
                                var isRowFocused by remember { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .then(if (isFirst) Modifier.focusRequester(firstOptionFocusRequester) else Modifier)
                                        .onFocusChanged { isRowFocused = it.isFocused || it.hasFocus }
                                        .border(
                                            width = if (isRowFocused) 2.5.dp else if (isSelected) 1.dp else 0.dp,
                                            color = if (isRowFocused) Color.White else if (isSelected) AccentBlue.copy(alpha = 0.5f) else Color.Transparent,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            when {
                                                isRowFocused -> AccentBlue.copy(alpha = 0.35f)
                                                isSelected   -> AccentBlue.copy(alpha = 0.18f)
                                                else         -> Color.Transparent
                                            }
                                        )
                                        .onPreviewKeyEvent { event ->
                                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && isFirst) {
                                                val targetTab = activeTab.coerceIn(0, 3)
                                                runCatching { tabFocusRequesters[targetTab].requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                            false
                                        }
                                        .selectable(selected = isSelected, onClick = onClick)
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (isRowFocused) Color.White else if (isSelected) AccentBlue else Color.White.copy(alpha = 0.5f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        label,
                                        color = if (isSelected || isRowFocused) Color.White else Color.White.copy(alpha = 0.78f),
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected || isRowFocused) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            when (activeTab) {
                                0 -> {
                                    TrackOptionRow("Otomatis (ABR)", isSelected = !hasVideoOverride, isFirst = true) {
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO).build()
                                        showSettings = false
                                    }
                                    videoTrackList.forEach { triple ->
                                        val group = triple.first; val trackIndex = triple.second; val format = triple.third
                                        val isSelected = hasVideoOverride && currentParams.overrides[group]?.trackIndices?.contains(trackIndex) == true
                                        val label = buildString { if (format.height > 0) append("${format.height}p"); if (format.bitrate > 0) append(" (${format.bitrate / 1000} kbps)"); if (isEmpty()) append("Track ${trackIndex + 1}") }
                                        TrackOptionRow(label, isSelected) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO).addOverride(androidx.media3.common.TrackSelectionOverride(group, listOf(trackIndex))).build()
                                            showSettings = false
                                        }
                                    }
                                }
                                1 -> {
                                    if (audioTrackList.isNotEmpty()) {
                                        TrackOptionRow("Otomatis (Default)", isSelected = !hasAudioOverride, isFirst = true) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO).build()
                                            showSettings = false
                                        }
                                        audioTrackList.forEach { tuple ->
                                            val group = tuple.first.first; val trackIndex = tuple.first.second; val format = tuple.first.third
                                            val isSelected = if (hasAudioOverride) currentParams.overrides[group]?.trackIndices?.contains(trackIndex) == true else tuple.second
                                            val label = buildString { append(format.language?.uppercase() ?: "Audio ${trackIndex + 1}"); if (format.channelCount > 0) append(" (${format.channelCount}ch)"); if (format.bitrate > 0) append(" · ${format.bitrate / 1000}kbps") }
                                            TrackOptionRow(label, isSelected) {
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO).addOverride(androidx.media3.common.TrackSelectionOverride(group, listOf(trackIndex))).build()
                                                showSettings = false
                                            }
                                        }
                                    } else {
                                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                            Text(com.dinsplayer.app.core.i18n.S.noAudioTracks, color = Color.Gray, fontSize = 14.sp)
                                        }
                                    }
                                }
                                2 -> {
                                    if (textTrackList.isNotEmpty()) {
                                        TrackOptionRow("Nonaktif", isSelected = textDisabled, isFirst = true) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_TEXT).setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
                                            showSettings = false
                                        }
                                        textTrackList.forEach { tuple ->
                                            val group = tuple.first.first; val trackIndex = tuple.first.second; val format = tuple.first.third
                                            val isSelected = !textDisabled && if (hasTextOverride) currentParams.overrides[group]?.trackIndices?.contains(trackIndex) == true else tuple.second
                                            val label = buildString { append(format.language?.uppercase() ?: "Subtitle ${trackIndex + 1}"); if (!format.label.isNullOrBlank()) append(" · ${format.label}") }
                                            TrackOptionRow(label, isSelected) {
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false).clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_TEXT).addOverride(androidx.media3.common.TrackSelectionOverride(group, listOf(trackIndex))).build()
                                                showSettings = false
                                            }
                                        }
                                    } else {
                                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                            Text(com.dinsplayer.app.core.i18n.S.noSubtitles, color = Color.Gray, fontSize = 14.sp)
                                        }
                                    }
                                }
                                3 -> {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (is360Detected) AccentBlue.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                if (is360Detected) Icons.Filled.CheckCircle else Icons.Filled.Info,
                                                contentDescription = null,
                                                tint = if (is360Detected) AccentBlue else Color.White.copy(alpha = 0.6f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                if (is360Detected) "Format 360° terdeteksi otomatis dari stream video."
                                                else "Video 2D standar terdeteksi. Mode VR akan menampilkannya di layar lebar melengkung dalam ruang gelap seperti bioskop.",
                                                color = Color.White.copy(alpha = 0.85f),
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    }

                                    val vrModes = listOf(
                                        VrMode.NORMAL,
                                        VrMode.TOUCH,
                                        VrMode.MOTION,
                                        VrMode.VR_SPLIT,
                                    )
                                    vrModes.forEachIndexed { idx, mode ->
                                        val isSelected = currentVrMode == mode
                                        TrackOptionRow(mode.displayTitle(is360Detected), isSelected, isFirst = idx == 0) {
                                            if (mode == VrMode.VR_SPLIT) {
                                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                            }
                                            currentVrMode = mode
                                            showSettings = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 360° / VR Mode Selection Dialog
        if (showVrDialog) {
            VrModeDialog(
                currentMode = currentVrMode,
                is360Detected = is360Detected,
                onSelectMode = { mode ->
                    if (mode == VrMode.VR_SPLIT) {
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }
                    currentVrMode = mode
                },
                onDismiss = { showVrDialog = false }
            )
        }

        // Backup Server Selector Dialog
        if (showServerDialog && streamSources.size > 1) {
            ServerSelectorDialog(
                sources = streamSources,
                currentIndex = currentSourceIndex,
                hideUrls = isPlaylistProtected,
                onSelectServer = { index ->
                    Media3Manager.switchSource(index)
                    showServerDialog = false
                },
                onDismiss = { showServerDialog = false },
            )
        }

        // First-visit player controls tutorial
        if (showPlayerTutorial) {
            ScreenTutorialDialog(
                target = TutorialTarget.PLAYER,
                onGotIt = {
                    scope.launch {
                        context.settingsDataStore.edit {
                            it[KEY_SEEN_TUTORIAL_TABS] = markTutorialSeen(
                                it[KEY_SEEN_TUTORIAL_TABS] ?: emptySet(),
                                TutorialTarget.PLAYER,
                            )
                        }
                    }
                },
                onSkipAll = {
                    scope.launch {
                        context.settingsDataStore.edit {
                            it[KEY_SEEN_TUTORIAL_TABS] = markAllTutorialsSeen()
                        }
                    }
                },
            )
        }
    } // end outer Box
}

@Composable
private fun ServerSelectorPillButton(
    currentIndex: Int,
    totalCount: Int,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isActive) AccentBlue.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.14f))
            .border(1.dp, if (isActive) AccentBlue else Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .tvFocusRing(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Dns,
            contentDescription = com.dinsplayer.app.core.i18n.S.selectServer,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "S${currentIndex + 1}/$totalCount",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ServerSelectorDialog(
    sources: List<StreamSource>,
    currentIndex: Int,
    hideUrls: Boolean = false,
    onSelectServer: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 120L, 250L, 400L)) {
            delay(delayMs)
            if (runCatching { activeFocusRequester.requestFocus() }.isSuccess) {
                break
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = 460.dp)
                    .fillMaxWidth(0.88f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(BgDialog)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .pointerInput(Unit) { detectTapGestures { /* consume inside panel */ } }
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Dns,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = com.dinsplayer.app.core.i18n.S.selectServer,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .tvFocusRing(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = com.dinsplayer.app.core.i18n.S.close,
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sources.forEachIndexed { index, source ->
                        val isSelected = index == currentIndex
                        var isRowFocused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isSelected) Modifier.focusRequester(activeFocusRequester) else Modifier)
                                .onFocusChanged { isRowFocused = it.isFocused || it.hasFocus }
                                .border(
                                    width = if (isRowFocused) 2.5.dp else 1.dp,
                                    color = if (isRowFocused) Color.White else if (isSelected) AccentBlue else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        isRowFocused -> AccentBlue.copy(alpha = 0.35f)
                                        isSelected   -> AccentBlue.copy(alpha = 0.18f)
                                        else         -> Color.White.copy(alpha = 0.05f)
                                    }
                                )
                                .clickable { onSelectServer(index) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = source.serverName,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected || isRowFocused) FontWeight.Bold else FontWeight.Medium,
                                )
                                Text(
                                    text = if (hideUrls) "Stream VVIP dilindungi" else source.url,
                                    color = Color.White.copy(alpha = 0.5f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = com.dinsplayer.app.core.i18n.S.active,
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VrModeDialog(
    currentMode: VrMode,
    is360Detected: Boolean = false,
    onSelectMode: (VrMode) -> Unit,
    onDismiss: () -> Unit
) {
    val activeModeFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 120L, 250L, 400L)) {
            delay(delayMs)
            if (runCatching { activeModeFocusRequester.requestFocus() }.isSuccess) {
                break
            }
        }
    }

    val modes = remember {
        listOf(
            VrMode.NORMAL to Icons.Filled.Tv,
            VrMode.TOUCH to Icons.Filled.TouchApp,
            VrMode.MOTION to Icons.Filled.ScreenRotation,
            VrMode.VR_SPLIT to Icons.Filled.ViewInAr,
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            val useTwoColumns = maxWidth >= 520.dp
            val maxDialogHeight = (maxHeight - 4.dp).coerceAtLeast(220.dp)

            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = if (useTwoColumns) 640.dp else 460.dp)
                    .fillMaxWidth(if (useTwoColumns) 0.92f else 0.94f)
                    .heightIn(max = maxDialogHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgDialog)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { /* consume taps inside dialog panel */ }
                    }
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                // Pinned header row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(AccentBlue.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Vrpano,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Mode Tampilan & 360°",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ElectricBlue.copy(alpha = 0.16f))
                                    .border(1.dp, ElectricBlue.copy(alpha = 0.32f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (is360Detected) "360° AKTIF" else "MODE BIOSKOP",
                                    color = ElectricBlue,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (is360Detected) {
                                "Format 360° terdeteksi dari stream"
                            } else {
                                "Video 2D tampil di layar lebar melengkung ruang gelap"
                            },
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = com.dinsplayer.app.core.i18n.S.close,
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = Color.White.copy(alpha = 0.08f)
                )

                // Scrollable options body (2-column grid in landscape/TV, vertical list in portrait)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(if (useTwoColumns) 10.dp else 8.dp)
                ) {
                    if (useTwoColumns) {
                        modes.chunked(2).forEach { rowModes ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowModes.forEach { (mode, icon) ->
                                    val isSelected = currentMode == mode
                                    VrModeOptionCard(
                                        mode = mode,
                                        icon = icon,
                                        is360Detected = is360Detected,
                                        isSelected = isSelected,
                                        activeModeFocusRequester = activeModeFocusRequester,
                                        onClick = {
                                            onSelectMode(mode)
                                            onDismiss()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    } else {
                        modes.forEach { (mode, icon) ->
                            val isSelected = currentMode == mode
                            VrModeOptionCard(
                                mode = mode,
                                icon = icon,
                                is360Detected = is360Detected,
                                isSelected = isSelected,
                                activeModeFocusRequester = activeModeFocusRequester,
                                onClick = {
                                    onSelectMode(mode)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VrModeOptionCard(
    mode: VrMode,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    is360Detected: Boolean,
    isSelected: Boolean,
    activeModeFocusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isRowFocused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .then(if (isSelected) Modifier.focusRequester(activeModeFocusRequester) else Modifier)
            .onFocusChanged { isRowFocused = it.isFocused || it.hasFocus }
            .border(
                width = if (isRowFocused) 2.5.dp else if (isSelected) 1.5.dp else 1.dp,
                color = if (isRowFocused) {
                    Color.White
                } else if (isSelected) {
                    AccentBlue
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                shape = RoundedCornerShape(12.dp)
            )
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    isRowFocused -> AccentBlue.copy(alpha = 0.32f)
                    isSelected -> AccentBlue.copy(alpha = 0.16f)
                    else -> Color.White.copy(alpha = 0.04f)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    if (isSelected || isRowFocused) AccentBlue.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f),
                    RoundedCornerShape(9.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (isRowFocused) Color.White else if (isSelected) ElectricBlue else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(19.dp)
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = mode.displayTitle(is360Detected),
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = if (isSelected || isRowFocused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = mode.displayDescription(is360Detected),
                color = if (isRowFocused) Color.White.copy(alpha = 0.9f) else TextSecondary,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Icon(
            imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (isRowFocused) Color.White else if (isSelected) ElectricBlue else Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp)
        )
    }
}
@Composable
private fun PlayerClockText(modifier: Modifier = Modifier) {
    val clockText by produceState(initialValue = "") {
        val days = arrayOf("Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab")
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
        while (coroutineContext.isActive) {
            val now = java.time.LocalDateTime.now()
            val day = days[now.dayOfWeek.value % 7]
            val month = months[now.monthValue - 1]
            value = "%s, %02d %s %04d | %02d:%02d:%02d".format(
                day, now.dayOfMonth, month, now.year,
                now.hour, now.minute, now.second
            )
            delay(1000L)
        }
    }
    Text(
        text = clockText,
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier,
    )
}

@Composable
private fun PlayerVodSeekBar(
    duration: Long,
    isScrubbing: Boolean,
    onScrubbingChanged: (Boolean) -> Unit,
    onInteraction: () -> Unit,
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var optimisticPosMs by remember { mutableLongStateOf(-1L) }
    val currentPosition by produceState(initialValue = 0L, duration, isScrubbing) {
        while (coroutineContext.isActive) {
            val player = Media3Manager.getPlayer()
            if (player != null && !isScrubbing) {
                value = player.currentPosition.coerceAtLeast(0L)
            }
            delay(500L)
        }
    }
    LaunchedEffect(currentPosition) {
        if (optimisticPosMs >= 0L && kotlin.math.abs(currentPosition - optimisticPosMs) < 1500L) {
            optimisticPosMs = -1L
        }
    }
    val basePos = if (optimisticPosMs >= 0L) optimisticPosMs else currentPosition
    val progress = (basePos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val shownFraction = scrubFraction ?: progress
    val shownPositionMs = (shownFraction * duration).toLong()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = formatTime(shownPositionMs),
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier.width(42.dp)
        )
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        Slider(
            value = shownFraction,
            onValueChange = { frac ->
                onScrubbingChanged(true)
                onInteraction()
                scrubFraction = frac
            },
            onValueChangeFinished = {
                val targetFrac = scrubFraction
                if (targetFrac != null) {
                    val targetMs = (targetFrac * duration).toLong()
                    optimisticPosMs = targetMs
                    Media3Manager.getPlayer()?.seekTo(targetMs)
                }
                scrubFraction = null
                onScrubbingChanged(false)
                onInteraction()
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .height(24.dp),
            thumb = {
                androidx.compose.material3.SliderDefaults.Thumb(
                    interactionSource = remember { MutableInteractionSource() },
                    colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = AccentBlue),
                    modifier = Modifier.size(12.dp)
                )
            },
            track = { sliderState ->
                androidx.compose.material3.SliderDefaults.Track(
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        activeTrackColor = AccentBlue,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                    ),
                    sliderState = sliderState,
                    modifier = Modifier.height(3.dp)
                )
            }
        )
        Text(
            text = formatTime(duration),
            color = Color.White,
            fontSize = 11.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.width(42.dp)
        )
    }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000) % 60
    val minutes = (ms / 60000) % 60
    val hours   = ms / 3600000
    return if (hours > 0) String.format("%02d:%02d:%02d", hours, minutes, seconds)
    else String.format("%02d:%02d", minutes, seconds)
}
