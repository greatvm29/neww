package com.lyricflow

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import kotlin.concurrent.thread

data class Line(val time: Long, val text: String)

fun parseLrc(src: String): List<Line> {
    val stamp = Regex("""\[(\d+):(\d{1,2}(?:[.:]\d{1,3})?)\]""")
    val offset = Regex("""\[offset:\s*([+-]?\d+)""").find(src)?.groupValues?.get(1)?.toLongOrNull() ?: 0
    return src.lineSequence().flatMap { raw ->
        val tags = stamp.findAll(raw).toList()
        val text = raw.replace(stamp, "").replace(Regex("<[^>]*>"), "").trim()
        tags.map {
            val ms = it.groupValues[1].toLong() * 60000 + (it.groupValues[2].replace(':', '.').toDouble() * 1000).toLong()
            Line(ms - offset, text)
        }
    }.sortedBy { it.time }.toList()
}

fun List<Line>.activeAt(ms: Long) = indexOfLast { it.time <= ms }

object Lyrics {
    @Volatile var lines = emptyList<Line>()
    private lateinit var app: Context
    private var files = mapOf<String, Uri>()
    private var song = "" to ""

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        app.getSharedPreferences("p", 0).getString("dir", null)?.let { scan(Uri.parse(it)) }
    }

    fun setFolder(tree: Uri) {
        app.getSharedPreferences("p", 0).edit().putString("dir", tree.toString()).apply()
        scan(tree)
    }

    private fun scan(tree: Uri) = thread {
        val found = mutableMapOf<String, Uri>()
        fun walk(id: String) {
            val children = Docs.buildChildDocumentsUriUsingTree(tree, id)
            val cols = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME, Docs.Document.COLUMN_MIME_TYPE)
            app.contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val child = c.getString(0)
                    val name = c.getString(1)
                    if (c.getString(2) == Docs.Document.MIME_TYPE_DIR) walk(child)
                    else if (name.endsWith(".lrc", true))
                        found[key(name.dropLast(4))] = Docs.buildDocumentUriUsingTree(tree, child)
                }
            }
        }
        runCatching { walk(Docs.getTreeDocumentId(tree)) }
        files = found
        load(song.first, song.second)
    }

    @Synchronized
    fun load(title: String, artist: String) {
        song = title to artist
        lines = emptyList()
        val uri = files[key(artist + title)] ?: files[key(title + artist)] ?: files[key(title)] ?: return
        lines = runCatching {
            parseLrc(app.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
        }.getOrDefault(emptyList())
    }
}
