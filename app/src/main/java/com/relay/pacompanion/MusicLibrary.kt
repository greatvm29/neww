package com.relay.pacompanion

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.relay.pacompanion.core.FileNames
import java.io.OutputStream

/** A song saved to the phone by Relay. */
data class SavedTrack(val uri: Uri, val title: String, val artist: String, val durationSec: Int)

/**
 * Saves finished songs into the public Music folder (Music/Relay) with MediaStore, so Poweramp
 * (and every other player) sees them like any other file. No storage permission needed.
 */
object MusicLibrary {
    const val FOLDER_NAME = "Relay"
    private val RELATIVE_PATH = "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"

    private fun collection(): Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** "Artist - Title.ext" (or just "Title.ext" when the artist is unknown). */
    fun fileName(song: Song, ext: String): String =
        FileNames.fileName(song.title, song.artist).removeSuffix(".mp3") + "." + ext

    /** Creates (or overwrites) the file, lets [writer] fill it, and publishes it. */
    fun write(context: Context, song: Song, ext: String, mime: String, writer: (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val name = fileName(song, ext)
        val existing = findExisting(context, name)

        val uri: Uri = existing ?: run {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Audio.Media.TITLE, song.title)
                if (song.artistShown.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, song.artistShown)
                if (song.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, song.album)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            resolver.insert(collection(), values)
                ?: throw IllegalStateException("Could not create $name in the Music folder")
        }

        try {
            resolver.openOutputStream(uri, "wt")?.use { writer(it) }
                ?: throw IllegalStateException("Could not open $name for writing")
            if (existing == null) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            if (existing == null) runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    private fun findExisting(context: Context, displayName: String): Uri? {
        val selection =
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        context.contentResolver.query(
            collection(), arrayOf(MediaStore.Audio.Media._ID), selection,
            arrayOf(displayName, "$RELATIVE_PATH%"), null
        )?.use { c ->
            if (c.moveToFirst()) return ContentUris.withAppendedId(collection(), c.getLong(0))
        }
        return null
    }

    /** Everything saved by Relay, newest first. */
    fun list(context: Context): List<SavedTrack> {
        val out = ArrayList<SavedTrack>()
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME
        )
        context.contentResolver.query(
            collection(), proj, "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("$RELATIVE_PATH%"), "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(1)?.takeIf { it.isNotBlank() } ?: c.getString(4) ?: "Unknown"
                val artist = c.getString(2)?.takeIf { !it.equals("<unknown>", true) } ?: ""
                out.add(
                    SavedTrack(
                        ContentUris.withAppendedId(collection(), c.getLong(0)),
                        title, artist, (c.getLong(3) / 1000L).toInt()
                    )
                )
            }
        }
        return out
    }

    fun delete(context: Context, uri: Uri): Boolean =
        runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
}
