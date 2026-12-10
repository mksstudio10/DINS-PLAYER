package com.dinsplayer.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Bundle
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.dinsplayer.app.core.epg.EpgManager
import com.dinsplayer.app.core.network.LiveTvChannelCache
import com.dinsplayer.app.core.network.SharedHttpClient
import com.dinsplayer.app.core.schedule.SleepScheduleManager

class DinsApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // Preload on Dispatchers.IO so Application.onCreate never stalls the main thread on disk I/O;
        // Media3Manager/MultiStreamManager still call load() synchronously as a fallback.
        com.dinsplayer.app.data.PlayerSettings.preloadAsync(this)
        com.dinsplayer.app.core.network.PlaylistProtection.preloadAsync(this)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                SleepScheduleManager.registerActivity(activity)
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                SleepScheduleManager.unregisterActivity(activity)
            }
        })

        SleepScheduleManager.syncFromStoreAsync(this)
    }

    override fun newImageLoader(): ImageLoader {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memCachePercent = if (am?.isLowRamDevice == true) 0.10 else 0.16
        return ImageLoader.Builder(this)
            .okHttpClient { SharedHttpClient.newBuilder().build() }
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .allowRgb565(true)
            .crossfade(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(memCachePercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.04)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            runCatching { Coil.imageLoader(this).memoryCache?.clear() }
            SharedHttpClient.evictIdleConnections()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            EpgManager.clearNormCache()
            LiveTvChannelCache.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { Coil.imageLoader(this).memoryCache?.clear() }
        SharedHttpClient.evictIdleConnections()
        EpgManager.clearNormCache()
        LiveTvChannelCache.clear()
    }
}
