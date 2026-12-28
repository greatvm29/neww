package app.meta

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch

class ShareActivity : ReflectActivity()

open class ReflectActivity : ComponentActivity() {
    // Free the model's memory once the prompt is gone.
    override fun onDestroy() {
        if (isFinishing) Gemma.release()
        super.onDestroy()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val shared = intent.action == Intent.ACTION_SEND
        val app = if (shared) "Shared" else intent.getStringExtra("app") ?: ""
        val minutes = intent.getIntExtra("minutes", 0)
        val dao = Db.get(this).dao()
        Gemma.init(this)
        setContent {
            MaterialTheme(darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var content by rememberSaveable {
                        mutableStateOf(intent.getStringExtra(Intent.EXTRA_TEXT)?.let { "Shared text: $it" } ?: "")
                    }
                    var question by rememberSaveable { mutableStateOf("") }
                    var answer by rememberSaveable { mutableStateOf("") }
                    var followed by rememberSaveable { mutableStateOf(false) }
                    var saving by remember { mutableStateOf(false) }
                    var note by remember { mutableStateOf("") }
                    LaunchedEffect(Unit) { if (!shared && question.isEmpty()) question = Ai.question(dao) }
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        Arrangement.spacedBy(16.dp)) {
                        Text(if (shared) "Reflect on what you shared" else "$minutes min on $app")
                        OutlinedTextField(content, { content = it }, Modifier.fillMaxWidth(), maxLines = 5,
                            label = { Text("What did you watch? (optional, your recollection)") })
                        @Suppress("DEPRECATION")
                        val image = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                        if (image != null) TextButton({
                            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                                .process(InputImage.fromFilePath(this@ReflectActivity, image))
                                .addOnSuccessListener { content = "Text read from image (may contain errors): ${it.text}" }
                                .addOnFailureListener { note = "Couldn't read the image." }
                        }) { Text("Read text in image") }
                        TextButton({
                            question = ""
                            lifecycleScope.launch { question = Ai.question(dao, content) }
                        }) { Text("Ask about this content") }
                        Text(question.ifEmpty { if (shared) "" else "Thinking…" }, style = MaterialTheme.typography.headlineSmall)
                        Text(note)
                        OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth(), minLines = 4)
                        Button(enabled = !saving && question.isNotEmpty() && answer.isNotBlank(), onClick = {
                            saving = true
                            lifecycleScope.launch {
                                dao.add(Reflection(question = question, answer = answer.trim(), app = app,
                                    sessionMinutes = minutes, content = content))
                                val next = if (followed) null else Ai.followUp(question, answer)
                                if (next == null) finish() else {
                                    question = next; answer = ""; followed = true; saving = false
                                }
                            }
                        }) { Text("Save") }
                        TextButton({
                            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            finish()
                        }) { Text("Stop scrolling") }
                        TextButton({ finish() }) { Text("Dismiss") }
                    }
                }
            }
        }
    }
}
