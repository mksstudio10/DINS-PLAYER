package com.dinsplayer.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Player preferences cached in memory.
 *
 * [com.dinsplayer.app.core.player.Media3Manager] builds the ExoPlayer instance on whatever
 * thread first calls [init], and DataStore has no synchronous read. Blocking there would risk
 * an ANR, so the values are loaded once from Application.onCreate (before any Activity) and
 * refreshed by the settings screen on every change.
 */
object PlayerSettings {

    const val BUFFER_16S = 0
    const val BUFFER_32S = 1
    const val BUFFER_64S = 2

    @Volatile
    var bufferPreset: Int = BUFFER_32S
        private set

    @Volatile
    var hwDecode: Boolean = true
        private set

    @Volatile
    var audioSyncMs: Long = 0L
        private set

    @Volatile
    private var loaded = false

    @Volatile
    private var bufferDirty = false
    @Volatile
    private var hwDecodeDirty = false
    @Volatile
    private var audioSyncDirty = false

    fun preloadAsync(context: Context) {
        if (loaded) return
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            load(appCtx)
            com.dinsplayer.app.core.player.Media3Manager.setAudioSyncMs(audioSyncMs)
            com.dinsplayer.app.core.player.Media3Manager.applyBufferPresetIfIdle()
        }
    }

    fun load(context: Context) {
        if (loaded) return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            preloadAsync(context)
            return
        }
        loadBlocking(context)
    }

    @Synchronized
    private fun loadBlocking(context: Context) {
        if (loaded) return
        try {
            runBlocking {
                val p = context.applicationContext.settingsDataStore.data.first()
                if (!bufferDirty) bufferPreset = p[KEY_BUFFER_SIZE] ?: BUFFER_32S
                if (!hwDecodeDirty) hwDecode = p[KEY_HW_DECODING] ?: true
                if (!audioSyncDirty) audioSyncMs = (p[KEY_AUDIO_SYNC] ?: 0f).toLong()
            }
            loaded = true
        } catch (e: Exception) {
            // Unreadable prefs must not stop playback; the defaults above are usable.
            android.util.Log.w("PlayerSettings", "load failed: ${e.message}")
        }
    }

    fun updateBuffer(preset: Int) {
        bufferDirty = true
        bufferPreset = preset
        com.dinsplayer.app.core.player.Media3Manager.applyBufferPresetIfIdle()
    }

    fun updateHwDecode(enabled: Boolean) {
        hwDecodeDirty = true
        hwDecode = enabled
    }

    fun updateAudioSync(ms: Long) {
        audioSyncDirty = true
        audioSyncMs = ms
    }
}
