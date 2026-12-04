package com.dinsplayer.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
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
        return ImageLoader.Builder(this)
            .okHttpClient {
                com.dinsplayer.app.core.network.FallbackDns
                    .configure(okhttp3.OkHttpClient.Builder())
                    .build()
            }
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }
}
