package app.meta

import android.content.Context
import android.net.Uri
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object Gemma {
    private val lock = Mutex()
    private var engine: Engine? = null
    private lateinit var file: File
    private lateinit var cache: String
    var error = ""
        private set

    fun init(c: Context) {
        file = File(c.filesDir, "model.litertlm")
        cache = c.cacheDir.path
    }

    fun installed() = ::file.isInitialized && file.exists()

    private fun load(backend: Backend): Engine {
        val e = Engine(EngineConfig(modelPath = file.path, backend = backend, cacheDir = cache))
        try { e.initialize() } catch (t: Throwable) { e.close(); throw t }
        return e
    }

    suspend fun generate(prompt: String): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val e = engine ?: runCatching { load(Backend.GPU()) }.getOrElse { load(Backend.CPU()) }.also { engine = it }
                e.createConversation().use { it.sendMessage(prompt).toString().trim() }.ifBlank { null }
            }.onFailure { error = it.message ?: "unknown error" }.getOrNull()
        }
    }

    fun release() {
        if (lock.tryLock()) {
            try { engine?.close(); engine = null } finally { lock.unlock() }
        }
    }

    suspend fun import(c: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val temp = File(c.filesDir, "model.tmp")
            runCatching {
                c.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it, 1 shl 20) } }
                engine?.close(); engine = null
                check(temp.renameTo(file)) { "could not save the file" }
                "Model imported. Tap Test on-device AI."
            }.getOrElse { temp.delete(); "Import failed: ${it.message}" }
        }
    }
}
