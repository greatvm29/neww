package com.relay.pacompanion

import android.content.Context
import android.net.Uri
import java.io.File

/** The user's exported YouTube cookies.txt, kept in private storage that is never backed up. */
object CookieStore {
    fun file(context: Context) = File(context.noBackupFilesDir, "cookies.txt")

    fun has(context: Context) = file(context).isFile

    /** False if the picked file is not a Netscape-format file with YouTube cookies. */
    fun import(context: Context, uri: Uri): Boolean = runCatching {
        val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        val ok = text.lineSequence().any { it.contains("youtube.com") && it.split('\t').size >= 7 }
        if (ok) file(context).writeText(text)
        ok
    }.getOrDefault(false)

    fun clear(context: Context) {
        file(context).delete()
    }
}
