package com.kinobox.movie

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.kinobox.movie.data.KinoRepository
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.local.KinoDatabase
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class KinoApp : Application(), ImageLoaderFactory {
    val database: KinoDatabase by lazy { KinoDatabase.getInstance(this) }
    val api: MovieBoxApi by lazy { MovieBoxApi() }
    val downloadManager: DownloadManager by lazy { DownloadManager(this, database) }
    val repository: KinoRepository by lazy {
        KinoRepository(
            api = api,
            cacheDao = database.cacheDao(),
            watchlistDao = database.watchlistDao(),
            feedbackDao = database.feedbackDao()
        )
    }

    @Volatile
    var hasShownLaunchSplash: Boolean = false

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("kino_poster_cache"))
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
    }
}
