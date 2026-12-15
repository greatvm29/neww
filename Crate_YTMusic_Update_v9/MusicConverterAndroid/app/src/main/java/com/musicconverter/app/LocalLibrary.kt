package com.musicconverter.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * The player's view of the device's music: tracks (from MediaStore) and playlists.
 *
 * - Scanning runs on a background dispatcher, never on the main thread.
 * - A ContentObserver keeps the list current when files are added or removed, and the
 *   converter also calls [refresh] after every pressed song, so new MP3s show up at once.
 * - Without the audio permission Android still lets the app see files it created itself
 *   (the converter's output), so the library degrades to "Crate songs only".
 */
object LocalLibrary {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var refreshJob: Job? = null

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _playCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val playCounts: StateFlow<Map<Long, Int>> = _playCounts.asStateFlow()
    private val _lastPlayed = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val lastPlayed: StateFlow<Map<Long, Long>> = _lastPlayed.asStateFlow()
    private val _ratings = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val ratings: StateFlow<Map<Long, Int>> = _ratings.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        scope.launch {
            _playlists.value = loadPlaylists(app)
            loadHistory(app)
        }
        app.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    refresh(app)
                }
            }
        )
        refresh(app)
    }

    /** Permission that lets the app read every audio file (not only its own). */
    fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED

    /** Re-read MediaStore. Calls made in quick succession are merged into one scan. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        if (appContext == null) appContext = app
        refreshJob?.cancel()
        LyricsReader.invalidate() // the converter may have just rewritten tags
        refreshJob = scope.launch {
            kotlinx.coroutines.delay(300)
            _scanning.value = true
            try {
                _tracks.value = queryTracks(app)
                _error.value = null
            } catch (e: SecurityException) {
                _error.value = "No permission to read the music library."
            } catch (e: Exception) {
                _error.value = "Could not read the music library: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _scanning.value = false
            }
        }
    }

    private fun queryTracks(context: Context): List<Track> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            "album_artist",
            "composer",
            "year"
        )
        val selection =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 0 AND " +
                "${MediaStore.Audio.Media.IS_PENDING} = 0"
        val out = ArrayList<Track>()
        context.contentResolver.query(
            collection, projection, selection, null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iPath = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iAlbumArtist = c.getColumnIndex("album_artist")
            val iGenre = c.getColumnIndex("genre")
            val iComposer = c.getColumnIndex("composer")
            val iYear = c.getColumnIndex("year")
            val genreByTrack = queryGenreMap(context)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val artist = c.getString(iArtist)?.takeUnless { it == MediaStore.UNKNOWN_STRING } ?: ""
                val album = c.getString(iAlbum)?.takeUnless { it == MediaStore.UNKNOWN_STRING } ?: ""
                val title = c.getString(iTitle)?.takeIf { it.isNotBlank() }
                    ?: c.getString(iName)?.substringBeforeLast('.')
                    ?: "Unknown"
                out.add(
                    Track(
                        id = id,
                        uri = Uri.withAppendedPath(collection, id.toString()),
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = c.getLong(iDur),
                        relativePath = c.getString(iPath) ?: "",
                        dateAdded = c.getLong(iAdded),
                        albumArtist = if (iAlbumArtist >= 0) c.getString(iAlbumArtist).orEmpty() else "",
                        genre = (if (iGenre >= 0) c.getString(iGenre).orEmpty() else "").ifBlank { genreByTrack[id].orEmpty() },
                        composer = if (iComposer >= 0) c.getString(iComposer).orEmpty() else "",
                        year = if (iYear >= 0) c.getInt(iYear) else 0,
                        displayName = c.getString(iName).orEmpty()
                    )
                )
            }
        }
        return out
    }

    private fun queryGenreMap(context: Context): Map<Long, String> {
        val result = HashMap<Long, String>()
        try {
            val genresUri = MediaStore.Audio.Genres.getContentUri("external")
            context.contentResolver.query(
                genresUri,
                arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME),
                null, null, null
            )?.use { genres ->
                val idColumn = genres.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
                val nameColumn = genres.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
                while (genres.moveToNext()) {
                    val genreId = genres.getLong(idColumn)
                    val name = genres.getString(nameColumn).orEmpty()
                    val members = MediaStore.Audio.Genres.Members.getContentUri("external", genreId)
                    context.contentResolver.query(members, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { songs ->
                        val songIdColumn = songs.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        while (songs.moveToNext()) result.putIfAbsent(songs.getLong(songIdColumn), name)
                    }
                }
            }
        } catch (ignored: Exception) {
            // Some providers do not expose the optional genre-members table.
        }
        return result
    }

    private fun historyPrefs(context: Context) = context.getSharedPreferences("crate_play_history", Context.MODE_PRIVATE)

    private fun loadHistory(context: Context) {
        val prefs = historyPrefs(context)
        val counts = runCatching { JSONObject(prefs.getString("counts", "{}") ?: "{}") }.getOrNull()
        val times = runCatching { JSONObject(prefs.getString("times", "{}") ?: "{}") }.getOrNull()
        val ratings = runCatching { JSONObject(prefs.getString("ratings", "{}") ?: "{}") }.getOrNull()
        _playCounts.value = counts?.let { obj ->
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull()
                    if (id != null) put(id, obj.optInt(key))
                }
            }
        } ?: emptyMap()
        _lastPlayed.value = times?.let { obj ->
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull()
                    if (id != null) put(id, obj.optLong(key))
                }
            }
        } ?: emptyMap()
        _ratings.value = ratings?.let { obj ->
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull()
                    if (id != null) put(id, obj.optInt(key))
                }
            }
        } ?: emptyMap()
    }

    fun setRating(trackId: Long, rating: Int) {
        val updated = _ratings.value.toMutableMap()
        if (rating == 0) updated.remove(trackId) else updated[trackId] = rating.coerceIn(-1, 1)
        _ratings.value = updated
        val app = appContext ?: return
        val json = JSONObject().apply { updated.forEach { (id, value) -> put(id.toString(), value) } }
        historyPrefs(app).edit().putString("ratings", json.toString()).apply()
    }

    fun recordPlayed(trackId: Long) {
        val now = System.currentTimeMillis()
        val counts = _playCounts.value.toMutableMap().apply { this[trackId] = (this[trackId] ?: 0) + 1 }
        val times = _lastPlayed.value.toMutableMap().apply { this[trackId] = now }
        _playCounts.value = counts
        _lastPlayed.value = times
        val app = appContext ?: return
        val countJson = JSONObject().apply { counts.forEach { (id, count) -> put(id.toString(), count) } }
        val timeJson = JSONObject().apply { times.forEach { (id, time) -> put(id.toString(), time) } }
        historyPrefs(app).edit().putString("counts", countJson.toString()).putString("times", timeJson.toString()).apply()
    }

    fun trackById(id: Long): Track? = _tracks.value.firstOrNull { it.id == id }

    // ---- playlists ---------------------------------------------------------

    private fun playlistFile(context: Context) = File(context.filesDir, "playlists.json")

    private fun loadPlaylists(context: Context): List<Playlist> {
        val f = playlistFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ids = o.optJSONArray("tracks") ?: JSONArray()
                Playlist(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name", "Playlist"),
                    trackIds = (0 until ids.length()).map { ids.getLong(it) }
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persistPlaylists(list: List<Playlist>) {
        val app = appContext ?: return
        scope.launch {
            val arr = JSONArray()
            list.forEach { p ->
                arr.put(
                    JSONObject().put("id", p.id).put("name", p.name)
                        .put("tracks", JSONArray(p.trackIds))
                )
            }
            try {
                val target = playlistFile(app)
                val tmp = File(app.filesDir, "playlists.json.tmp")
                tmp.writeText(arr.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(arr.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
            } catch (e: Exception) {
                _error.value = "Could not save playlists."
            }
        }
    }

    private fun changePlaylists(block: (List<Playlist>) -> List<Playlist>) {
        _playlists.update { block(it) }
        persistPlaylists(_playlists.value)
    }

    fun createPlaylist(name: String, initial: List<Long> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        val clean = name.trim().ifEmpty { "New playlist" }
        changePlaylists { it + Playlist(id, clean, initial.distinct()) }
        return id
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        changePlaylists { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
    }

    fun deletePlaylist(id: String) {
        changePlaylists { list -> list.filterNot { it.id == id } }
    }

    fun addToPlaylist(id: String, trackId: Long) {
        changePlaylists { list ->
            list.map { if (it.id == id && trackId !in it.trackIds) it.copy(trackIds = it.trackIds + trackId) else it }
        }
    }

    fun removeFromPlaylist(id: String, trackId: Long) {
        changePlaylists { list ->
            list.map { if (it.id == id) it.copy(trackIds = it.trackIds.filterNot { t -> t == trackId }) else it }
        }
    }

    fun movePlaylistTrack(id: String, from: Int, to: Int) {
        changePlaylists { list ->
            list.map { playlist ->
                if (playlist.id != id || from !in playlist.trackIds.indices || to !in playlist.trackIds.indices) playlist
                else {
                    val ids = playlist.trackIds.toMutableList()
                    val moved = ids.removeAt(from)
                    ids.add(to, moved)
                    playlist.copy(trackIds = ids)
                }
            }
        }
    }

    /**
     * Matches M3U entries to library tracks: by file name first (the usual case when a playlist
     * was exported from another player), then by "artist - title" / title. Returns the matched
     * tracks in playlist order and how many entries had no match.
     */
    fun matchM3u(entries: List<com.musicconverter.app.core.M3u.Entry>): Pair<List<Track>, Int> {
        val all = _tracks.value
        val byFile = HashMap<String, Track>()
        val byTitle = HashMap<String, Track>()
        for (t in all) {
            val file = t.displayName.substringBeforeLast('.').lowercase()
            if (file.isNotEmpty()) byFile.putIfAbsent(file, t)
            byTitle.putIfAbsent((t.artist + " - " + t.title).lowercase(), t)
            byTitle.putIfAbsent(t.title.lowercase(), t)
        }
        val found = ArrayList<Track>()
        var missed = 0
        for (e in entries) {
            val hit = byFile[e.baseName().lowercase()]
                ?: (if (e.title.isNotBlank()) byTitle[(e.artist + " - " + e.title).lowercase()] ?: byTitle[e.title.lowercase()] else null)
            if (hit != null) found.add(hit) else missed++
        }
        return Pair(found, missed)
    }

    /** Playlist tracks that still exist in the library, in playlist order. */
    fun resolve(playlist: Playlist): List<Track> {
        val byId = _tracks.value.associateBy { it.id }
        return playlist.trackIds.mapNotNull { byId[it] }
    }

    // ---- artwork -----------------------------------------------------------

    private val artCache = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
    }

    /** Embedded cover art of a track (scaled to about [px]), or null when it has none. */
    suspend fun artwork(context: Context, track: Track, px: Int = 512): Bitmap? {
        artCache.get(track.id)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.loadThumbnail(track.uri, Size(px, px), null)
            } catch (e: Exception) {
                null
            }
        }
        if (bmp != null) artCache.put(track.id, bmp)
        return bmp
    }
}
