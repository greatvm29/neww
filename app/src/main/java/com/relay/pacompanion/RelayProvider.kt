package com.relay.pacompanion

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.provider.MediaStore
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.net.URL
import kotlin.concurrent.thread

/**
 * Poweramp Track Provider. Appears in Poweramp under Settings > Library > Music Folders > +.
 *
 * Layout: one root ("Relay"). Its children are the songs in your Up Next list.
 * Nothing here is a real file: metadata comes from the cursor, audio is streamed on demand
 * through a proxy file descriptor (see [HttpRangeCallback]).
 */
class RelayProvider : DocumentsProvider() {

    companion object {
        private const val TAG = "RelayProvider"
        const val ROOT_ID = "relay"
        const val DOC_ROOT = "d:root"
        private const val TRACK_PREFIX = "t:"

        private val ROOT_COLS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_MIME_TYPES
        )
        private val DOC_COLS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
            MediaStore.MediaColumns.TITLE, MediaStore.MediaColumns.DURATION,
            MediaStore.Audio.AudioColumns.ARTIST, MediaStore.Audio.AudioColumns.ALBUM
        )

        fun authority(context: Context): String = context.packageName + ".provider"
    }

    override fun onCreate(): Boolean {
        val c = context ?: return false
        PickStore.init(c)
        return true
    }

    // --- Roots --------------------------------------------------------------------------------

    override fun queryRoots(projection: Array<String>?): Cursor {
        val cols = projection ?: ROOT_COLS
        val cursor = MatrixCursor(cols)
        val v: Map<String, Any?> = mapOf(
            Root.COLUMN_ROOT_ID to ROOT_ID,
            // FLAG_SUPPORTS_IS_CHILD is required for the root to be selectable in the system picker
            Root.COLUMN_FLAGS to Root.FLAG_SUPPORTS_IS_CHILD,
            Root.COLUMN_ICON to R.mipmap.ic_launcher,
            Root.COLUMN_TITLE to "Relay",
            Root.COLUMN_SUMMARY to "Up Next (streamed, never stored)",
            Root.COLUMN_DOCUMENT_ID to DOC_ROOT,
            Root.COLUMN_MIME_TYPES to "audio/*"
        )
        cursor.addRow(cols.map { v[it] })
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String?, documentId: String?): Boolean = true

    // --- Hierarchy + metadata -------------------------------------------------------------------

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        val cols = projection ?: DOC_COLS
        val cursor = MatrixCursor(cols)
        try {
            cursor.addRow(row(documentId, cols))
        } catch (e: Throwable) {
            Log.w(TAG, "queryDocument($documentId) failed", e)
        }
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<String>?,
        sortOrder: String?
    ): Cursor {
        val cols = projection ?: DOC_COLS
        val cursor = MatrixCursor(cols)
        try {
            if (parentDocumentId == DOC_ROOT) {
                PickStore.items.value.forEach { cursor.addRow(row(TRACK_PREFIX + it.id, cols)) }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "queryChildDocuments($parentDocumentId) failed", e)
        }
        return cursor
    }

    private fun row(documentId: String, cols: Array<String>): List<Any?> {
        val v: Map<String, Any?> = if (documentId == DOC_ROOT) {
            mapOf(
                Document.COLUMN_DOCUMENT_ID to DOC_ROOT,
                Document.COLUMN_MIME_TYPE to Document.MIME_TYPE_DIR,
                Document.COLUMN_DISPLAY_NAME to "Relay",
                Document.COLUMN_LAST_MODIFIED to System.currentTimeMillis(),
                Document.COLUMN_FLAGS to 0
            )
        } else if (documentId.startsWith(TRACK_PREFIX)) {
            val id = documentId.removePrefix(TRACK_PREFIX)
            val song = PickStore.find(id) ?: Song(id, id, "", 0)
            mapOf(
                Document.COLUMN_DOCUMENT_ID to documentId,
                Document.COLUMN_MIME_TYPE to "audio/mp4",
                Document.COLUMN_DISPLAY_NAME to (song.label.replace('/', '-') + ".m4a"),
                Document.COLUMN_LAST_MODIFIED to PickStore.addedAt(id),
                // Poweramp asks for the cover through openDocumentThumbnail when this flag is set
                Document.COLUMN_FLAGS to Document.FLAG_SUPPORTS_THUMBNAIL,
                // TITLE/DURATION present => Poweramp trusts this metadata and doesn't open the audio
                MediaStore.MediaColumns.TITLE to song.title,
                MediaStore.MediaColumns.DURATION to song.durationSec * 1000L,
                MediaStore.Audio.AudioColumns.ARTIST to song.artist,
                MediaStore.Audio.AudioColumns.ALBUM to "YouTube"
            )
        } else {
            throw FileNotFoundException(documentId)
        }
        return cols.map { v[it] }
    }

    // --- Audio: streamed, never stored ----------------------------------------------------------

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        try {
            if (!documentId.startsWith(TRACK_PREFIX)) throw FileNotFoundException(documentId)
            val id = documentId.removePrefix(TRACK_PREFIX)
            val ctx = context ?: throw FileNotFoundException("no context")

            val resolved = YtEngine.resolve(ctx, id)
            signal?.throwIfCanceled()

            val worker = HandlerThread("relay-stream-$id").also { it.start() }
            val callback = HttpRangeCallback(
                resolved,
                refresh = { YtEngine.resolve(ctx, id, force = true) },
                thread = worker
            )
            val storage = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            return storage.openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(worker.looper)
            )
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "openDocument($documentId) failed", e)
            throw FileNotFoundException(e.message ?: "Could not open stream")
        }
    }

    /** Square cover art cut from the YouTube thumbnail, sent through a pipe (no file). */
    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        try {
            if (!documentId.startsWith(TRACK_PREFIX)) throw FileNotFoundException(documentId)
            val id = documentId.removePrefix(TRACK_PREFIX)
            val jpeg = squareCover(id) ?: throw FileNotFoundException("no cover")
            val pipe = ParcelFileDescriptor.createPipe()
            thread(name = "relay-cover-$id") {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write(jpeg) }
                }
            }
            return AssetFileDescriptor(pipe[0], 0, jpeg.size.toLong())
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "openDocumentThumbnail($documentId) failed", e)
            throw FileNotFoundException(e.message ?: "cover failed")
        }
    }

    private fun squareCover(videoId: String): ByteArray? {
        val raw = URL("https://i.ytimg.com/vi/$videoId/hqdefault.jpg").openStream().use { it.readBytes() }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        // hqdefault is 4:3 with black bars; the real picture is the middle 16:9 band.
        val side = minOf(bmp.width, bmp.height * 3 / 4)
        val x = (bmp.width - side) / 2
        val y = (bmp.height - side) / 2
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(bmp, x, y, side, side).compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }
}
