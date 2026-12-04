package com.dinsplayer.app.features.setelan

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.core.schedule.PowerScheduleConfig
import com.dinsplayer.app.core.schedule.SLEEP_PRESET_MINUTES
import com.dinsplayer.app.core.schedule.ScheduleMode
import com.dinsplayer.app.core.schedule.ScheduleType
import com.dinsplayer.app.core.schedule.SleepOffAction
import com.dinsplayer.app.core.schedule.SleepScheduleManager
import com.dinsplayer.app.core.schedule.clampDayOfMonth
import com.dinsplayer.app.core.schedule.computeNextTriggerMillis
import com.dinsplayer.app.core.schedule.formatDateDmy
import com.dinsplayer.app.core.schedule.formatRemainingMillis
import com.dinsplayer.app.core.schedule.formatTimeHm
import com.dinsplayer.app.core.schedule.sanitizeCustomSleepMinutes
import com.dinsplayer.app.features.mobile.tvFocusRing
import com.dinsplayer.app.ui.theme.AccentBlue
import com.dinsplayer.app.ui.theme.BgDialog
import com.dinsplayer.app.ui.theme.BgElevated
import com.dinsplayer.app.ui.theme.BgSurface
import com.dinsplayer.app.ui.theme.ColorError
import com.dinsplayer.app.ui.theme.DividerColor
import com.dinsplayer.app.ui.theme.ElectricBlue
import com.dinsplayer.app.ui.theme.TextMuted
import com.dinsplayer.app.ui.theme.TextPrimary
import com.dinsplayer.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun SleepTimerDialog(
    sleepEndEpochMs: Long,
    currentOffAction: SleepOffAction,
    onStartTimer: (Int) -> Unit,
    onExtend15m: () -> Unit,
    onCancelTimer: () -> Unit,
    onSelectOffAction: (SleepOffAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = S.sleepSchedule
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleepEndEpochMs) {
        nowMs = System.currentTimeMillis()
        while (isActive && sleepEndEpochMs > nowMs) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val isTimerActive = sleepEndEpochMs > nowMs
    var customHours by remember { mutableIntStateOf(0) }
    var customMinutes by remember { mutableIntStateOf(30) }
    val customTotalMinutes = sanitizeCustomSleepMinutes(customHours, customMinutes)

    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { initialFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val isWide = maxWidth >= 520.dp
            val maxDialogHeight = (maxHeight - 4.dp).coerceAtLeast(240.dp)

            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = if (isWide) 560.dp else 460.dp)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxDialogHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgDialog)
                    .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                DialogHeaderRow(
                    icon = Icons.Filled.Bedtime,
                    title = strings.sleepModeTitle,
                    subtitle = if (isTimerActive) {
                        strings.fmtSleepRemaining(formatRemainingMillis(sleepEndEpochMs - nowMs))
                    } else {
                        strings.sleepModeOffSub
                    },
                    closeContentDescription = S.close,
                    onDismiss = onDismiss,
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = DividerColor,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (isTimerActive) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentBlue.copy(alpha = 0.14f))
                                .border(1.dp, AccentBlue.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = strings.fmtSleepRemaining(formatRemainingMillis(sleepEndEpochMs - nowMs)),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onExtend15m,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .tvFocusRing(RoundedCornerShape(10.dp)),
                                ) {
                                    Text(
                                        text = strings.sleepExtend15m,
                                        color = ElectricBlue,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Button(
                                    onClick = onCancelTimer,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ColorError.copy(alpha = 0.22f),
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .tvFocusRing(RoundedCornerShape(10.dp)),
                                ) {
                                    Text(
                                        text = strings.sleepCancelTimer,
                                        color = ColorError,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    SectionCaption(strings.sleepTemplatesLabel)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SLEEP_PRESET_MINUTES.chunked(3).forEachIndexed { rowIdx, rowPresets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowPresets.forEachIndexed { colIdx, mins ->
                                    val isFirst = rowIdx == 0 && colIdx == 0
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .then(if (isFirst) Modifier.focusRequester(initialFocus) else Modifier)
                                            .tvFocusRing(RoundedCornerShape(10.dp))
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(BgElevated)
                                            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                            .clickable {
                                                onStartTimer(mins)
                                                onDismiss()
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = strings.fmtSleepMinutes(mins),
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SectionCaption(strings.sleepCustomLabel)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(BgElevated)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            NumericStepperBox(
                                label = strings.sleepHoursLabel,
                                valueText = String.format(Locale.US, "%02d", customHours),
                                onDecrement = { customHours = (customHours - 1).coerceAtLeast(0) },
                                onIncrement = { customHours = (customHours + 1).coerceAtMost(12) },
                                modifier = Modifier.weight(1f),
                            )
                            NumericStepperBox(
                                label = strings.sleepMinutesLabel,
                                valueText = String.format(Locale.US, "%02d", customMinutes),
                                onDecrement = {
                                    customMinutes = if (customMinutes <= 0) 55 else customMinutes - 5
                                },
                                onIncrement = {
                                    customMinutes = if (customMinutes >= 55) 0 else customMinutes + 5
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Button(
                            onClick = {
                                if (customTotalMinutes > 0) {
                                    onStartTimer(customTotalMinutes)
                                    onDismiss()
                                }
                            },
                            enabled = customTotalMinutes > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .tvFocusRing(RoundedCornerShape(10.dp)),
                        ) {
                            Text(
                                text = strings.sleepStartCustom,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }

                    OffActionSelector(
                        selected = currentOffAction,
                        onSelect = onSelectOffAction,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PowerScheduleDialog(
    initialOnConfig: PowerScheduleConfig,
    initialOffConfig: PowerScheduleConfig,
    initialOffAction: SleepOffAction,
    onSaveAll: (
        onCfg: PowerScheduleConfig,
        offCfg: PowerScheduleConfig,
        offAction: SleepOffAction,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = S.sleepSchedule
    val context = LocalContext.current
    val today = remember { LocalDate.now() }

    var activeTab by remember { mutableStateOf(ScheduleType.POWER_ON) }
    var draftOn by remember {
        mutableStateOf(
            if (initialOnConfig.year <= 0) {
                initialOnConfig.copy(
                    year = today.year,
                    month = today.monthValue,
                    dayOfMonth = today.dayOfMonth,
                )
            } else initialOnConfig
        )
    }
    var draftOff by remember {
        mutableStateOf(
            if (initialOffConfig.year <= 0) {
                initialOffConfig.copy(
                    year = today.year,
                    month = today.monthValue,
                    dayOfMonth = today.dayOfMonth,
                )
            } else initialOffConfig
        )
    }
    var offActionDraft by remember { mutableStateOf(initialOffAction) }

    val currentDraft = if (activeTab == ScheduleType.POWER_ON) draftOn else draftOff
    fun updateCurrent(transform: (PowerScheduleConfig) -> PowerScheduleConfig) {
        if (activeTab == ScheduleType.POWER_ON) {
            draftOn = transform(draftOn)
        } else {
            draftOff = transform(draftOff)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val exactAlarmMissing = remember(activeTab, draftOn.enabled, draftOff.enabled, permissionTick) {
        (draftOn.enabled || draftOff.enabled) && !SleepScheduleManager.canScheduleExactAlarms(context)
    }
    val overlayMissing = remember(activeTab, draftOn.enabled, permissionTick) {
        activeTab == ScheduleType.POWER_ON &&
            draftOn.enabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !SleepScheduleManager.canDrawOverlays(context)
    }

    val nextPreviewMillis = remember(currentDraft) {
        computeNextTriggerMillis(currentDraft, ZonedDateTime.now())
    }
    val nextFormatter = remember {
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm", Locale.getDefault())
    }

    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { initialFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val isWide = maxWidth >= 520.dp
            val maxDialogHeight = (maxHeight - 4.dp).coerceAtLeast(260.dp)

            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = if (isWide) 600.dp else 460.dp)
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxDialogHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgDialog)
                    .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                DialogHeaderRow(
                    icon = Icons.Filled.Schedule,
                    title = strings.powerScheduleTitle,
                    subtitle = if (nextPreviewMillis != null) {
                        val ts = Instant.ofEpochMilli(nextPreviewMillis)
                            .atZone(ZoneId.systemDefault())
                            .format(nextFormatter)
                        strings.fmtScheduleNext(ts)
                    } else {
                        strings.powerScheduleNoneSub
                    },
                    closeContentDescription = S.close,
                    onDismiss = onDismiss,
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = DividerColor,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgSurface)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ScheduleTypeTab(
                        label = strings.scheduleOnTab,
                        selected = activeTab == ScheduleType.POWER_ON,
                        onClick = { activeTab = ScheduleType.POWER_ON },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(initialFocus),
                    )
                    ScheduleTypeTab(
                        label = strings.scheduleOffTab,
                        selected = activeTab == ScheduleType.POWER_OFF,
                        onClick = { activeTab = ScheduleType.POWER_OFF },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusRing(RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(BgElevated)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .clickable { updateCurrent { it.copy(enabled = !it.enabled) } }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = null,
                            tint = if (currentDraft.enabled) ElectricBlue else TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = if (activeTab == ScheduleType.POWER_ON) strings.scheduleEnableOn else strings.scheduleEnableOff,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                            Switch(
                                checked = currentDraft.enabled,
                                onCheckedChange = null,
                                modifier = Modifier
                                    .scale(0.85f)
                                    .focusProperties { canFocus = false },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = AccentBlue,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = BgSurface,
                                    uncheckedBorderColor = DividerColor,
                                ),
                            )
                        }
                    }

                    SectionCaption(strings.scheduleRepeatLabel)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val modeLabels = listOf(
                            ScheduleMode.DAILY to strings.scheduleDaily,
                            ScheduleMode.WEEKDAYS to strings.scheduleWeekdays,
                            ScheduleMode.SPECIFIC_DATE to strings.scheduleSpecificDate,
                        )
                        modeLabels.forEach { (mode, label) ->
                            val selected = currentDraft.mode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .tvFocusRing(RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) AccentBlue.copy(alpha = 0.22f) else BgElevated)
                                    .border(
                                        1.dp,
                                        if (selected) AccentBlue else DividerColor,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { updateCurrent { it.copy(mode = mode) } }
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.White else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (currentDraft.mode == ScheduleMode.WEEKDAYS) {
                        val labels = strings.weekdayShorts
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            (1..7).forEach { dayVal ->
                                val picked = dayVal in currentDraft.daysOfWeek
                                val label = labels.getOrElse(dayVal - 1) { dayVal.toString() }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .tvFocusRing(RoundedCornerShape(8.dp))
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) AccentBlue else BgElevated)
                                        .border(
                                            1.dp,
                                            if (picked) AccentBlue else DividerColor,
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable {
                                            updateCurrent { cfg ->
                                                val nextDays = if (dayVal in cfg.daysOfWeek) {
                                                    cfg.daysOfWeek - dayVal
                                                } else {
                                                    cfg.daysOfWeek + dayVal
                                                }
                                                cfg.copy(daysOfWeek = nextDays)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (picked) Color.White else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    if (currentDraft.mode == ScheduleMode.SPECIFIC_DATE) {
                        SectionCaption("${strings.scheduleDateLabel}: ${formatDateDmy(currentDraft.year, currentDraft.month, currentDraft.dayOfMonth)}")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NumericStepperBox(
                                label = strings.scheduleDayLabel,
                                valueText = String.format(Locale.US, "%02d", currentDraft.dayOfMonth),
                                onDecrement = {
                                    updateCurrent { cfg ->
                                        val next = if (cfg.dayOfMonth <= 1) {
                                            clampDayOfMonth(cfg.year, cfg.month, 31)
                                        } else cfg.dayOfMonth - 1
                                        cfg.copy(dayOfMonth = next)
                                    }
                                },
                                onIncrement = {
                                    updateCurrent { cfg ->
                                        val maxDay = clampDayOfMonth(cfg.year, cfg.month, 31)
                                        val next = if (cfg.dayOfMonth >= maxDay) 1 else cfg.dayOfMonth + 1
                                        cfg.copy(dayOfMonth = next)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            NumericStepperBox(
                                label = strings.scheduleMonthLabel,
                                valueText = String.format(Locale.US, "%02d", currentDraft.month),
                                onDecrement = {
                                    updateCurrent { cfg ->
                                        val m = if (cfg.month <= 1) 12 else cfg.month - 1
                                        cfg.copy(
                                            month = m,
                                            dayOfMonth = clampDayOfMonth(cfg.year, m, cfg.dayOfMonth),
                                        )
                                    }
                                },
                                onIncrement = {
                                    updateCurrent { cfg ->
                                        val m = if (cfg.month >= 12) 1 else cfg.month + 1
                                        cfg.copy(
                                            month = m,
                                            dayOfMonth = clampDayOfMonth(cfg.year, m, cfg.dayOfMonth),
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            NumericStepperBox(
                                label = strings.scheduleYearLabel,
                                valueText = currentDraft.year.toString(),
                                onDecrement = {
                                    updateCurrent { cfg ->
                                        val y = (cfg.year - 1).coerceAtLeast(today.year)
                                        cfg.copy(
                                            year = y,
                                            dayOfMonth = clampDayOfMonth(y, cfg.month, cfg.dayOfMonth),
                                        )
                                    }
                                },
                                onIncrement = {
                                    updateCurrent { cfg ->
                                        val y = (cfg.year + 1).coerceAtMost(today.year + 5)
                                        cfg.copy(
                                            year = y,
                                            dayOfMonth = clampDayOfMonth(y, cfg.month, cfg.dayOfMonth),
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    SectionCaption("${strings.scheduleTimeLabel}: ${formatTimeHm(currentDraft.hour, currentDraft.minute)}")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NumericStepperBox(
                            label = strings.sleepHoursLabel,
                            valueText = String.format(Locale.US, "%02d", currentDraft.hour),
                            onDecrement = {
                                updateCurrent { it.copy(hour = (it.hour + 23) % 24) }
                            },
                            onIncrement = {
                                updateCurrent { it.copy(hour = (it.hour + 1) % 24) }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        NumericStepperBox(
                            label = strings.sleepMinutesLabel,
                            valueText = String.format(Locale.US, "%02d", currentDraft.minute),
                            onDecrement = {
                                updateCurrent { it.copy(minute = (it.minute + 59) % 60) }
                            },
                            onIncrement = {
                                updateCurrent { it.copy(minute = (it.minute + 1) % 60) }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0, 15, 30, 45).forEach { minPreset ->
                            val isChosen = currentDraft.minute == minPreset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .tvFocusRing(RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isChosen) AccentBlue.copy(alpha = 0.22f) else BgElevated)
                                    .border(
                                        1.dp,
                                        if (isChosen) AccentBlue else DividerColor,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .clickable { updateCurrent { it.copy(minute = minPreset) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = String.format(Locale.US, ":%02d", minPreset),
                                    color = if (isChosen) Color.White else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    if (activeTab == ScheduleType.POWER_OFF) {
                        OffActionSelector(
                            selected = offActionDraft,
                            onSelect = { offActionDraft = it },
                        )
                    }

                    if (exactAlarmMissing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        PermissionHintCard(
                            message = strings.scheduleExactAlarmHint,
                            actionLabel = strings.scheduleExactAlarmAction,
                            onAction = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                    )
                                }.onFailure {
                                    Toast.makeText(context, strings.scheduleExactAlarmHint, Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }

                    if (overlayMissing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PermissionHintCard(
                            message = strings.scheduleOverlayHint,
                            actionLabel = strings.scheduleOverlayAction,
                            onAction = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                    )
                                }.onFailure {
                                    Toast.makeText(context, strings.scheduleOverlayHint, Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }

                    if (activeTab == ScheduleType.POWER_ON) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgSurface)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.scheduleStandbyNote,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        val now = ZonedDateTime.now()
                        val onValid = !draftOn.enabled || computeNextTriggerMillis(draftOn, now) != null
                        val offValid = !draftOff.enabled || computeNextTriggerMillis(draftOff, now) != null
                        if (!onValid || !offValid) {
                            Toast.makeText(context, strings.scheduleInvalidDateToast, Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        onSaveAll(draftOn, draftOff, offActionDraft)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .tvFocusRing(RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        text = strings.scheduleSaveAction,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogHeaderRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    closeContentDescription: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentBlue.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricBlue,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .size(44.dp)
                .tvFocusRing(CircleShape),
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = closeContentDescription,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SectionCaption(text: String) {
    Text(
        text = text,
        color = TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun NumericStepperBox(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(BgSurface)
            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .tvFocusRing(CircleShape)
                    .clip(CircleShape)
                    .background(BgElevated)
                    .clickable(onClick = onDecrement),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = "-",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = valueText,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .tvFocusRing(CircleShape)
                    .clip(CircleShape)
                    .background(BgElevated)
                    .clickable(onClick = onIncrement),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "+",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun OffActionSelector(
    selected: SleepOffAction,
    onSelect: (SleepOffAction) -> Unit,
) {
    val strings = S.sleepSchedule
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionCaption(strings.sleepActionWhenDone)
        val options = listOf(
            Triple(SleepOffAction.STOP_PLAYBACK, strings.sleepActionStopOnly, strings.sleepActionStopOnlySub),
            Triple(SleepOffAction.CLOSE_APP, strings.sleepActionCloseApp, strings.sleepActionCloseAppSub),
        )
        options.forEach { (action, title, sub) ->
            val isChosen = selected == action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRing(RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isChosen) AccentBlue.copy(alpha = 0.16f) else BgElevated)
                    .border(
                        1.dp,
                        if (isChosen) AccentBlue else DividerColor,
                        RoundedCornerShape(10.dp),
                    )
                    .selectable(
                        selected = isChosen,
                        role = Role.RadioButton,
                        onClick = { onSelect(action) },
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                    )
                    Text(
                        text = sub,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = if (isChosen) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isChosen) ElectricBlue else TextMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ScheduleTypeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .tvFocusRing(RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentBlue else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else TextSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PermissionHintCard(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AccentBlue.copy(alpha = 0.10f))
            .border(1.dp, AccentBlue.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = message,
            color = TextPrimary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
        OutlinedButton(
            onClick = onAction,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .height(44.dp)
                .tvFocusRing(RoundedCornerShape(8.dp)),
        ) {
            Text(
                text = actionLabel,
                color = ElectricBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
