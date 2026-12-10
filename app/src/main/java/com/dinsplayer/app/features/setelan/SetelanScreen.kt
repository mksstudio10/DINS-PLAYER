package com.dinsplayer.app.features.setelan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.dinsplayer.app.features.mobile.DpadTextInputGuard
import com.dinsplayer.app.features.mobile.WallpaperMode
import com.dinsplayer.app.features.mobile.tvFocusRing
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type


import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.filled.Language
import androidx.datastore.preferences.core.edit
import com.dinsplayer.app.core.epg.EpgManager
import com.dinsplayer.app.core.epg.EpgUrlStatus
import com.dinsplayer.app.core.epg.EpgUrlValidator
import com.dinsplayer.app.core.i18n.AppLanguage
import com.dinsplayer.app.core.i18n.AppLocaleState
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.core.player.Media3Manager
import com.dinsplayer.app.core.schedule.PowerScheduleConfig
import com.dinsplayer.app.core.schedule.ScheduleMode
import com.dinsplayer.app.core.schedule.ScheduleType
import com.dinsplayer.app.core.schedule.SleepOffAction
import com.dinsplayer.app.core.schedule.SleepScheduleManager
import com.dinsplayer.app.core.schedule.formatDateDmy
import com.dinsplayer.app.core.schedule.formatRemainingMillis
import com.dinsplayer.app.core.schedule.formatTimeHm
import com.dinsplayer.app.data.KEY_APP_LANGUAGE
import com.dinsplayer.app.data.KEY_AUDIO_SYNC
import com.dinsplayer.app.data.KEY_BUFFER_SIZE
import com.dinsplayer.app.data.KEY_EPG_URLS
import com.dinsplayer.app.data.KEY_HW_DECODING
import com.dinsplayer.app.data.KEY_INITIAL_SETUP_DONE
import com.dinsplayer.app.data.KEY_SCHEDULE_OFF_RAW
import com.dinsplayer.app.data.KEY_SCHEDULE_ON_RAW
import com.dinsplayer.app.data.KEY_SEEN_TUTORIAL_TABS
import com.dinsplayer.app.data.KEY_SLEEP_OFF_ACTION
import com.dinsplayer.app.data.KEY_THEME_CUSTOM_ARGB
import com.dinsplayer.app.data.KEY_THEME_PRESET
import com.dinsplayer.app.data.KEY_WALLPAPER_CUSTOM_REV
import com.dinsplayer.app.data.KEY_WALLPAPER_CUSTOM_URI
import com.dinsplayer.app.data.KEY_WALLPAPER_MODE
import com.dinsplayer.app.data.PlayerSettings
import com.dinsplayer.app.data.settingsDataStore
import com.dinsplayer.app.features.mobile.localizedHint
import com.dinsplayer.app.features.mobile.localizedLabel
import com.dinsplayer.app.ui.theme.*
import kotlinx.coroutines.launch

// Hosted static Privacy Policy URL
private const val PRIVACY_POLICY_URL = "https://terms-and-conditions.mkspro.my.id/"
private const val COMMUNITY_TELEGRAM_URL = "https://t.me/+77Gg3y8Ex_FhZTFh"

@Composable
fun SetelanScreen(
    firstFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ds = context.settingsDataStore

    val localFirstFocusRequester = remember { FocusRequester() }
    val effectiveFirstFocusRequester = firstFocusRequester ?: localFirstFocusRequester


    val prefs by ds.data.collectAsState(initial = null)
    val hwDecoding = prefs?.get(KEY_HW_DECODING) ?: true
    val bufferSize = prefs?.get(KEY_BUFFER_SIZE) ?: 1
    val audioSync = prefs?.get(KEY_AUDIO_SYNC) ?: 0f
    val wallpaperMode = WallpaperMode.fromKey(prefs?.get(KEY_WALLPAPER_MODE))
    val customWallpaper = prefs?.get(KEY_WALLPAPER_CUSTOM_URI)
    val themePresetKey = prefs?.get(KEY_THEME_PRESET) ?: ThemePreset.BLUE.key
    val customThemeArgb = prefs?.get(KEY_THEME_CUSTOM_ARGB) ?: ThemePreset.BLUE.argb

    val pickWallpaper = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Without a persisted grant the URI dies with the process and the wallpaper silently
        // reverts to the bundled set on the next launch. Not every provider that answers
        // OpenDocument supports persistence, so a refusal must not lose the pick.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        scope.launch {
            ds.edit {
                it[KEY_WALLPAPER_CUSTOM_URI] = uri.toString()
                it[KEY_WALLPAPER_MODE] = WallpaperMode.CUSTOM.key
                // Re-picking the same URI leaves the string unchanged, so the wallpaper's
                // failure flag would never reset. The counter forces the retry.
                it[KEY_WALLPAPER_CUSTOM_REV] = (it[KEY_WALLPAPER_CUSTOM_REV] ?: 0) + 1
            }
        }
    }

    // Android TV images often ship without a document picker; launch() then throws
    // ActivityNotFoundException and takes the whole app down.
    val launchWallpaperPicker: () -> Unit = {
        try {
            pickWallpaper.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                context,
                S.noPhotoPickerToast,
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    val bufferLabels = remember(S) {
        listOf(
            S.fmtBufferSeconds(16),
            S.fmtBufferSeconds(32),
            S.fmtBufferSeconds(64),
        )
    }
    val currentLanguage = remember(prefs?.get(KEY_APP_LANGUAGE)) {
        AppLanguage.fromCode(prefs?.get(KEY_APP_LANGUAGE))
    }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showEpgDialog by remember { mutableStateOf(false) }
    var showTosDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showCommunityDialog by remember { mutableStateOf(false) }
    var showCustomThemeDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }

    val sleepEndEpochMs by SleepScheduleManager.sleepEndEpochMs.collectAsState()
    var audioSyncDraft by remember(audioSync) { mutableFloatStateOf(audioSync) }
    val sleepOffAction = remember(prefs?.get(KEY_SLEEP_OFF_ACTION)) {
        SleepOffAction.fromKey(prefs?.get(KEY_SLEEP_OFF_ACTION))
    }
    val scheduleOnConfig = remember(prefs?.get(KEY_SCHEDULE_ON_RAW)) {
        PowerScheduleConfig.deserialize(prefs?.get(KEY_SCHEDULE_ON_RAW), defaultHour = 7, defaultMinute = 0)
    }
    val scheduleOffConfig = remember(prefs?.get(KEY_SCHEDULE_OFF_RAW)) {
        PowerScheduleConfig.deserialize(prefs?.get(KEY_SCHEDULE_OFF_RAW), defaultHour = 23, defaultMinute = 0)
    }

    val appVersion = remember(context) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "1.0.1"
        } catch (_: Exception) { "1.0.1" }
    }

    val epgUrlsPref = prefs?.get(KEY_EPG_URLS)
    val epgUrls = remember(epgUrlsPref) {
        epgUrlsPref?.toList() ?: EpgManager.defaultUrls
    }
    val epgStatuses by EpgManager.urlStatuses.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // App Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = S.settingsTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        fontSize = 22.sp
                    )
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = S.settingsSubtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 13.sp)
                )
            }
        }

        // Settings Content List
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Group 1: Pemutaran & Video
            SettingsGroup(title = S.groupPlayback) {
                SettingSwitchRow(
                    icon = Icons.Filled.Memory,
                    title = S.hwAccelTitle,
                    subtitle = if (hwDecoding) S.hwAccelOnSub else S.hwAccelOffSub,
                    checked = hwDecoding,
                    onCheckedChange = { v ->
                        PlayerSettings.updateHwDecode(v)
                        scope.launch { ds.edit { it[KEY_HW_DECODING] = v } }
                    },
                    modifier = Modifier.focusRequester(effectiveFirstFocusRequester)
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                SettingSliderRow(
                    icon = Icons.Filled.Speed,
                    title = S.bufferTitle,
                    subtitle = S.bufferSub,
                    valueText = bufferLabels[bufferSize.coerceIn(0, 2)],
                    sliderValue = bufferSize.toFloat(),
                    valueRange = 0f..2f,
                    steps = 1,
                    stepDelta = 1f,
                    onValueChange = { v ->
                        val intVal = v.toInt().coerceIn(0, 2)
                        if (intVal != bufferSize) {
                            PlayerSettings.updateBuffer(intVal)
                            scope.launch { ds.edit { it[KEY_BUFFER_SIZE] = intVal } }
                        }
                    }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                SettingSliderRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = S.audioSyncTitle,
                    subtitle = S.audioSyncSub,
                    valueText = if (audioSyncDraft == 0f) S.normal else "${audioSyncDraft.toInt()} ms",
                    sliderValue = audioSyncDraft,
                    valueRange = -500f..500f,
                    steps = 0,
                    stepDelta = 25f,
                    showReset = audioSyncDraft != 0f,
                    onReset = {
                        audioSyncDraft = 0f
                        PlayerSettings.updateAudioSync(0L)
                        Media3Manager.setAudioSyncMs(0L)
                        scope.launch { ds.edit { it[KEY_AUDIO_SYNC] = 0f } }
                    },
                    onValueChange = { v ->
                        val snapped = kotlin.math.round(v / 25f) * 25f
                        audioSyncDraft = snapped
                        PlayerSettings.updateAudioSync(snapped.toLong())
                        Media3Manager.setAudioSyncMs(snapped.toLong())
                    },
                    onValueChangeFinished = {
                        val persisted = audioSyncDraft
                        scope.launch { ds.edit { it[KEY_AUDIO_SYNC] = persisted } }
                    },
                )
            }

            // Group 1b: Mode Sleep & Jadwal Hidup/Mati
            val schedStrings = S.sleepSchedule
            SettingsGroup(title = schedStrings.groupSleepSchedule) {
                SleepModeSettingRow(
                    sleepEndEpochMs = sleepEndEpochMs,
                    onClick = { showSleepDialog = true },
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                val scheduleSummary = remember(scheduleOnConfig, scheduleOffConfig, schedStrings) {
                    val parts = buildList {
                        if (scheduleOnConfig.enabled) {
                            val label = if (scheduleOnConfig.mode == ScheduleMode.SPECIFIC_DATE) {
                                "${formatDateDmy(scheduleOnConfig.year, scheduleOnConfig.month, scheduleOnConfig.dayOfMonth)} ${formatTimeHm(scheduleOnConfig.hour, scheduleOnConfig.minute)}"
                            } else {
                                formatTimeHm(scheduleOnConfig.hour, scheduleOnConfig.minute)
                            }
                            add(schedStrings.fmtScheduleSummaryOn(label))
                        }
                        if (scheduleOffConfig.enabled) {
                            val label = if (scheduleOffConfig.mode == ScheduleMode.SPECIFIC_DATE) {
                                "${formatDateDmy(scheduleOffConfig.year, scheduleOffConfig.month, scheduleOffConfig.dayOfMonth)} ${formatTimeHm(scheduleOffConfig.hour, scheduleOffConfig.minute)}"
                            } else {
                                formatTimeHm(scheduleOffConfig.hour, scheduleOffConfig.minute)
                            }
                            add(schedStrings.fmtScheduleSummaryOff(label))
                        }
                    }
                    if (parts.isEmpty()) schedStrings.powerScheduleNoneSub else parts.joinToString("  |  ")
                }

                SettingClickableRow(
                    icon = Icons.Filled.Schedule,
                    title = schedStrings.powerScheduleTitle,
                    subtitle = scheduleSummary,
                    trailingText = schedStrings.sleepActionSet,
                    onClick = { showScheduleDialog = true }
                )
            }

            // Group 2: Tampilan
            SettingsGroup(title = S.groupDisplay) {
                SettingClickableRow(
                    icon = Icons.Filled.Language,
                    title = S.languageTitle,
                    subtitle = run {
                        val localized = S.languageNames[currentLanguage] ?: currentLanguage.englishName
                        if (localized == currentLanguage.nativeName) currentLanguage.nativeName
                        else "${currentLanguage.nativeName} ($localized)"
                    },
                    trailingText = S.change,
                    onClick = { showLanguageDialog = true }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                )

                ThemeColorSection(
                    selectedPresetKey = themePresetKey,
                    customArgb = customThemeArgb,
                    onSelectPreset = { preset ->
                        scope.launch {
                            ds.edit { it[KEY_THEME_PRESET] = preset.key }
                        }
                    },
                    onOpenCustomPicker = { showCustomThemeDialog = true }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                )

                WallpaperMode.entries.forEachIndexed { index, mode ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = DividerColor,
                            thickness = 0.8.dp,
                            modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                        )
                    }
                    SettingChoiceRow(
                        icon = when (mode) {
                            WallpaperMode.DEFAULT -> Icons.Filled.Wallpaper
                            WallpaperMode.CUSTOM -> Icons.Filled.Image
                            WallpaperMode.OFF -> Icons.Filled.Block
                        },
                        title = mode.localizedLabel(),
                        subtitle = mode.localizedHint(),
                        selected = wallpaperMode == mode,
                        onClick = {
                            if (mode == WallpaperMode.CUSTOM && customWallpaper == null) {
                                launchWallpaperPicker()
                            } else {
                                scope.launch { ds.edit { it[KEY_WALLPAPER_MODE] = mode.key } }
                            }
                        }
                    )
                }

                if (wallpaperMode == WallpaperMode.CUSTOM) {
                    HorizontalDivider(
                        color = DividerColor,
                        thickness = 0.8.dp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                    )
                    SettingClickableRow(
                        icon = Icons.Filled.PhotoLibrary,
                        title = S.changeWallpaperTitle,
                        subtitle = if (customWallpaper == null) S.noPhotoSelected
                        else S.photoSaved,
                        trailingText = if (customWallpaper == null) S.pick else S.change,
                        onClick = { launchWallpaperPicker() }
                    )
                }
            }

            // Group 3: Panduan EPG
            // The "Proteksi Anti-Sniffing (MITM)" switch was removed: it wrote a preference
            // nothing ever read, and PlayerState.SecurityError was never emitted anywhere.
            SettingsGroup(title = S.groupEpg) {
                SettingClickableRow(
                    icon = Icons.Filled.Tv,
                    title = S.epgSourceTitle,
                    subtitle = EpgUrlValidator.summarizeEpgStatuses(epgUrls, epgStatuses),
                    trailingText = S.manageAndCheck,
                    onClick = { showEpgDialog = true }
                )
            }

            // Group 4: Informasi Aplikasi
            SettingsGroup(title = S.groupAbout) {
                // Header Profil Aplikasi
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentBlue.copy(alpha = 0.12f))
                            .border(1.dp, AccentBlue.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(com.dinsplayer.app.R.drawable.ic_dins_logo),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DINS Player",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = S.appTagline,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ColorSuccess.copy(alpha = 0.14f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ColorSuccess.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = "v$appVersion",                            style = MaterialTheme.typography.labelSmall.copy(
                                color = ColorSuccess,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                )

                SettingClickableRow(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = S.replayGuideTitle,
                    subtitle = S.replayGuideSub,
                    trailingText = S.replayAction,
                    onClick = {
                        scope.launch {
                            ds.edit {
                                it[KEY_INITIAL_SETUP_DONE] = false
                                it[KEY_SEEN_TUTORIAL_TABS] = emptySet()
                            }
                            android.widget.Toast.makeText(
                                context,
                                S.replayGuideDoneToast,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                SettingClickableRow(
                    icon = Icons.Filled.Policy,
                    title = S.tosTitle,
                    subtitle = S.tosSub,
                    trailingText = S.open,
                    onClick = { showTosDialog = true }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                SettingClickableRow(
                    icon = Icons.Filled.Shield,
                    title = S.privacyTitle,
                    subtitle = S.privacySub,
                    trailingText = S.open,
                    onClick = { showPrivacyDialog = true }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                SettingClickableRow(
                    icon = Icons.Filled.Forum,
                    title = S.communityTitle,
                    subtitle = S.communitySub,
                    trailingText = S.open,
                    onClick = { showCommunityDialog = true }
                )

                HorizontalDivider(
                    color = DividerColor,
                    thickness = 0.8.dp,
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp)
                )

                // Inline Disclaimer Card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentBlue.copy(alpha = 0.08f))
                        .border(1.dp, AccentBlue.copy(alpha = 0.20f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(18.dp).padding(top = 2.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = S.disclaimerTitle,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = S.disclaimerBody,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = TextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        )
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        LanguagePickerDialog(
            selectedLanguage = currentLanguage,
            onDismiss = { showLanguageDialog = false },
            onSelectLanguage = { chosen ->
                scope.launch { ds.edit { it[KEY_APP_LANGUAGE] = chosen.code } }
                showLanguageDialog = false
            }
        )
    }

    if (showEpgDialog) {
        EpgManagementDialog(
            urls = epgUrls,
            onDismiss = { showEpgDialog = false },
            onSave = { newUrls ->
                scope.launch {
                    ds.edit { it[KEY_EPG_URLS] = newUrls.toSet() }
                    EpgManager.syncEpgs(newUrls.toSet())
                }
                showEpgDialog = false
            }
        )
    }

    if (showTosDialog) {
        TermsOfServiceDialog(
            onDismiss = { showTosDialog = false }
        )
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(
            onDismiss = { showPrivacyDialog = false }
        )
    }

    if (showCommunityDialog) {
        CommunitySupportDialog(
            onDismiss = { showCommunityDialog = false }
        )
    }

    if (showCustomThemeDialog) {
        val seedArgb = if (themePresetKey == ThemePreset.CUSTOM_KEY) {
            customThemeArgb
        } else {
            ThemePreset.fromKey(themePresetKey)?.argb ?: ThemePreset.BLUE.argb
        }
        CustomThemeColorDialog(
            initialArgb = seedArgb,
            onDismiss = { showCustomThemeDialog = false },
            onResetDefault = {
                scope.launch {
                    ds.edit {
                        it[KEY_THEME_PRESET] = ThemePreset.BLUE.key
                    }
                }
                showCustomThemeDialog = false
            },
            onApply = { chosenArgb ->
                scope.launch {
                    ds.edit {
                        it[KEY_THEME_PRESET] = ThemePreset.CUSTOM_KEY
                        it[KEY_THEME_CUSTOM_ARGB] = chosenArgb
                    }
                }
                showCustomThemeDialog = false
            }
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            sleepEndEpochMs = sleepEndEpochMs,
            currentOffAction = sleepOffAction,
            onStartTimer = { mins ->
                scope.launch {
                    SleepScheduleManager.startSleepTimer(context, mins)
                    android.widget.Toast.makeText(
                        context,
                        S.sleepSchedule.sleepStartedToast,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onExtend15m = {
                scope.launch {
                    SleepScheduleManager.extendSleepTimer(context, 15)
                }
            },
            onCancelTimer = {
                scope.launch {
                    SleepScheduleManager.cancelSleepTimer(context)
                    android.widget.Toast.makeText(
                        context,
                        S.sleepSchedule.sleepCanceledToast,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onSelectOffAction = { action ->
                scope.launch { SleepScheduleManager.setSleepOffAction(context, action) }
            },
            onDismiss = { showSleepDialog = false },
        )
    }

    if (showScheduleDialog) {
        PowerScheduleDialog(
            initialOnConfig = scheduleOnConfig,
            initialOffConfig = scheduleOffConfig,
            initialOffAction = sleepOffAction,
            onSaveAll = { onCfg, offCfg, offAct ->
                scope.launch {
                    SleepScheduleManager.setSleepOffAction(context, offAct)
                    SleepScheduleManager.saveSchedule(context, ScheduleType.POWER_ON, onCfg)
                    SleepScheduleManager.saveSchedule(context, ScheduleType.POWER_OFF, offCfg)
                    val toastMsg = if (onCfg.enabled || offCfg.enabled) {
                        S.sleepSchedule.scheduleSavedToast
                    } else {
                        S.sleepSchedule.scheduleDisabledToast
                    }
                    android.widget.Toast.makeText(
                        context,
                        toastMsg,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onDismiss = { showScheduleDialog = false },
        )
    }
}

// ── Components ──────────────────────────────────────────────────────────────

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary,
                fontSize = 13.sp
            ),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(BgElevated)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
        ) {
            content()
        }
    }
}

@Composable
private fun SettingIcon(icon: ImageVector, tint: Color = TextSecondary) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
private fun SettingChoiceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .tvFocusRing(RoundedCornerShape(10.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingIcon(icon = icon, tint = if (selected || isFocused) AccentBlue else TextSecondary)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            )
        }
        Spacer(Modifier.width(6.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            RadioButton(
                selected = selected,
                onClick = null,
                modifier = Modifier
                    .scale(0.85f)
                    .focusProperties { canFocus = false },
                colors = RadioButtonDefaults.colors(
                    selectedColor = AccentBlue,
                    unselectedColor = TextMuted,
                )
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .tvFocusRing(RoundedCornerShape(10.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingIcon(icon = icon)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            )
        }
        Spacer(Modifier.width(6.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier
                    .scale(0.8f)
                    .focusProperties { canFocus = false },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentBlue,
                    uncheckedThumbColor = TextMuted,
                    uncheckedTrackColor = BgSurface,
                    uncheckedBorderColor = DividerColor,
                )
            )
        }
    }
}

@Composable
private fun SleepModeSettingRow(
    sleepEndEpochMs: Long,
    onClick: () -> Unit,
) {
    // Isolate the 1-second sleep countdown in this row so SetelanScreen's other groups stay static.
    var sleepNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleepEndEpochMs) {
        sleepNowMs = System.currentTimeMillis()
        while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == true &&
            sleepEndEpochMs > sleepNowMs
        ) {
            kotlinx.coroutines.delay(1000L)
            sleepNowMs = System.currentTimeMillis()
        }
    }
    val schedStrings = S.sleepSchedule
    val isSleepActive = sleepEndEpochMs > sleepNowMs
    SettingClickableRow(
        icon = Icons.Filled.Bedtime,
        title = schedStrings.sleepModeTitle,
        subtitle = if (isSleepActive) {
            schedStrings.fmtSleepRemaining(formatRemainingMillis(sleepEndEpochMs - sleepNowMs))
        } else {
            schedStrings.sleepModeOffSub
        },
        trailingText = if (isSleepActive) S.change else schedStrings.sleepActionSet,
        onClick = onClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingSliderRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    valueText: String,
    sliderValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    stepDelta: Float = 1f,
    showReset: Boolean = false,
    onReset: (() -> Unit)? = null,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .tvFocusRing(RoundedCornerShape(10.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft -> {
                            if (sliderValue > valueRange.start) {
                                val nextVal = (sliderValue - stepDelta).coerceIn(valueRange.start, valueRange.endInclusive)
                                onValueChange(nextVal)
                                onValueChangeFinished?.invoke()
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionRight -> {
                            if (sliderValue < valueRange.endInclusive) {
                                val nextVal = (sliderValue + stepDelta).coerceIn(valueRange.start, valueRange.endInclusive)
                                onValueChange(nextVal)
                                onValueChangeFinished?.invoke()
                                true
                            } else {
                                true
                            }
                        }
                        Key.DirectionCenter, Key.Enter -> {
                            if (showReset && onReset != null) {
                                onReset()
                            } else {
                                val nextVal = if (sliderValue >= valueRange.endInclusive) {
                                    valueRange.start
                                } else {
                                    (sliderValue + stepDelta).coerceIn(valueRange.start, valueRange.endInclusive)
                                }
                                onValueChange(nextVal)
                                onValueChangeFinished?.invoke()
                            }
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingIcon(icon = icon)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    )
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showReset && onReset != null) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = if (isFocused) Color.White.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .clickable { onReset() }
                            .padding(end = 6.dp)
                    ) {
                        Text(
                            text = "Reset",
                            color = if (isFocused) Color.White else TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isFocused) AccentBlue else AccentBlue.copy(alpha = 0.15f),
                    border = if (isFocused) androidx.compose.foundation.BorderStroke(1.5.dp, Color.White) else null
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        if (isFocused && sliderValue > valueRange.start) {
                            Text(
                                text = "◀ ",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = valueText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isFocused) Color.White else AccentBlue,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp
                            )
                        )
                        if (isFocused && sliderValue < valueRange.endInclusive) {
                            Text(
                                text = " ▶",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        Slider(
            value = sliderValue,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(if (isFocused) 18.dp else 14.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) Color.White else AccentBlue)
                        .border(2.dp, AccentBlue, CircleShape)
                )
            },
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    colors = SliderDefaults.colors(
                        activeTrackColor = if (isFocused) Color.White else AccentBlue,
                        inactiveTrackColor = DividerColor,
                    ),
                    modifier = Modifier.height(if (isFocused) 4.dp else 3.dp)
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 34.dp)
                .focusProperties { canFocus = false }
        )
    }
}

@Composable
private fun SettingClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingText: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .tvFocusRing(RoundedCornerShape(10.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingIcon(icon = icon)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            )
        }
        if (trailingText.isNotBlank()) {
            Text(
                text = trailingText,
                color = AccentBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}


@Composable
private fun SettingInfoRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingIcon(icon = icon)
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = TextPrimary,
                fontSize = 13.sp
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                color = TextSecondary,
                fontSize = 12.sp
            )
        )
    }
}

// ── EPG Dialog ──────────────────────────────────────────────────────────────

@Composable
private fun EpgManagementDialog(
    urls: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    var editableUrls by remember { mutableStateOf(urls) }
    var newUrl by remember { mutableStateOf("") }
    val urlStatuses by EpgManager.urlStatuses.collectAsState()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    val scope = rememberCoroutineScope()
    val checkAllFocusRequester = remember { FocusRequester() }
    val firstUrlFocusRequester = remember { FocusRequester() }
    val lastUrlFocusRequester = remember { FocusRequester() }
    val inputFocusRequester = remember { FocusRequester() }
    val addBtnFocusRequester = remember { FocusRequester() }
    val cancelBtnFocusRequester = remember { FocusRequester() }
    val saveBtnFocusRequester = remember { FocusRequester() }

    val isCheckingAny = remember(editableUrls, urlStatuses) {
        editableUrls.any { urlStatuses[it.trim()] is EpgUrlStatus.Checking }
    }
    val summaryText = remember(editableUrls, urlStatuses, S) {
        EpgUrlValidator.summarizeEpgStatuses(editableUrls, urlStatuses)
    }

    LaunchedEffect(Unit) {
        scope.launch { EpgManager.checkAllUrls(editableUrls) }
        for (delayMs in listOf(50L, 120L, 250L, 400L)) {
            kotlinx.coroutines.delay(delayMs)
            val focused = if (editableUrls.isNotEmpty()) {
                runCatching { firstUrlFocusRequester.requestFocus() }.isSuccess
            } else {
                runCatching { inputFocusRequester.requestFocus() }.isSuccess
            }
            if (focused) break
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgElevated)
                    .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { focusManager.clearFocus() }
                    }
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentBlue.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tv,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = S.epgSourceTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        )
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 12.sp)
                        )
                    }

                    // Tombol Cek Semua URL EPG
                    val checkAllShape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .focusRequester(checkAllFocusRequester)
                            .focusProperties {
                                down = if (editableUrls.isNotEmpty()) firstUrlFocusRequester else inputFocusRequester
                            }
                            .clip(checkAllShape)
                            .background(AccentBlueSoft)
                            .border(1.dp, ElectricBlue.copy(alpha = 0.7f), checkAllShape)
                            .tvFocusRing(checkAllShape)
                            .clickable(enabled = editableUrls.isNotEmpty() && !isCheckingAny) {
                                scope.launch { EpgManager.checkAllUrls(editableUrls) }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isCheckingAny) {
                            CircularProgressIndicator(
                                color = ElectricBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = S.checkAll,
                                tint = ElectricBlue,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            text = if (isCheckingAny) S.checkingLabel else S.checkAll,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (editableUrls.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = S.epgDialogSubEmpty,
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    } else {
                        editableUrls.forEachIndexed { index, url ->
                            val status = urlStatuses[url.trim()] ?: EpgUrlStatus.Unknown
                            val isFirst = index == 0
                            val isLast = index == editableUrls.lastIndex
                            val isCheckingRow = status is EpgUrlStatus.Checking
                            val borderColor = when (status) {
                                is EpgUrlStatus.Active -> ColorSuccess.copy(alpha = 0.45f)
                                is EpgUrlStatus.Error -> ColorError.copy(alpha = 0.55f)
                                is EpgUrlStatus.Checking -> ElectricBlue.copy(alpha = 0.55f)
                                EpgUrlStatus.Unknown -> DividerColor
                            }
                            val statusText = when (status) {
                                is EpgUrlStatus.Active -> status.detail
                                is EpgUrlStatus.Error -> status.reason
                                EpgUrlStatus.Checking -> S.checkingConnection
                                EpgUrlStatus.Unknown -> S.notCheckedYet
                            }
                            // Warna teks status dijaga kontras >= 4.5:1 di atas BgSurface
                            val statusColor = when (status) {
                                is EpgUrlStatus.Active -> Color(0xFF69F0AE)
                                is EpgUrlStatus.Error -> Color(0xFFFF8A80)
                                is EpgUrlStatus.Checking -> ElectricBlue
                                EpgUrlStatus.Unknown -> TextSecondary
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(BgSurface)
                                    .border(
                                        width = 0.9.dp,
                                        color = borderColor,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Indikator status di kiri
                                Box(
                                    modifier = Modifier.size(20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when (status) {
                                        EpgUrlStatus.Checking -> CircularProgressIndicator(
                                            color = ElectricBlue,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        is EpgUrlStatus.Active -> Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = S.epgValidLabel,
                                            tint = Color(0xFF69F0AE),
                                            modifier = Modifier.size(17.dp)
                                        )
                                        is EpgUrlStatus.Error -> Icon(
                                            imageVector = Icons.Filled.ErrorOutline,
                                            contentDescription = "Error",
                                            tint = Color(0xFFFF8A80),
                                            modifier = Modifier.size(17.dp)
                                        )
                                        EpgUrlStatus.Unknown -> Icon(
                                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                            contentDescription = S.notCheckedYet,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.width(10.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = url,
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = statusText,
                                        color = statusColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.width(4.dp))

                                // Tombol cek ulang per URL
                                IconButton(
                                    onClick = { scope.launch { EpgManager.checkUrl(url) } },
                                    enabled = !isCheckingRow,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .focusProperties {
                                            if (isFirst) up = checkAllFocusRequester
                                            if (isLast) down = inputFocusRequester
                                        }
                                        .tvFocusRing(CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = S.checkAll,
                                        tint = if (isCheckingRow) TextMuted else ElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                // Tombol hapus URL (always enabled, so initial/up/down D-pad focus never fails while checking)
                                IconButton(
                                    onClick = {
                                        val nextList = editableUrls.toMutableList().apply { removeAt(index) }
                                        editableUrls = nextList
                                        scope.launch {
                                            kotlinx.coroutines.delay(40L)
                                            if (nextList.isNotEmpty()) {
                                                runCatching { firstUrlFocusRequester.requestFocus() }
                                            } else {
                                                runCatching { inputFocusRequester.requestFocus() }
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .then(if (isFirst) Modifier.focusRequester(firstUrlFocusRequester) else Modifier)
                                        .then(if (isLast && !isFirst) Modifier.focusRequester(lastUrlFocusRequester) else Modifier)
                                        .focusProperties {
                                            if (isFirst) up = checkAllFocusRequester
                                            if (isLast) down = inputFocusRequester
                                        }
                                        .tvFocusRing(CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = S.delete,
                                        tint = Color(0xFFFF8A80),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var isInputFocused by remember { mutableStateOf(false) }
                    DpadTextInputGuard { isEditing, readOnly, interactionSource, guardModifier, finishEditing ->
                        OutlinedTextField(
                            value = newUrl,
                            onValueChange = { newUrl = it },
                            readOnly = readOnly,
                            interactionSource = interactionSource,
                            placeholder = { Text("https://example.com/epg.xml.gz", color = TextMuted, fontSize = 12.sp) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(inputFocusRequester)
                                .onFocusChanged { isInputFocused = it.isFocused || it.hasFocus }
                                .border(
                                    width = if (isInputFocused || isEditing) 2.5.dp else 0.dp,
                                    color = if (isInputFocused || isEditing) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .onPreviewKeyEvent { event ->
                                    if (!isEditing && event.type == KeyEventType.KeyDown) {
                                        when (event.key) {
                                            Key.DirectionUp -> {
                                                if (editableUrls.isNotEmpty()) {
                                                    val target = if (editableUrls.size == 1) firstUrlFocusRequester else lastUrlFocusRequester
                                                    runCatching { target.requestFocus() }
                                                    return@onPreviewKeyEvent true
                                                } else {
                                                    runCatching { checkAllFocusRequester.requestFocus() }
                                                    return@onPreviewKeyEvent true
                                                }
                                            }
                                            Key.DirectionDown -> {
                                                runCatching { cancelBtnFocusRequester.requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                            Key.DirectionRight -> {
                                                runCatching { addBtnFocusRequester.requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                            else -> {}
                                        }
                                    }
                                    false
                                }
                                .then(guardModifier),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onDone = { finishEditing() }
                            ),
                            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, color = TextPrimary),
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.White,
                                unfocusedBorderColor = DividerColor,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = AccentBlue,
                                focusedContainerColor = BgSurface,
                                unfocusedContainerColor = BgSurface,
                            )
                        )
                    }

                    var isAddFocused by remember { mutableStateOf(false) }
                    Button(
                        onClick = {
                            val trimmed = newUrl.trim()
                            if (trimmed.isNotBlank() && !editableUrls.contains(trimmed)) {
                                editableUrls = editableUrls + trimmed
                                newUrl = ""
                                scope.launch { EpgManager.checkUrl(trimmed) }
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .focusRequester(addBtnFocusRequester)
                            .onFocusChanged { isAddFocused = it.isFocused || it.hasFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.DirectionLeft -> {
                                            runCatching { inputFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        Key.DirectionUp -> {
                                            if (editableUrls.isNotEmpty()) {
                                                val target = if (editableUrls.size == 1) firstUrlFocusRequester else lastUrlFocusRequester
                                                runCatching { target.requestFocus() }
                                                return@onPreviewKeyEvent true
                                            } else {
                                                runCatching { checkAllFocusRequester.requestFocus() }
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                        Key.DirectionDown -> {
                                            runCatching { saveBtnFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        else -> {}
                                    }
                                }
                                false
                            }
                            .border(
                                width = if (isAddFocused) 2.5.dp else 0.dp,
                                color = if (isAddFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            ),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Tambah", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    var isCancelFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .focusRequester(cancelBtnFocusRequester)
                            .onFocusChanged { isCancelFocused = it.isFocused || it.hasFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.DirectionUp -> {
                                            runCatching { inputFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        Key.DirectionRight -> {
                                            runCatching { saveBtnFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        else -> {}
                                    }
                                }
                                false
                            },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (isCancelFocused) 2.5.dp else 1.dp,
                            color = if (isCancelFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isCancelFocused) Color.White else TextSecondary,
                            containerColor = if (isCancelFocused) Color.White.copy(alpha = 0.14f) else Color.Transparent
                        )
                    ) {
                        Text(S.cancel, fontWeight = if (isCancelFocused) FontWeight.Bold else FontWeight.Normal)
                    }

                    var isSaveFocused by remember { mutableStateOf(false) }
                    Button(
                        onClick = { onSave(editableUrls) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .focusRequester(saveBtnFocusRequester)
                            .onFocusChanged { isSaveFocused = it.isFocused || it.hasFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.DirectionUp -> {
                                            runCatching { addBtnFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        Key.DirectionLeft -> {
                                            runCatching { cancelBtnFocusRequester.requestFocus() }
                                            return@onPreviewKeyEvent true
                                        }
                                        else -> {}
                                    }
                                }
                                false
                            }
                            .border(
                                width = if (isSaveFocused) 2.5.dp else 0.dp,
                                color = if (isSaveFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            ),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
                    ) {
                        Text(S.save, color = Color.White, fontWeight = if (isSaveFocused) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
private fun TermsOfServiceDialog(
    onDismiss: () -> Unit
) {
    val closeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 150L, 300L)) {
            kotlinx.coroutines.delay(delayMs)
            try {
                closeFocusRequester.requestFocus()
                break
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val isWide = maxWidth >= 560.dp
            val maxCardHeight = (maxHeight - 8.dp).coerceAtLeast(240.dp)
            Card(
                modifier = Modifier
                    .widthIn(max = if (isWide) 600.dp else 460.dp)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxCardHeight)
                    .pointerInput(Unit) { detectTapGestures { /* consume */ } },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = BgElevated),
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    // Header
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlue.copy(alpha = 0.15f))
                                .border(1.dp, AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Policy,
                                contentDescription = null,
                                tint = AccentBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.tosTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            )
                            Text(
                                text = S.tosDialogSub,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    HorizontalDivider(color = DividerColor, thickness = 0.8.dp)

                    Spacer(Modifier.height(12.dp))

                    // Scrollable Terms Content
                    val isIndonesian = AppLocaleState.currentLanguage == AppLanguage.INDONESIAN
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isIndonesian) {
                            TosSection(
                                title = "1. Pemutar Media Mandiri (Media Player Tool)",
                                content = "DINS Player adalah aplikasi pemutar media murni. Aplikasi ini TIDAK menyediakan, mengunggah, menjual, atau menyertakan media, video, saluran siaran, atau playlist IPTV bawaan apa pun."
                            )
                            TosSection(
                                title = "2. Sumber dan Tanggung Jawab Konten Pengguna",
                                content = "Seluruh konten yang diputar berasal dari input mandiri pengguna (berkas lokal, URL M3U, atau akun Xtream). Pengguna bertanggung jawab penuh atas keabsahan dan hak cipta materi yang dimuat ke dalam aplikasi."
                            )
                            TosSection(
                                title = "3. Ketiadaan Afiliasi Pihak Ketiga",
                                content = "DINS Player tidak berafiliasi dengan penyedia konten, operator TV, atau layanan pihak ketiga mana pun. Kami tidak bertanggung jawab atas ketersediaan, kualitas, atau isi streaming yang disediakan oleh pihak luar."
                            )
                            TosSection(
                                title = "4. Kepatuhan Hak Cipta & DMCA",
                                content = "Aplikasi ini sepenuhnya menghormati hak kekayaan intelektual dan tidak mendukung atau memfasilitasi penayangan konten yang dilindungi hak cipta tanpa izin sah dari pemilik hak cipta."
                            )
                        } else {
                            TosSection(
                                title = "1. Standalone Media Player Tool",
                                content = "DINS Player is strictly a media player utility. The app DOES NOT provide, upload, sell, or include any built-in media, videos, TV channels, or IPTV playlists."
                            )
                            TosSection(
                                title = "2. User-Provided Sources & Responsibility",
                                content = "All played content originates solely from user input (local device files, M3U URLs, or Xtream accounts). Users are solely responsible for the legality and copyright permissions of the media they load."
                            )
                            TosSection(
                                title = "3. No Third-Party Affiliation",
                                content = "DINS Player has no affiliation with any content providers, TV operators, or third-party services, and assumes no responsibility for external stream availability, quality, or content."
                            )
                            TosSection(
                                title = "4. Copyright & DMCA Compliance",
                                content = "This application respects intellectual property rights and does not endorse or facilitate unauthorized streaming of copyrighted material."
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .focusRequester(closeFocusRequester)
                            .tvFocusRing(RoundedCornerShape(10.dp)),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
                    ) {
                        Text(S.tosAcceptClose, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyPolicyDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val closeFocusRequester = remember { FocusRequester() }
    val isIndonesian = AppLocaleState.currentLanguage == AppLanguage.INDONESIAN

    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 150L, 300L)) {
            kotlinx.coroutines.delay(delayMs)
            try {
                closeFocusRequester.requestFocus()
                break
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val isWide = maxWidth >= 560.dp
            val maxCardHeight = (maxHeight - 8.dp).coerceAtLeast(240.dp)
            Card(
                modifier = Modifier
                    .widthIn(max = if (isWide) 600.dp else 460.dp)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxCardHeight)
                    .pointerInput(Unit) { detectTapGestures { /* consume */ } },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = BgElevated),
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlue.copy(alpha = 0.15f))
                                .border(1.dp, AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = AccentBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.privacyTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            )
                            Text(
                                text = S.privacyDialogSub,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = DividerColor, thickness = 0.8.dp)
                    Spacer(Modifier.height(12.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isIndonesian) {
                            TosSection(
                                title = "1. Tanpa Pengumpulan Data & Pelacakan",
                                content = "DINS Player tidak mengumpulkan data pribadi, tidak memiliki akun pengguna, bebas iklan, dan tidak menggunakan SDK analitik atau pelacakan pihak ketiga."
                            )
                            TosSection(
                                title = "2. Penyimpanan Lokal di Perangkat",
                                content = "Playlist, kredensial Xtream, riwayat, EPG, dan setelan hanya disimpan di perangkat Anda. Database playlist dikecualikan dari cadangan cloud Android."
                            )
                            TosSection(
                                title = "3. Izin Perangkat",
                                content = "Akses jaringan dipakai untuk memutar stream Anda; akses video lokal hanya dipakai di tab Lokal; notifikasi & jadwal hanya aktif jika Anda menyalakan Sleep Timer atau Jadwal Nyala/Mati."
                            )
                            TosSection(
                                title = "4. Koneksi Langsung ke Server Pilihan Anda",
                                content = "Pemutar terhubung langsung ke URL stream atau EPG yang Anda muat, sedangkan server impor web hanya aktif sementara di jaringan Wi-Fi/LAN lokal Anda."
                            )
                        } else {
                            TosSection(
                                title = "1. Zero Data Collection & Tracking",
                                content = "DINS Player does not collect personal data, does not require accounts, contains no ads, and integrates no third-party analytics or tracking SDKs."
                            )
                            TosSection(
                                title = "2. Local-Only Device Storage",
                                content = "Playlists, Xtream credentials, history, EPG links, and settings stay strictly on your device. The playlist database is excluded from Android cloud backup."
                            )
                            TosSection(
                                title = "3. App Permissions",
                                content = "Network access plays user-provided streams; local video storage access is used only in the Local tab; notifications and schedules run only if enabled."
                            )
                            TosSection(
                                title = "4. Direct Connections to Your Sources",
                                content = "Streams and EPG links connect directly to servers you configure, while the optional web import server runs strictly inside your local Wi-Fi/LAN."
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (PRIVACY_POLICY_URL.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_POLICY_URL))
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .tvFocusRing(RoundedCornerShape(10.dp)),
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AccentBlue.copy(alpha = 0.65f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = S.privacyOpenWeb,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusRing(RoundedCornerShape(10.dp)),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = S.tosAcceptClose,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommunitySupportDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val closeFocusRequester = remember { FocusRequester() }
    val isIndonesian = AppLocaleState.currentLanguage == AppLanguage.INDONESIAN

    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 150L, 300L)) {
            kotlinx.coroutines.delay(delayMs)
            try {
                closeFocusRequester.requestFocus()
                break
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.75f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val isWide = maxWidth >= 560.dp
            val maxCardHeight = (maxHeight - 8.dp).coerceAtLeast(240.dp)
            val qrSize = if (maxHeight < 420.dp) 124.dp else 152.dp
            val rulesTitle = if (isIndonesian) "Tujuan Grup & Aturan Komunitas" else "Group Purpose & Guidelines"
            val rulesContent = if (isIndonesian) {
                "Grup ini khusus untuk tanya jawab penggunaan aplikasi, diskusi fitur, dan laporan bug DINS Player. Dilarang membagikan playlist IPTV, tautan siaran berhak cipta, atau promosi jual-beli layanan streaming."
            } else {
                "This group is dedicated solely to technical support, feature discussions, and bug reports for DINS Player. Sharing IPTV playlists, copyrighted stream links, or promoting paid streaming services is strictly prohibited."
            }

            Card(
                modifier = Modifier
                    .widthIn(max = if (isWide) 680.dp else 460.dp)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxCardHeight)
                    .pointerInput(Unit) { detectTapGestures { /* consume */ } },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = BgElevated),
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlue.copy(alpha = 0.15f))
                                .border(1.dp, AccentBlue.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Forum,
                                contentDescription = null,
                                tint = AccentBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.communityTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            )
                            Text(
                                text = S.communityDialogSub,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = DividerColor, thickness = 0.8.dp)
                    Spacer(Modifier.height(14.dp))

                    if (isWide) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(qrSize)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                com.dinsplayer.app.features.playlist.QrCodeCanvas(
                                    content = COMMUNITY_TELEGRAM_URL,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = S.communityQrHint,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AccentBlue.copy(alpha = 0.08f))
                                        .border(1.dp, AccentBlue.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = COMMUNITY_TELEGRAM_URL,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                TosSection(title = rulesTitle, content = rulesContent)
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(qrSize)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                com.dinsplayer.app.features.playlist.QrCodeCanvas(
                                    content = COMMUNITY_TELEGRAM_URL,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Text(
                                text = S.communityQrHint,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                ),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentBlue.copy(alpha = 0.08f))
                                    .border(1.dp, AccentBlue.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = COMMUNITY_TELEGRAM_URL,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            TosSection(title = rulesTitle, content = rulesContent)
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(COMMUNITY_TELEGRAM_URL))
                                    )
                                }.onFailure {
                                    android.widget.Toast.makeText(
                                        context,
                                        S.communityNoBrowserToast,
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .tvFocusRing(RoundedCornerShape(10.dp)),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AccentBlue.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = S.communityOpenTelegram,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusRing(RoundedCornerShape(10.dp)),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = S.close,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TosSection(
    title: String,
    content: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .tvFocusRing(RoundedCornerShape(8.dp))
            .focusable()
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = AccentBlue,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = content,
            style = MaterialTheme.typography.bodySmall.copy(
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeColorSection(
    selectedPresetKey: String,
    customArgb: Int,
    onSelectPreset: (ThemePreset) -> Unit,
    onOpenCustomPicker: () -> Unit,
) {
    val activePreset = ThemePreset.fromKey(selectedPresetKey)
    val activeLabel = if (selectedPresetKey == ThemePreset.CUSTOM_KEY) {
        "${S.themeCustomLabel} (${ThemeColorMath.formatHex(customArgb)})"
    } else {
        val preset = activePreset ?: ThemePreset.BLUE
        val suffix = if (preset == ThemePreset.BLUE) S.themeDefaultSuffix else ""
        "${preset.localizedLabel()}$suffix"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingIcon(icon = Icons.Filled.Palette, tint = ElectricBlue)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = S.themeColorTitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    )
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = "${S.themeActivePrefix} $activeLabel",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                )
            }
            Spacer(Modifier.width(8.dp))
            // Preview gabungan latar tema & warna aksen
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(BgBase)
                    .border(2.dp, DividerColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(AccentBlue)
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemePreset.entries.forEach { preset ->
                val isSelected = selectedPresetKey == preset.key
                ThemeSwatchChip(
                    label = preset.localizedLabel(),
                    swatchColor = Color(preset.argb),
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) }
                )
            }

            val isCustom = selectedPresetKey == ThemePreset.CUSTOM_KEY
            ThemeSwatchChip(
                label = S.themeCustomLabel,
                swatchColor = if (isCustom) Color(customArgb) else null,
                selected = isCustom,
                onClick = onOpenCustomPicker
            )
        }
    }
}

@Composable
private fun ThemeSwatchChip(
    label: String,
    swatchColor: Color?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) AccentBlueSoft else BgSurface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) ElectricBlue else DividerColor,
                shape = shape
            )
            .tvFocusRing(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .then(
                    if (swatchColor != null) {
                        Modifier.background(swatchColor)
                    } else {
                        Modifier.background(
                            Brush.sweepGradient(
                                listOf(
                                    Color(0xFFE53935),
                                    Color(0xFFF59E0B),
                                    Color(0xFF10B981),
                                    Color(0xFF06B6D4),
                                    Color(0xFF2979FF),
                                    Color(0xFF8B5CF6),
                                    Color(0xFFE11D48),
                                    Color(0xFFE53935),
                                )
                            )
                        )
                    }
                )
                .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
        Text(
            text = label,
            color = if (selected) TextPrimary else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomThemeColorDialog(
    initialArgb: Int,
    onDismiss: () -> Unit,
    onResetDefault: () -> Unit,
    onApply: (Int) -> Unit,
) {
    val initHsl = remember(initialArgb) { ThemeColorMath.rgbToHsl(initialArgb) }
    var hue by remember { mutableFloatStateOf(initHsl[0]) }
    var saturation by remember { mutableFloatStateOf(initHsl[1].coerceIn(0.25f, 1f)) }
    val currentArgb = remember(hue, saturation) {
        ThemeColorMath.hslToArgb(hue, saturation, 0.52f)
    }
    var hexInput by remember { mutableStateOf(ThemeColorMath.formatHex(currentArgb)) }
    var hexError by remember { mutableStateOf(false) }
    val previewArgb = ThemeColorMath.parseHexColor(hexInput) ?: currentArgb
    val previewTokens = remember(previewArgb) { ThemeColorMath.deriveTokens(previewArgb) }
    val applyFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60L)
        runCatching { applyFocusRequester.requestFocus() }
    }

    val hueGradient = remember {
        Brush.horizontalGradient(
            listOf(
                Color(0xFFFF0000),
                Color(0xFFFFFF00),
                Color(0xFF00FF00),
                Color(0xFF00FFFF),
                Color(0xFF0000FF),
                Color(0xFFFF00FF),
                Color(0xFFFF0000),
            )
        )
    }

    fun syncFromSliders(newHue: Float, newSat: Float) {
        hue = newHue.coerceIn(0f, 360f)
        saturation = newSat.coerceIn(0.25f, 1f)
        val argb = ThemeColorMath.hslToArgb(hue, saturation, 0.52f)
        hexInput = ThemeColorMath.formatHex(argb)
        hexError = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth(0.92f)
                    .padding(16.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = previewTokens.bgDialog),
                border = androidx.compose.foundation.BorderStroke(1.dp, previewTokens.divider)
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(previewTokens.accentSoft)
                                .border(1.dp, previewTokens.accent, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Palette,
                                contentDescription = null,
                                tint = previewTokens.accentBright,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.themeCustomDialogTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            )
                            Text(
                                text = S.themeCustomDialogSub,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            )
                        }
                    }

                    // Pratinjau langsung tema & latar gelapnya
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(previewTokens.bgBase)
                            .border(1.dp, previewTokens.divider, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(previewTokens.accent)
                                .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.themePreviewTitle,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = ThemeColorMath.formatHex(currentArgb),
                                color = previewTokens.accentBright,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(previewTokens.accentSoft)
                                .border(1.dp, previewTokens.accent, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = S.themePreviewActive,
                                color = previewTokens.accentBright,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(previewTokens.accent)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = S.themePreviewPlay,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Slider Hue (mendukung sentuh & D-pad Kiri/Kanan)
                    ThemeChannelSlider(
                        label = S.themeHueLabel,
                        valueText = "${hue.toInt()}°",
                        value = hue,
                        valueRange = 0f..360f,
                        stepDelta = 12f,
                        trackBrush = hueGradient,
                        thumbColor = previewTokens.accentBright,
                        onValueChange = { syncFromSliders(it, saturation) }
                    )

                    // Slider Saturasi (mendukung sentuh & D-pad Kiri/Kanan)
                    val satGradient = Brush.horizontalGradient(
                        listOf(
                            Color(ThemeColorMath.hslToArgb(hue, 0.25f, 0.52f)),
                            Color(ThemeColorMath.hslToArgb(hue, 1f, 0.52f)),
                        )
                    )
                    ThemeChannelSlider(
                        label = S.themeSatLabel,
                        valueText = "${(saturation * 100).toInt()}%",
                        value = saturation,
                        valueRange = 0.25f..1f,
                        stepDelta = 0.05f,
                        trackBrush = satGradient,
                        thumbColor = previewTokens.accentBright,
                        onValueChange = { syncFromSliders(hue, it) }
                    )

                    // Input kode Hex manual
                    DpadTextInputGuard { _, readOnly, interactionSource, guardModifier, finishEditing ->
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { raw ->
                                val sanitized = raw.take(7)
                                hexInput = sanitized
                                val parsed = ThemeColorMath.parseHexColor(sanitized)
                                if (parsed != null) {
                                    val parsedHsl = ThemeColorMath.rgbToHsl(parsed)
                                    hue = parsedHsl[0]
                                    saturation = parsedHsl[1].coerceIn(0.25f, 1f)
                                    hexError = false
                                } else {
                                    hexError = true
                                }
                            },
                            readOnly = readOnly,
                            interactionSource = interactionSource,
                            label = { Text(S.themeHexLabel, fontSize = 12.sp) },
                            placeholder = { Text("#2979FF", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onDone = { finishEditing() }
                            ),
                            isError = hexError,
                            supportingText = if (hexError) {
                                { Text(S.themeHexError, fontSize = 11.sp) }
                            } else null,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = previewTokens.accentBright,
                                unfocusedBorderColor = previewTokens.divider,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedContainerColor = previewTokens.bgBase,
                                unfocusedContainerColor = previewTokens.bgBase,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusRing(RoundedCornerShape(10.dp))
                                .then(guardModifier)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onResetDefault,
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                        ) {
                            Text(S.themeResetBlue, color = TextSecondary, fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp))
                            ) {
                                Text(S.cancel, color = TextSecondary)
                            }
                            Button(
                                onClick = {
                                    val finalArgb = ThemeColorMath.parseHexColor(hexInput) ?: currentArgb
                                    onApply(finalArgb)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = previewTokens.accent),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .focusRequester(applyFocusRequester)
                                    .tvFocusRing(RoundedCornerShape(10.dp))
                            ) {
                                Text(S.apply, color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePickerDialog(
    selectedLanguage: AppLanguage,
    onDismiss: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val activeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100L)
        try {
            activeFocusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 24.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .heightIn(max = 480.dp)
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(16.dp),
                color = BgElevated,
                tonalElevation = 10.dp
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlue.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = S.languageDialogTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            )
                            Text(
                                text = S.languageDialogSubtitle,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            )
                        }
                    }

                    HorizontalDivider(color = DividerColor, thickness = 0.8.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            val isSelected = lang == selectedLanguage
                            val rowShape = RoundedCornerShape(10.dp)
                            val rowModifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .let { base ->
                                    if (isSelected) base.focusRequester(activeFocusRequester) else base
                                }
                                .clip(rowShape)
                                .background(
                                    if (isSelected) AccentBlue.copy(alpha = 0.16f) else BgSurface
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) ElectricBlue.copy(alpha = 0.7f) else DividerColor,
                                    shape = rowShape
                                )
                                .tvFocusRing(rowShape)
                                .clickable { onSelectLanguage(lang) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)

                            Row(
                                modifier = rowModifier,
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isSelected) AccentBlue.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lang.code.uppercase(),
                                        color = if (isSelected) ElectricBlue else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    val localizedName = S.languageNames[lang] ?: lang.englishName
                                    Text(
                                        text = lang.nativeName,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (localizedName != lang.nativeName) {
                                        Text(
                                            text = localizedName,
                                            color = TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = S.active,
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    var isCloseFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .onFocusChanged { isCloseFocused = it.isFocused || it.hasFocus }
                            .tvFocusRing(RoundedCornerShape(10.dp)),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            width = if (isCloseFocused) 1.5.dp else 1.dp,
                            color = if (isCloseFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isCloseFocused) Color.White.copy(alpha = 0.14f) else BgSurface,
                            contentColor = TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = S.close,
                            color = if (isCloseFocused) Color.White else TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChannelSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepDelta: Float,
    trackBrush: Brush,
    thumbColor: Color,
    onValueChange: (Float) -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .tvFocusRing(RoundedCornerShape(10.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.DirectionLeft -> {
                        val next = (value - stepDelta).coerceIn(valueRange.start, valueRange.endInclusive)
                        onValueChange(next)
                        true
                    }
                    Key.DirectionRight -> {
                        val next = (value + stepDelta).coerceIn(valueRange.start, valueRange.endInclusive)
                        onValueChange(next)
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = thumbColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(trackBrush)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = thumbColor,
                inactiveTrackColor = DividerColor,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .focusProperties { canFocus = false }
        )
    }
}

