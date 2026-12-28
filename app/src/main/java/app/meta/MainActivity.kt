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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.datastore.preferences.core.booleanPreferencesKey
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
        Gemma.init(this)
        lifecycleScope.launch { sync(dao) }
        scheduleSync(this)
        setContent {
            MaterialTheme(darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val entries by dao.all().collectAsState(emptyList())
                    val insights by dao.insights().collectAsState(emptyList())
                    val p by prefs.data.collectAsState(null)
                    var tab by rememberSaveable { mutableIntStateOf(0) }
                    var status by remember { mutableStateOf("") }
                    var busy by remember { mutableStateOf(false) }
                    var input by rememberSaveable { mutableStateOf("") }
                    val chat = p?.get(CHAT) ?: ""
                    var editing by remember { mutableStateOf<Insight?>(null) }
                    var wipe by remember { mutableStateOf(false) }
                    fun run(block: suspend () -> Unit) {
                        busy = true
                        lifecycleScope.launch { block(); busy = false }
                    }
                    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                        if (uri != null) contentResolver.openOutputStream(uri)?.use { it.write(toJson(entries, insights).toByteArray()) }
                    }
                    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                        if (uri != null) run {
                            status = "Copying model, keep META open…"
                            status = Gemma.import(this@MainActivity, uri)
                        }
                    }
                    Column(Modifier.safeDrawingPadding()) {
                        ScrollableTabRow(tab) {
                            listOf("Diary", "Patterns", "Companion", "Reviews", "Settings").forEachIndexed { i, t ->
                                Tab(tab == i, { tab = i }, text = { Text(t) })
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        LazyColumn(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (tab) {
                                0 -> items(entries, key = { it.id }) { r ->
                                    Column {
                                        Text(date(r.time) + " · ${r.app}", style = MaterialTheme.typography.labelSmall)
                                        Text(r.question, style = MaterialTheme.typography.titleSmall)
                                        Text(r.answer)
                                        if (r.content.isNotBlank()) Text(r.content.take(200), style = MaterialTheme.typography.bodySmall)
                                        TextButton({ run { dao.delete(r) } }) { Text("Delete") }
                                    }
                                }
                                1, 3 -> {
                                    item {
                                        if (tab == 1) Button({ run { status = summarise(dao, "Pattern", 30) } }, enabled = !busy) { Text("Find patterns") }
                                        else Row {
                                            Button({ run { status = summarise(dao, "Weekly review", 7) } }, enabled = !busy) { Text("Week") }
                                            Spacer(Modifier.width(8.dp))
                                            Button({ run { status = summarise(dao, "Monthly review", 30) } }, enabled = !busy) { Text("Month") }
                                        }
                                        Text(status)
                                        Text("AI interpretations, not facts. Edit or delete any that are wrong.", style = MaterialTheme.typography.labelSmall)
                                    }
                                    items(insights.filter { (it.kind == "Pattern" || it.kind == "Profile") == (tab == 1) }, key = { it.id }) { i ->
                                        Column {
                                            Text("${i.kind} · ${date(i.time)}", style = MaterialTheme.typography.labelSmall)
                                            val e = editing
                                            if (e?.id == i.id) OutlinedTextField(e.text, { editing = e.copy(text = it) }, Modifier.fillMaxWidth())
                                            else Text(i.text)
                                            Row {
                                                TextButton({
                                                    if (e?.id == i.id) run { dao.put(e); editing = null } else editing = i
                                                }) { Text(if (e?.id == i.id) "Save" else "Edit") }
                                                TextButton({ run { dao.delete(i) } }) { Text("Reject") }
                                            }
                                        }
                                    }
                                }
                                2 -> item {
                                    OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("Think out loud") })
                                    Button({
                                        val said = input
                                        input = ""
                                        run {
                                            val reply = Ai.companion(dao, chat.takeLast(1500), said)
                                            prefs.edit { it[CHAT] = ((it[CHAT] ?: "") + "\nYou: $said\nMETA: $reply\n").takeLast(8000) }
                                        }
                                    }, enabled = !busy && input.isNotBlank()) { Text("Send") }
                                    Text(chat)
                                }
                                else -> item {
                                    TextButton({ open(Settings.ACTION_USAGE_ACCESS_SETTINGS) }) { Text("1. Allow usage access") }
                                    TextButton({ open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) { Text("2. Allow display over other apps") }
                                    TextButton({ run { status = Ai.setup() } }) { Text("3. Test on-device AI") }
                                    TextButton({ pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import Gemma model (.litertlm)") }
                                    Text(status)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button({ run { prefs.edit { it[ON] = true } }; startForegroundService(Intent(this@MainActivity, MonitorService::class.java)) }) { Text("Start") }
                                        OutlinedButton({ run { prefs.edit { it[ON] = false } }; stopService(Intent(this@MainActivity, MonitorService::class.java)) }) { Text("Stop") }
                                    }
                                    Stepper("First prompt (min)", FIRST, p?.get(FIRST) ?: 5)
                                    Stepper("Shortest gap (min)", MIN, p?.get(MIN) ?: 7)
                                    Stepper("Longest gap (min)", MAX, p?.get(MAX) ?: 12)
                                    Stepper("Monitor from (hour)", FROM, p?.get(FROM) ?: 0, 0..23)
                                    Stepper("Monitor until (hour)", TO, p?.get(TO) ?: 24, 1..24)
                                    listOf("Instagram", "YouTube").forEach { app ->
                                        val key = booleanPreferencesKey("skip$app")
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Monitor $app", Modifier.weight(1f))
                                            Switch(p?.get(key) != true, { on -> run { prefs.edit { it[key] = !on } } })
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Only Shorts and Reels", Modifier.weight(1f))
                                        Switch(p?.get(SHORTS) == true, { on -> run { prefs.edit { it[SHORTS] = on } } })
                                    }
                                    TextButton({ open(Settings.ACTION_ACCESSIBILITY_SETTINGS) }) { Text("Allow Shorts and Reels detection") }
                                    TextButton({ run { prefs.edit { it[SNOOZE] = System.currentTimeMillis() + 3600000 }; status = "Paused for 1 hour" } }) { Text("Pause for 1 hour") }
                                    TextButton({ export.launch("meta-diary.json") }) { Text("Export diary") }
                                    TextButton({
                                        if (wipe) run { dao.clearReflections(); dao.clearInsights(); prefs.edit { it.remove(CHAT) }; wipe = false } else wipe = true
                                    }) { Text(if (wipe) "Tap again to erase everything" else "Delete all data") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun date(t: Long) = DateFormat.getDateTimeInstance().format(Date(t))

    @Composable
    private fun Stepper(label: String, key: Preferences.Key<Int>, value: Int, range: IntRange = 1..60) {
        fun set(v: Int) { lifecycleScope.launch { prefs.edit { it[key] = v.coerceIn(range) } } }
        Row {
            Text("$label: $value", Modifier.weight(1f).padding(top = 12.dp))
            TextButton({ set(value - 1) }) { Text("−") }
            TextButton({ set(value + 1) }) { Text("+") }
        }
    }

    private fun open(action: String, own: Boolean = false) {
        startActivity(Intent(action).apply { if (own) data = Uri.parse("package:$packageName") })
    }
}
