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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps saving alive while Relay is in the background: a foreground service with a live progress
 * notification ("Saving 2 of 5", song, phase, % bar, Cancel) and a wake lock so the CPU doesn't
 * sleep in the middle of a conversion.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels()
        startForeground(NOTIFICATION_ID, ongoing("Starting...", "", 0, 0, true), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        if (intent?.action == ACTION_CANCEL) Downloader.cancelAll()

        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Relay:saving")
                .apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }
        }

        if (watcher == null) {
            watcher = scope.launch {
                Downloader.jobs.collect { jobs ->
                    val active = jobs.values.filter {
                        it.state == Downloader.State.QUEUED || it.state == Downloader.State.WORKING
                    }
                    val batch = Downloader.batch.value
                    if (active.isEmpty()) {
                        if (batch.total > 0) postFinished(batch)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val w = active.firstOrNull { it.state == Downloader.State.WORKING } ?: active.first()
                        val n = minOf(batch.finished + 1, batch.total)
                        val phase = w.phase.ifBlank { "Working" }
                        val indeterminate = w.progress <= 0f || phase == "Converting" || phase == "Tagging" || phase == "Preparing"
                        manager().notify(
                            NOTIFICATION_ID,
                            ongoing("Saving $n of ${batch.total}", "${w.song.label}  \u2022  $phase" +
                                (if (!indeterminate) " ${w.progress.toInt()}%" else ""), w.progress.toInt(), 100, indeterminate)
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
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun manager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun createChannels() {
        manager().createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Saving songs", NotificationManager.IMPORTANCE_LOW)
        )
        manager().createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Saving finished", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this, 1,
        Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun ongoing(title: String, text: String, done: Int, total: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(total, done, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent())
            .build()

    private fun postFinished(batch: Downloader.Batch) {
        val saved = batch.finished - batch.failed
        val text = buildString {
            append(if (saved == 1) "1 song saved" else "$saved songs saved")
            if (batch.failed > 0) append(", ${batch.failed} failed")
        }
        manager().notify(
            RESULT_ID,
            NotificationCompat.Builder(this, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Saving finished")
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build()
        )
    }

    companion object {
        private const val CHANNEL_PROGRESS = "saving"
        private const val CHANNEL_DONE = "saving_done"
        private const val NOTIFICATION_ID = 1
        private const val RESULT_ID = 2
        private const val ACTION_CANCEL = "com.relay.pacompanion.CANCEL_SAVING"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }
}
