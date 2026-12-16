package com.bmkf.tv

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.bmkf.tv.data.livetv.LiveTvRepository
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.data.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BmkfTvApp : Application(), ImageLoaderFactory {

    lateinit var storage: LocalStorage
        private set

    lateinit var repository: MovieRepository
        private set

    lateinit var liveTvRepository: LiveTvRepository
        private set

    lateinit var updateManager: AppUpdateManager
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        storage = LocalStorage(this)
        repository = MovieRepository(storage)
        liveTvRepository = LiveTvRepository(this, storage)
        updateManager = AppUpdateManager(this, storage)
        liveTvRepository.startPeriodicEpgRefresh(appScope)

        // Periodic 15-minute background sync for healed domains + Note 8 4-domain speed telemetry
        appScope.launch {
            while (isActive) {
                val res = runCatching { SourceDirectorySync.syncNow(storage) }.getOrNull()
                if (res != null && res.changedFields.contains("vmttvUrl")) {
                    runCatching { liveTvRepository.refreshPlaylist(force = true) }
                }
                runCatching { updateManager.checkForUpdate(manual = false) }
                delay(15L * 60L * 1000L)
            }
        }
        appScope.launch {
            val s = storage.settings.value
            runCatching { AdultContentFilter.syncRemoteAdultSlugs(s.kkPhimBaseUrl, s.k20ManifestUrl) }
        }
        appScope.launch {
            runCatching { liveTvRepository.loadInitialIfNeeded() }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(HttpClient.imageOkHttp)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.14)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(false)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Coil.imageLoader(this).memoryCache?.clear()
            repository.trimCaches()
            liveTvRepository.trimCaches()
        }
    }
}
