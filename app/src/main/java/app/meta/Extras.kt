package app.meta

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.datastore.preferences.core.*
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

val SHORTS = booleanPreferencesKey("shortsOnly")
val ON = booleanPreferencesKey("on")
val SNOOZE = longPreferencesKey("snooze")
val CHAT = stringPreferencesKey("chat")

// Looks only for the Shorts/Reels player; reads and stores no screen text.
// View ids are app internals and may change with any update.
class ShortsService : AccessibilityService() {
    companion object {
        @Volatile var running = false
        @Volatile var visible = false
    }
    override fun onServiceConnected() { running = true }
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return
        visible = listOf("com.google.android.youtube:id/reel_recycler", "com.instagram.android:id/clips_viewer_view_pager")
            .any { id -> root.findAccessibilityNodeInfosByViewId(id).any { it.isVisibleToUser } }
    }
    override fun onInterrupt() {}
    override fun onDestroy() { running = false; super.onDestroy() }
}

class Boot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            if (context.prefs.data.first()[ON] == true)
                context.startForegroundService(Intent(context, MonitorService::class.java))
            pending.finish()
        }
    }
}

// Updates the reflection profile every 5 new entries, then any due reviews.
suspend fun sync(dao: ReflectionDao) {
    val rows = dao.all().first()
    val notes = dao.insights().first()
    val profile = notes.firstOrNull { it.kind == "Profile" }
    if (rows.count { it.time > (profile?.time ?: 0L) } >= 5) {
        Ai.generate("Update a compact, tentative reflection profile (themes, intentions versus behaviour, " +
            "reasoning habits, open questions) in under 120 words. No diagnoses or personality labels.\n" +
            "Current profile: ${profile?.text ?: "none"}\nNew entries:\n" +
            rows.take(10).joinToString("\n") { "Q: ${it.question}\nA: ${it.answer.take(200)}" })
            ?.let { dao.put(Insight(id = profile?.id ?: 0, kind = "Profile", text = it)) }
    }
    autoReview(dao)
    val month = System.currentTimeMillis() - 30 * 86400000L
    if (rows.any { it.time < month } && notes.none { it.kind == "Monthly review" && it.time > month })
        summarise(dao, "Monthly review", 30)
}

class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        Gemma.init(applicationContext)
        try { sync(Db.get(applicationContext).dao()) } finally { Gemma.release() }
        return Result.success()
    }
}

// Daily, only while charging and idle. Gemini Nano refuses background use, so this helps Gemma only.
fun scheduleSync(c: Context) {
    val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build())
        .build()
    WorkManager.getInstance(c).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, request)
}
