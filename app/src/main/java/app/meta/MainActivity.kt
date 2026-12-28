package app.meta

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val dao = Db.get(this).dao()
        setContent {
            MaterialTheme(darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val entries by dao.all().collectAsState(emptyList())
                    val p by prefs.data.collectAsState(null)
                    var confirm by remember { mutableStateOf<Long?>(null) }
                    LazyColumn(Modifier.safeDrawingPadding().padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("META", style = MaterialTheme.typography.headlineMedium)
                            TextButton({ open(Settings.ACTION_USAGE_ACCESS_SETTINGS) }) { Text("1. Allow usage access") }
                            TextButton({ open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) { Text("2. Allow display over other apps") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ startForegroundService(Intent(this@MainActivity, MonitorService::class.java)) }) { Text("Start") }
                                OutlinedButton({ stopService(Intent(this@MainActivity, MonitorService::class.java)) }) { Text("Stop") }
                            }
                            Stepper("First prompt", FIRST, p?.get(FIRST) ?: 5)
                            Stepper("Shortest gap", MIN, p?.get(MIN) ?: 7)
                            Stepper("Longest gap", MAX, p?.get(MAX) ?: 12)
                            Text("Diary", style = MaterialTheme.typography.titleLarge)
                        }
                        items(entries, key = { it.id }) { r ->
                            Column {
                                Text(DateFormat.getDateTimeInstance().format(Date(r.time)) +
                                    " · ${r.app}, ${r.sessionMinutes} min", style = MaterialTheme.typography.labelSmall)
                                Text(r.question, style = MaterialTheme.typography.titleSmall)
                                Text(r.answer)
                                TextButton({
                                    if (confirm == r.id) lifecycleScope.launch { dao.delete(r) } else confirm = r.id
                                }) { Text(if (confirm == r.id) "Tap again to delete" else "Delete") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Stepper(label: String, key: Preferences.Key<Int>, value: Int) {
        fun set(v: Int) { lifecycleScope.launch { prefs.edit { it[key] = v.coerceIn(1, 60) } } }
        Row {
            Text("$label: $value min", Modifier.weight(1f).padding(top = 12.dp))
            TextButton({ set(value - 1) }) { Text("−") }
            TextButton({ set(value + 1) }) { Text("+") }
        }
    }

    private fun open(action: String, own: Boolean = false) {
        startActivity(Intent(action).apply { if (own) data = Uri.parse("package:$packageName") })
    }
}
