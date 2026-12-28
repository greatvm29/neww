package app.meta

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class ReflectActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val app = intent.getStringExtra("app") ?: ""
        val minutes = intent.getIntExtra("minutes", 0)
        val dao = Db.get(this).dao()
        lifecycleScope.launch {
            val recent = dao.recent()
            val fresh = state?.getString("q") ?: (QUESTIONS - recent.toSet()).ifEmpty { QUESTIONS }.random()
            question = fresh
            setContent {
                MaterialTheme(darkColorScheme()) {
                    Surface(Modifier.fillMaxSize()) {
                        var answer by rememberSaveable { mutableStateOf("") }
                        Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(16.dp)) {
                            Text("$minutes min on $app", style = MaterialTheme.typography.labelLarge)
                            Text(fresh, style = MaterialTheme.typography.headlineSmall)
                            OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth().weight(1f))
                            Button(enabled = answer.isNotBlank(), onClick = {
                                lifecycleScope.launch {
                                    dao.add(Reflection(question = fresh, answer = answer.trim(), app = app, sessionMinutes = minutes))
                                    finish()
                                }
                            }) { Text("Save and continue") }
                            TextButton(onClick = {
                                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                finish()
                            }) { Text("Stop scrolling") }
                            TextButton(onClick = { finish() }) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
    }

    private var question: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("q", question)
    }
}
