package app.meta

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.*
import android.provider.Settings
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

class MonitorService : LifecycleService() {
    private val watched = mapOf(
        "com.instagram.android" to "Instagram",
        "com.google.android.youtube" to "YouTube"
    )
    private var current = ""
    private var active = 0L
    private var away = 0L
    private var next = 0L
    private var started = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("m", "Monitoring", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "m")
            .setContentTitle("META is watching for Instagram and YouTube")
            .setSmallIcon(android.R.drawable.ic_menu_view).build())
        if (!started) { started = true; lifecycleScope.launch { monitor() } }
        return START_STICKY
    }

    private suspend fun monitor() {
        val usage = getSystemService(UsageStatsManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        var last = SystemClock.elapsedRealtime()
        while (true) {
            delay(if (power.isInteractive) 3000 else 15000)
            val now = SystemClock.elapsedRealtime()
            val step = now - last
            last = now
            val wall = System.currentTimeMillis()
            val events = usage.queryEvents(wall - 20000, wall)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) current = e.packageName
            }
            val p = prefs.data.first()
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val from = p[FROM] ?: 0
            val to = p[TO] ?: 24
            val scheduled = if (from <= to) hour >= from && hour < to else hour >= from || hour < to
            val snoozed = wall < (p[SNOOZE] ?: 0L)
            val short = p[SHORTS] != true || !ShortsService.running || ShortsService.visible
            val name = watched[current]?.takeIf { scheduled && !snoozed && short && p[booleanPreferencesKey("skip$it")] != true }
            if (name == null || !power.isInteractive) {
                away += step
                if (away > 10 * 60000) { active = 0; next = 0 }
                continue
            }
            away = 0
            active += step
            if (next == 0L) next = (p[FIRST] ?: 5) * 60000L
            if (active >= next && Settings.canDrawOverlays(this)) {
                val min = p[MIN] ?: 7
                val max = maxOf(min, p[MAX] ?: 12)
                next = active + Random.nextLong(min * 60000L, max * 60000L + 1)
                startActivity(Intent(this, ReflectActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("app", name)
                    .putExtra("minutes", (active / 60000).toInt()))
            }
        }
    }
}
