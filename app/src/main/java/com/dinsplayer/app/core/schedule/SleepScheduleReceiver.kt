package com.dinsplayer.app.core.schedule

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.dinsplayer.app.data.KEY_SCHEDULE_OFF_RAW
import com.dinsplayer.app.data.KEY_SCHEDULE_ON_RAW
import com.dinsplayer.app.data.KEY_SLEEP_END_EPOCH_MS
import com.dinsplayer.app.data.KEY_SLEEP_OFF_ACTION
import com.dinsplayer.app.data.settingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime

class SleepScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    val prefs = appCtx.settingsDataStore.data.first()
                    val offAction = SleepOffAction.fromKey(prefs[KEY_SLEEP_OFF_ACTION])

                    when (action) {
                        SleepScheduleManager.ACTION_SLEEP_FIRE -> {
                            val sleepEnd = prefs[KEY_SLEEP_END_EPOCH_MS] ?: 0L
                            if (sleepEnd > 0L && sleepEnd <= System.currentTimeMillis() + 5_000L) {
                                SleepScheduleManager.cancelSleepTimer(appCtx)
                                SleepScheduleManager.executePowerOff(appCtx, offAction)
                            }
                        }
                        SleepScheduleManager.ACTION_SCHEDULE_OFF -> {
                            val cfg = PowerScheduleConfig.deserialize(
                                prefs[KEY_SCHEDULE_OFF_RAW],
                                defaultHour = 23,
                                defaultMinute = 0,
                            )
                            if (cfg.enabled) {
                                SleepScheduleManager.executePowerOff(appCtx, offAction)
                                val updated = if (cfg.mode == ScheduleMode.SPECIFIC_DATE) {
                                    cfg.copy(enabled = false)
                                } else {
                                    cfg
                                }
                                SleepScheduleManager.saveSchedule(
                                    appCtx,
                                    ScheduleType.POWER_OFF,
                                    updated,
                                    anchorNow = ZonedDateTime.now().plusMinutes(1),
                                )
                            }
                        }
                        SleepScheduleManager.ACTION_SCHEDULE_ON -> {
                            val cfg = PowerScheduleConfig.deserialize(
                                prefs[KEY_SCHEDULE_ON_RAW],
                                defaultHour = 7,
                                defaultMinute = 0,
                            )
                            if (cfg.enabled) {
                                SleepScheduleManager.executePowerOn(appCtx)
                                val updated = if (cfg.mode == ScheduleMode.SPECIFIC_DATE) {
                                    cfg.copy(enabled = false)
                                } else {
                                    cfg
                                }
                                SleepScheduleManager.saveSchedule(
                                    appCtx,
                                    ScheduleType.POWER_ON,
                                    updated,
                                    anchorNow = ZonedDateTime.now().plusMinutes(1),
                                )
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e("SleepScheduleReceiver", "Schedule receiver error", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class SleepScheduleBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        if (!supported) return

        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    SleepScheduleManager.syncAllAlarms(appCtx)
                }
            } catch (t: Throwable) {
                Log.e("SleepScheduleReceiver", "Boot receiver error", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
