package com.relay.pacompanion

import android.content.Context
import com.relay.pacompanion.core.Recommender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds songs you are likely to like, entirely on this phone.
 *
 * Where candidates come from:
 *   1. YouTube's own "mix" for each of your few seed songs (what you saved / played / queued lately)
 *   2. top tracks of artists Deezer lists as related to your favourite artists (found on YouTube)
 * Each candidate is identified (artist/genre via Deezer / iTunes), then scored and varied by
 * core/Recommender.java against your taste profile (see [TasteStore]).
 * Results are cached, so the For you list appears instantly and refreshes quietly in the background.
 */
object Recommendations {
    data class Rec(val song: Song, val reason: String)

    private const val STALE_MS = 6L * 3600_000
    private const val MIX_TTL_MS = 12L * 3600_000
    private const val MIX_SIZE = 15
    private const val ENRICH_CAP = 40

    private val _recs = MutableStateFlow<List<Rec>>(emptyList())
    val recs: StateFlow<List<Rec>> = _recs.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val mutex = Mutex()
    private var file: File? = null
    @Volatile private var lastRefresh = 0L
    private val mixCache = ConcurrentHashMap<String, Pair<Long, List<Song>>>()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File((context.applicationContext ?: context).filesDir, "recs.json")
        file = f
        if (!f.isFile) return
        lastRefresh = f.lastModified()
        runCatching {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val list = ArrayList<Rec>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Rec(songFromJson(o.getJSONObject("song")), o.optString("reason")))
            }
            _recs.value = list
        }
    }

    fun isStale(): Boolean = System.currentTimeMillis() - lastRefresh > STALE_MS

    // ---- For you ------------------------------------------------------------------------------

    suspend fun refresh(app: Context, force: Boolean = false) {
        if (!TasteStore.enabled.value) return
        if (!force && !isStale() && _recs.value.isNotEmpty()) return
        if (!mutex.tryLock()) return // one refresh at a time
        try {
            _refreshing.value = true
            val now = System.currentTimeMillis()
            val events = TasteStore.snapshot()
            val profile = Recommender.profile(events, now, Recommender.HALF_LIFE_DAYS)
            val seeds = Recommender.pickSeeds(events, now, 3)
            val topArtists = profile.topArtists(3)
            if (seeds.isEmpty() && topArtists.isEmpty()) {
                _recs.value = emptyList()
                return
            }

            val related = withContext(Dispatchers.IO) { relatedPicks(topArtists) }
            val gathered = gather(app, seeds, related)
            val ranked = Recommender.rank(profile, gathered.candidates, excludedIds(), 20, 2, now / 3_600_000L)

            val recs = ranked.mapNotNull { s -> gathered.songs[s.candidate.id]?.let { Rec(it, s.reason) } }
            _recs.value = recs
            lastRefresh = System.currentTimeMillis()
            persist(recs)
        } catch (e: Exception) {
            android.util.Log.w("Recommendations", "refresh failed", e)
        } finally {
            _refreshing.value = false
            mutex.unlock()
        }
    }

    fun dismiss(song: Song) {
        TasteStore.record(TasteStore.Type.DISLIKE, song)
        val left = _recs.value.filterNot { it.song.id == song.id }
        _recs.value = left
        persist(left)
    }

    // ---- Radio: songs like one song --------------------------------------------------------------

    suspend fun radio(app: Context, seed: Song, count: Int = 10): List<Song> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val events = ArrayList<Recommender.Event>().apply { if (TasteStore.enabled.value) addAll(TasteStore.snapshot()) }
        // the seed counts as a strong "I like this" for the purpose of this radio only
        events.add(Recommender.Event(seed.id, seed.title, seed.artistShown, seed.genre, "played", 3.0, now))
        val profile = Recommender.profile(events, now, Recommender.HALF_LIFE_DAYS)
        val seedEvent = Recommender.Event(seed.id, seed.title, seed.artistShown, seed.genre, "played", 3.0, now)

        val gathered = gather(app, listOf(seedEvent), emptyList())
        val ranked = Recommender.rank(profile, gathered.candidates, excludedIds(), count, 2, now / 60_000L)
        ranked.mapNotNull { gathered.songs[it.candidate.id] }
    }

    // ---- gathering candidates ---------------------------------------------------------------------

    private class Related(val artist: DeezerApi.Artist, val relatedTo: String, val rank: Int) {
        val query: String get() = artist.name
        var title: String = ""
    }

    private class Gathered(val candidates: List<Recommender.Candidate>, val songs: Map<String, Song>)

    /** Artists related to your favourites, interleaved so each favourite contributes, minus ones you already love. */
    private fun relatedPicks(topArtists: List<String>): List<Related> {
        val mine = topArtists.map { Recommender.norm(it) }.toHashSet()
        val perArtist = topArtists.map { name ->
            val id = DeezerApi.artistId(name) ?: return@map emptyList<Related>()
            DeezerApi.related(id, 6).mapIndexed { i, a -> Related(a, name, i) }
        }
        val picks = ArrayList<Related>()
        val seen = HashSet<String>()
        var depth = 0
        while (picks.size < 8 && depth < 6) {
            for (list in perArtist) {
                val r = list.getOrNull(depth) ?: continue
                val key = Recommender.norm(r.artist.name)
                if (key in mine || !seen.add(key)) continue
                r.title = DeezerApi.topTitles(r.artist.id, 1).firstOrNull() ?: continue
                picks.add(r)
                if (picks.size >= 8) break
            }
            depth++
        }
        return picks
    }

    private suspend fun gather(app: Context, seeds: List<Recommender.Event>, related: List<Related>): Gathered =
        withContext(Dispatchers.IO) {
            val songs = LinkedHashMap<String, Song>()
            val cands = LinkedHashMap<String, Recommender.Candidate>()

            // 1. YouTube mixes of the seed songs
            val mixes = mixesFor(app, seeds.map { it.songId })
            for (seed in seeds) {
                val list = mixes[seed.songId].orEmpty().filter { it.id != seed.songId }
                list.forEachIndexed { i, s ->
                    val c = cands.getOrPut(s.id) { candidateOf(s) }
                    c.mixSeeds++
                    c.mixPosition = minOf(c.mixPosition, i.toDouble() / maxOf(1, list.size))
                    if (c.seedTitle.isEmpty()) { c.seedTitle = seed.title; c.seedVerb = seed.verb }
                    songs[s.id] = s
                }
            }

            // 2. top tracks of related artists, found on YouTube in one go
            if (related.isNotEmpty()) {
                val queries = related.map { "${it.artist.name} ${it.title}" }
                val entries = YtEngine.listBatch(app, queries.map { "ytsearch1:$it" }, 1)
                val byQuery = entries.groupBy { it.first }
                related.forEachIndexed { i, r ->
                    val song = byQuery[queries[i]]?.firstOrNull()?.second
                        ?: if (entries.size == related.size) entries[i].second else null
                    if (song != null) {
                        val c = cands.getOrPut(song.id) { candidateOf(song) }
                        if (c.relatedRank < 0 || r.rank < c.relatedRank) { c.relatedRank = r.rank; c.relatedTo = r.relatedTo }
                        songs[song.id] = song
                    }
                }
            }

            // 3. identify them (real artist / genre), three at a time
            val toEnrich = cands.keys.take(ENRICH_CAP)
            for (batch in toEnrich.chunked(3)) {
                coroutineScope {
                    batch.map { id -> async { songs[id]?.let { Enricher.quick(it) } } }.awaitAll()
                }.forEachIndexed { i, enriched ->
                    if (enriched != null) {
                        val id = batch[i]
                        songs[id] = enriched
                        cands[id]?.let { c -> c.title = enriched.title; c.artist = enriched.artistShown; c.genre = enriched.genre }
                    }
                }
            }
            Gathered(cands.values.toList(), songs)
        }

    private fun candidateOf(s: Song): Recommender.Candidate {
        val c = Recommender.Candidate()
        c.id = s.id; c.title = s.title; c.artist = s.artistShown; c.genre = s.genre
        return c
    }

    private fun mixUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId&list=RD$videoId"

    /** YouTube's mix for each seed (cached 12 h), fetched with one yt-dlp start for all that are missing. */
    private suspend fun mixesFor(app: Context, seedIds: List<String>): Map<String, List<Song>> {
        val now = System.currentTimeMillis()
        val result = HashMap<String, List<Song>>()
        val missing = ArrayList<String>()
        for (id in seedIds) {
            val hit = mixCache[id]
            if (hit != null && now - hit.first < MIX_TTL_MS) result[id] = hit.second else missing.add(id)
        }
        if (missing.isNotEmpty()) {
            val entries = YtEngine.listBatch(app, missing.map { mixUrl(it) }, MIX_SIZE)
            val grouped = entries.groupBy { it.first.removePrefix("RD") }
            for (id in missing) {
                val list = (grouped[id] ?: if (missing.size == 1 && grouped.size == 1) grouped.values.first() else null)
                    ?.map { it.second }.orEmpty()
                if (list.isNotEmpty()) {
                    mixCache[id] = now to list
                    result[id] = list
                }
            }
        }
        return result
    }

    private fun excludedIds(): Set<String> {
        val out = HashSet<String>()
        PickStore.items.value.forEach { out.add(it.id) }
        out.addAll(SavedStore.ids.value)
        return out
    }

    private fun persist(recs: List<Rec>) {
        val f = file ?: return
        runCatching {
            val arr = JSONArray()
            recs.forEach { arr.put(JSONObject().put("song", it.song.toJson()).put("reason", it.reason)) }
            f.writeText(arr.toString(), Charsets.UTF_8)
        }
    }
}
