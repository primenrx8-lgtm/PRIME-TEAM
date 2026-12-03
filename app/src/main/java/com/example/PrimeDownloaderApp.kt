package com.example

import android.app.Application
import com.example.data.download.DownloadRepository
import com.example.data.local.AppDatabase
import com.example.data.preferences.PreferencesRepository
import com.example.data.remote.VideoInspectorService
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(app: Application) {
    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "PrimeDownloader/1.0 (Android)")
                    .build()
                chain.proceed(req)
            }
            .build()
    }

    val database: AppDatabase by lazy { AppDatabase.getInstance(app) }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(app) }
    val videoInspectorService: VideoInspectorService by lazy { VideoInspectorService(okHttpClient) }
    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            context = app,
            dao = database.downloadHistoryDao(),
            preferencesRepository = preferencesRepository,
            okHttpClient = okHttpClient
        )
    }
}

class PrimeDownloaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
