package com.baixatube.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.baixatube.app.core.media.MediaStoreHelper
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class BaixaTubeApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var mediaStoreHelper: MediaStoreHelper

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        appScope.launch {
            runCatching { mediaStoreHelper.cleanupStaleWorkFiles() }
            runCatching {
                YoutubeDL.getInstance().init(this@BaixaTubeApplication)
                FFmpeg.getInstance().init(this@BaixaTubeApplication)
                Aria2c.getInstance().init(this@BaixaTubeApplication)
                YoutubeDL.getInstance().updateYoutubeDL(
                    this@BaixaTubeApplication,
                    YoutubeDL.UpdateChannel._STABLE
                )
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                "Downloads e Conversões",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progresso de downloads de vídeo e conversão simultânea para MP3"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "baixatube_downloads"
    }
}
