package com.relay.pacompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the process alive while songs are being saved, and shows progress in a notification. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(NOTIFICATION_ID, ongoing("Starting...", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        if (watcher == null) {
            watcher = scope.launch {
                Downloader.jobs.collect { jobs ->
                    val active = jobs.values.filter {
                        it.state == Downloader.State.QUEUED || it.state == Downloader.State.WORKING
                    }
                    if (active.isEmpty()) {
                        postFinished(jobs.values.count { it.state == Downloader.State.DONE },
                            jobs.values.count { it.state == Downloader.State.FAILED })
                        stopSelf()
                    } else {
                        val working = active.firstOrNull { it.state == Downloader.State.WORKING } ?: active.first()
                        manager().notify(
                            NOTIFICATION_ID,
                            ongoing("${working.song.label} (${active.size} left)", working.progress.toInt(), 100)
                        )
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 can stop dataSync services after the platform's time budget; stop cleanly. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        watcher?.cancel()
        watcher = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        watcher?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun manager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun createChannel() {
        manager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Saving songs", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun ongoing(text: String, done: Int, total: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Saving to your music")
            .setContentText(text)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .build()

    private fun postFinished(saved: Int, failed: Int) {
        val text = buildString {
            append("$saved saved")
            if (failed > 0) append(", $failed failed")
        }
        manager().notify(
            RESULT_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Saving finished")
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build()
        )
    }

    companion object {
        private const val CHANNEL_ID = "saving"
        private const val NOTIFICATION_ID = 1
        private const val RESULT_ID = 2

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }
}
