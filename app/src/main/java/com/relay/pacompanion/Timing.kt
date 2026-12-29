package com.relay.pacompanion

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stage timings for saves, so slowness can be traced to a real cause (shown on the Setup tab and
 * in logcat under "RelayTiming"). Stages run partly in parallel, so each is stamped with the time
 * since the save started rather than its own duration.
 */
object Timing {
    private val _recent = MutableStateFlow<List<String>>(emptyList())
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    class Run(private val label: String) {
        private val start = SystemClock.elapsedRealtime()
        private val parts = ArrayList<String>()

        @Synchronized
        fun mark(stage: String) {
            parts.add("$stage @${seconds(SystemClock.elapsedRealtime() - start)}")
        }

        fun finish(outcome: String) {
            val line = "$label  -  $outcome in ${seconds(SystemClock.elapsedRealtime() - start)}\n" +
                parts.joinToString("  |  ")
            Log.i("RelayTiming", line)
            _recent.value = (listOf(line) + _recent.value).take(8)
        }

        private fun seconds(ms: Long): String = "%.1fs".format(ms / 1000.0)
    }

    fun start(label: String): Run = Run(label)
}
