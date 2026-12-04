package com.kinobox.movie

import android.app.Application
import com.kinobox.movie.data.api.MovieBoxApi
import com.kinobox.movie.data.download.DownloadManager
import com.kinobox.movie.data.local.KinoDatabase

class KinoApp : Application() {
    val database: KinoDatabase by lazy { KinoDatabase.getInstance(this) }
    val api: MovieBoxApi by lazy { MovieBoxApi() }
    val downloadManager: DownloadManager by lazy { DownloadManager(this, database) }
}
