package com.relay.pacompanion

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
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
import java.io.FileNotFoundException
import kotlin.concurrent.thread

/**
 * Poweramp Track Provider. Appears in Poweramp under Settings > Library > Music Folders > +.
 *
 * One root ("Relay"); its children are the songs in your Up Next list. Nothing here is a real
 * file: metadata (accurate artist/title/album/genre) comes from the cursor, cover art from
 * openDocumentThumbnail, lyrics from the lyrics column Poweramp asks for, and the audio is
 * streamed on demand through a proxy file descriptor (see [HttpRangeCallback]).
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
        Enricher.init(c)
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
        if (documentId == DOC_ROOT) {
            val v: Map<String, Any?> = mapOf(
                Document.COLUMN_DOCUMENT_ID to DOC_ROOT,
                Document.COLUMN_MIME_TYPE to Document.MIME_TYPE_DIR,
                Document.COLUMN_DISPLAY_NAME to "Relay",
                Document.COLUMN_LAST_MODIFIED to System.currentTimeMillis(),
                Document.COLUMN_FLAGS to 0
            )
            return cols.map { v[it] }
        }
        if (!documentId.startsWith(TRACK_PREFIX)) throw FileNotFoundException(documentId)

        val id = documentId.removePrefix(TRACK_PREFIX)
        val info = Enricher.peek(id)
        // The enriched song (accurate artist, album, genre) wins over the raw YouTube guess
        val song = info?.song ?: PickStore.find(id) ?: Song(id, id, "", 0)
        val v: Map<String, Any?> = mapOf(
            Document.COLUMN_DOCUMENT_ID to documentId,
            Document.COLUMN_MIME_TYPE to "audio/mp4",
            Document.COLUMN_DISPLAY_NAME to (song.label.replace('/', '-') + ".m4a"),
            Document.COLUMN_LAST_MODIFIED to PickStore.addedAt(id),
            // Poweramp asks for the cover through openDocumentThumbnail when this flag is set
            Document.COLUMN_FLAGS to Document.FLAG_SUPPORTS_THUMBNAIL,
            // TITLE/DURATION present => Poweramp trusts this metadata and doesn't read tags from the audio
            MediaStore.MediaColumns.TITLE to song.title,
            MediaStore.MediaColumns.DURATION to song.durationSec * 1000L,
            MediaStore.Audio.AudioColumns.ARTIST to song.artistShown,
            MediaStore.Audio.AudioColumns.ALBUM to song.album,
            "album_artist" to song.artistShown,
            "genre" to song.genre
        )
        val lyrics = info?.lyrics?.text.orEmpty()
        return cols.map { name ->
            when {
                v.containsKey(name) -> v[name]
                // Poweramp adds its lyrics column (TrackProviderConsts.COLUMN_TRACK_LYRICS) to the projection
                // only when its Info/Lyrics screen is open; recognise it by name so no constant is needed.
                name.contains("lyric", ignoreCase = true) -> lyrics
                else -> null
            }
        }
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
            val song = PickStore.find(id) ?: Song(id, id, "", 0)

            // yt-dlp, metadata/cover/lyrics and the MP4 header all load in parallel (and are
            // usually already done: the app prepares a song before telling Poweramp to play it)
            val ready = Preparer.prepare(ctx, song)
            signal?.throwIfCanceled()

            val worker = HandlerThread("relay-stream-$id").also { it.start() }
            val callback = HttpRangeCallback(
                ready.resolved,
                ready.plan,
                refresh = { Preparer.prepare(ctx, song, force = true).resolved },
                thread = worker
            )
            prefetchFollowing(ctx, id)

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

    /** Poweramp plays the Up Next folder in order, so warm up the next two songs while this one plays. */
    private fun prefetchFollowing(ctx: Context, id: String) {
        val list = PickStore.items.value
        val at = list.indexOfFirst { it.id == id }
        if (at < 0) return
        Preparer.prefetch(ctx, list.drop(at + 1).take(2))
    }

    /** Cover art: the matched album cover (or YouTube's, cropped square), through a pipe (no file). */
    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        try {
            if (!documentId.startsWith(TRACK_PREFIX)) throw FileNotFoundException(documentId)
            val id = documentId.removePrefix(TRACK_PREFIX)
            val jpeg = Enricher.peek(id)?.coverJpeg
                ?: Covers.coverBytes(PickStore.find(id) ?: Song(id, id, "", 0), 500)
                ?: throw FileNotFoundException("no cover")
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
}
