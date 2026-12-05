package com.dinsplayer.app.core.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlayerService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    companion object {
        private const val CHANNEL_ID = "dins_player_playback"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        setMediaNotificationProvider(
            androidx.media3.session.DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL_ID)
                .build()
        )
        Media3Manager.init(applicationContext)
        initSession()
    }

    private fun initSession() {
        val currentPlayer = Media3Manager.getPlayer() ?: run {
            Media3Manager.init(applicationContext)
            Media3Manager.getPlayer()
        } ?: return

        val existing = mediaSession
        if (existing != null) {
            if (existing.player === currentPlayer) return
            existing.release()
            mediaSession = null
        }

        mediaSession = MediaSession.Builder(this, currentPlayer).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        initSession()
        return mediaSession
    }

    override fun onDestroy() {
        isRunning = false
        mediaSession?.run {
            release()
            mediaSession = null
        }
        if (!com.dinsplayer.app.MainActivity.hasActiveInstance() &&
            !com.dinsplayer.app.features.player.PlayerActivity.hasActiveInstance()
        ) {
            Media3Manager.release()
        }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pemutaran Media",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Notifikasi pemutaran DINS Player" }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }
}
