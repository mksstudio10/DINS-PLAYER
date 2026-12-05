package com.dinsplayer.app.core.schedule

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import com.dinsplayer.app.MainActivity
import com.dinsplayer.app.R
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.core.player.Media3Manager
import com.dinsplayer.app.core.player.MultiStreamManager
import com.dinsplayer.app.core.player.PlayerService
import com.dinsplayer.app.data.KEY_SCHEDULE_OFF_RAW
import com.dinsplayer.app.data.KEY_SCHEDULE_ON_RAW
import com.dinsplayer.app.data.KEY_SLEEP_END_EPOCH_MS
import com.dinsplayer.app.data.KEY_SLEEP_OFF_ACTION
import com.dinsplayer.app.data.settingsDataStore
import com.dinsplayer.app.features.multistream.MultiPlayerActivity
import com.dinsplayer.app.features.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.time.ZonedDateTime

internal object SleepScheduleManager {

    private const val TAG = "SleepScheduleManager"
    private const val NOTIF_CHANNEL_ID = "dins_player_schedule"
    private const val NOTIF_ID_SCHEDULE_ON = 7201

    const val ACTION_SLEEP_FIRE = "com.dinsplayer.app.action.SLEEP_FIRE"
    const val ACTION_SCHEDULE_ON = "com.dinsplayer.app.action.SCHEDULE_ON"
    const val ACTION_SCHEDULE_OFF = "com.dinsplayer.app.action.SCHEDULE_OFF"
    const val EXTRA_WAKE_FROM_SCHEDULE = "extra_wake_from_schedule"

    private const val REQ_SLEEP = 7101
    private const val REQ_ON = 7102
    private const val REQ_OFF = 7103

    private val _sleepEndEpochMs = MutableStateFlow(0L)
    val sleepEndEpochMs: StateFlow<Long> = _sleepEndEpochMs.asStateFlow()

    private val activityRefs = mutableListOf<WeakReference<Activity>>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduleMutex = Mutex()

    fun registerActivity(activity: Activity) {
        synchronized(activityRefs) {
            activityRefs.removeAll { it.get() == null || it.get() === activity }
            activityRefs.add(WeakReference(activity))
        }
    }

    fun unregisterActivity(activity: Activity) {
        synchronized(activityRefs) {
            activityRefs.removeAll { it.get() == null || it.get() === activity }
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun canDrawOverlays(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return Settings.canDrawOverlays(context)
    }

    suspend fun startSleepTimer(context: Context, durationMinutes: Int): Long = scheduleMutex.withLock {
        val appCtx = context.applicationContext
        val safeMinutes = durationMinutes.coerceAtLeast(1)
        val endMs = System.currentTimeMillis() + safeMinutes * 60_000L
        appCtx.settingsDataStore.edit { prefs ->
            prefs[KEY_SLEEP_END_EPOCH_MS] = endMs
        }
        _sleepEndEpochMs.value = endMs
        scheduleAlarm(appCtx, REQ_SLEEP, ACTION_SLEEP_FIRE, endMs)
        endMs
    }

    suspend fun extendSleepTimer(context: Context, extraMinutes: Int): Long = scheduleMutex.withLock {
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        val storedEnd = if (_sleepEndEpochMs.value > now) {
            _sleepEndEpochMs.value
        } else {
            appCtx.settingsDataStore.data.first()[KEY_SLEEP_END_EPOCH_MS] ?: 0L
        }
        val base = maxOf(storedEnd, now)
        val endMs = base + extraMinutes.coerceAtLeast(1) * 60_000L
        appCtx.settingsDataStore.edit { prefs ->
            prefs[KEY_SLEEP_END_EPOCH_MS] = endMs
        }
        _sleepEndEpochMs.value = endMs
        scheduleAlarm(appCtx, REQ_SLEEP, ACTION_SLEEP_FIRE, endMs)
        endMs
    }

    suspend fun cancelSleepTimer(context: Context) = scheduleMutex.withLock {
        val appCtx = context.applicationContext
        appCtx.settingsDataStore.edit { prefs ->
            prefs[KEY_SLEEP_END_EPOCH_MS] = 0L
        }
        _sleepEndEpochMs.value = 0L
        cancelAlarm(appCtx, REQ_SLEEP, ACTION_SLEEP_FIRE)
    }

    suspend fun setSleepOffAction(context: Context, action: SleepOffAction) {
        context.applicationContext.settingsDataStore.edit { prefs ->
            prefs[KEY_SLEEP_OFF_ACTION] = action.key
        }
    }

    suspend fun saveSchedule(
        context: Context,
        type: ScheduleType,
        config: PowerScheduleConfig,
        anchorNow: ZonedDateTime = ZonedDateTime.now(),
    ): Long? = scheduleMutex.withLock {
        val appCtx = context.applicationContext
        val key = if (type == ScheduleType.POWER_ON) KEY_SCHEDULE_ON_RAW else KEY_SCHEDULE_OFF_RAW
        val reqCode = if (type == ScheduleType.POWER_ON) REQ_ON else REQ_OFF
        val action = if (type == ScheduleType.POWER_ON) ACTION_SCHEDULE_ON else ACTION_SCHEDULE_OFF

        appCtx.settingsDataStore.edit { prefs ->
            prefs[key] = config.serialize()
        }

        val nextTrigger = computeNextTriggerMillis(config, anchorNow)
        if (nextTrigger != null) {
            scheduleAlarm(appCtx, reqCode, action, nextTrigger)
        } else {
            cancelAlarm(appCtx, reqCode, action)
        }
        nextTrigger
    }

    fun syncFromStoreAsync(context: Context) {
        val appCtx = context.applicationContext
        ioScope.launch {
            runCatching { syncAllAlarms(appCtx) }
                .onFailure { Log.w(TAG, "syncFromStoreAsync failed: ${it.message}") }
        }
    }

    suspend fun syncAllAlarms(context: Context) = scheduleMutex.withLock {
        val appCtx = context.applicationContext
        val prefs = appCtx.settingsDataStore.data.first()
        val nowMs = System.currentTimeMillis()
        val nowZdt = ZonedDateTime.now()

        val sleepEnd = prefs[KEY_SLEEP_END_EPOCH_MS] ?: 0L
        if (sleepEnd > nowMs) {
            _sleepEndEpochMs.value = sleepEnd
            scheduleAlarm(appCtx, REQ_SLEEP, ACTION_SLEEP_FIRE, sleepEnd)
        } else {
            _sleepEndEpochMs.value = 0L
            if (sleepEnd != 0L) {
                appCtx.settingsDataStore.edit { it[KEY_SLEEP_END_EPOCH_MS] = 0L }
            }
            cancelAlarm(appCtx, REQ_SLEEP, ACTION_SLEEP_FIRE)
        }

        val onConfig = PowerScheduleConfig.deserialize(
            prefs[KEY_SCHEDULE_ON_RAW],
            defaultHour = 7,
            defaultMinute = 0,
        )
        val nextOn = computeNextTriggerMillis(onConfig, nowZdt)
        if (nextOn != null) {
            scheduleAlarm(appCtx, REQ_ON, ACTION_SCHEDULE_ON, nextOn)
        } else {
            if (onConfig.enabled && onConfig.mode == ScheduleMode.SPECIFIC_DATE) {
                appCtx.settingsDataStore.edit {
                    it[KEY_SCHEDULE_ON_RAW] = onConfig.copy(enabled = false).serialize()
                }
            }
            cancelAlarm(appCtx, REQ_ON, ACTION_SCHEDULE_ON)
        }

        val offConfig = PowerScheduleConfig.deserialize(
            prefs[KEY_SCHEDULE_OFF_RAW],
            defaultHour = 23,
            defaultMinute = 0,
        )
        val nextOff = computeNextTriggerMillis(offConfig, nowZdt)
        if (nextOff != null) {
            scheduleAlarm(appCtx, REQ_OFF, ACTION_SCHEDULE_OFF, nextOff)
        } else {
            if (offConfig.enabled && offConfig.mode == ScheduleMode.SPECIFIC_DATE) {
                appCtx.settingsDataStore.edit {
                    it[KEY_SCHEDULE_OFF_RAW] = offConfig.copy(enabled = false).serialize()
                }
            }
            cancelAlarm(appCtx, REQ_OFF, ACTION_SCHEDULE_OFF)
        }
    }

    internal suspend fun executePowerOff(context: Context, action: SleepOffAction) {
        val appCtx = context.applicationContext
        // Run synchronously on Main before the BroadcastReceiver calls pendingResult.finish(),
        // so Doze never freezes the process while playback stop/activity finish is pending.
        withContext(Dispatchers.Main.immediate) {
            runCatching { Media3Manager.stop() }
            runCatching { MultiStreamManager.releaseAll() }
            runCatching { appCtx.stopService(Intent(appCtx, PlayerService::class.java)) }

            val snapshot = synchronized(activityRefs) {
                activityRefs.mapNotNull { it.get() }
            }
            if (action == SleepOffAction.CLOSE_APP) {
                snapshot.forEach { act ->
                    runCatching {
                        act.finishAndRemoveTask()
                    }.onFailure {
                        runCatching { act.finish() }
                    }
                }
            } else {
                snapshot.filter { it is PlayerActivity || it is MultiPlayerActivity }.forEach { act ->
                    runCatching { act.finish() }
                }
            }
        }
    }

    internal suspend fun executePowerOn(context: Context) {
        val appCtx = context.applicationContext
        val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra(EXTRA_WAKE_FROM_SCHEDULE, true)
        }

        val launched = withContext(Dispatchers.Main.immediate) {
            runCatching { appCtx.startActivity(launchIntent) }
                .onFailure { Log.w(TAG, "Auto-start activity launch blocked: ${it.message}") }
                .isSuccess
        }

        if (!launched || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            postPowerOnNotification(appCtx, launchIntent)
        }
    }

    private fun postPowerOnNotification(context: Context, launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                val channel = NotificationChannel(
                    NOTIF_CHANNEL_ID,
                    S.sleepSchedule.powerScheduleTitle,
                    NotificationManager.IMPORTANCE_HIGH,
                )
                nm.createNotificationChannel(channel)
            }
            val contentPending = PendingIntent.getActivity(
                context,
                REQ_ON,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val allowFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                nm?.canUseFullScreenIntent() == true
            } else {
                true
            }
            val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_dins_logo)
                .setContentTitle(S.sleepSchedule.scheduleOnNotifTitle)
                .setContentText(S.sleepSchedule.scheduleOnNotifBody)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(contentPending)
            if (allowFullScreen) {
                builder.setFullScreenIntent(contentPending, true)
            }
            NotificationManagerCompat.from(context).notify(NOTIF_ID_SCHEDULE_ON, builder.build())
        }.onFailure {
            Log.w(TAG, "Failed to post power-on notification: ${it.message}")
        }
    }

    private fun scheduleAlarm(
        context: Context,
        requestCode: Int,
        action: String,
        triggerAtMillis: Long,
    ) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SleepScheduleReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }.onFailure {
            Log.w(TAG, "Exact/idle alarm fallback failed for $action: ${it.message}")
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi) }
        }
    }

    private fun cancelAlarm(context: Context, requestCode: Int, action: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SleepScheduleReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }
}
