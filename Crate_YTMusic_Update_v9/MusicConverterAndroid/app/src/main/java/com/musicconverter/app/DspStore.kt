package com.musicconverter.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.musicconverter.app.core.DspChain
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln

/**
 * Shared, persisted DSP settings. The UI writes them; [DspProcessor] (inside the playback
 * service) applies EQ / preamp / tone / balance / limiter to the PCM, and [DspEngine] drives the
 * optional Android device effects.
 *
 * Output profiles: when enabled, each kind of output (speaker, wired headset, Bluetooth, USB)
 * keeps its own settings, and the right set is loaded when the output changes.
 */
object DspStore {

    private const val PREFS = "crate_dsp"
    private const val KEY = "settings"
    private const val KEY_PROFILES = "profiles"
    private const val KEY_PER_OUTPUT = "per_output"
    private const val MAX_PARAMETRIC = DspChain.MAX_PARAMETRIC

    private var prefs: android.content.SharedPreferences? = null

    private val _settings = MutableStateFlow(DspSettings())
    val settings: StateFlow<DspSettings> = _settings.asStateFlow()

    private val _caps = MutableStateFlow(DspCaps())
    val caps: StateFlow<DspCaps> = _caps.asStateFlow()

    private val _output = MutableStateFlow(OutputKind.SPEAKER)
    val output: StateFlow<OutputKind> = _output.asStateFlow()

    private val _perOutput = MutableStateFlow(false)
    val perOutput: StateFlow<Boolean> = _perOutput.asStateFlow()

    private val profiles = HashMap<String, String>() // OutputKind.name -> settings JSON

    enum class OutputKind(val label: String) {
        SPEAKER("Phone speaker"), WIRED("Wired headset"), BLUETOOTH("Bluetooth"), USB("USB audio")
    }

    /** (frequency Hz, gain dB) control points; band gains are interpolated on a log-frequency axis. */
    private val PRESETS: Map<String, List<Pair<Int, Float>>> = linkedMapOf(
        "Flat" to listOf(20 to 0f, 20000 to 0f),
        "Bass boost" to listOf(20 to 7f, 60 to 6f, 250 to 3f, 1000 to 0f, 20000 to 0f),
        "Bass reducer" to listOf(20 to -7f, 60 to -6f, 250 to -2f, 1000 to 0f, 20000 to 0f),
        "Treble boost" to listOf(20 to 0f, 2000 to 0f, 8000 to 4f, 20000 to 6f),
        "Vocal" to listOf(20 to -3f, 250 to -1f, 1000 to 3f, 4000 to 4f, 20000 to -1f),
        "Rock" to listOf(20 to 5f, 250 to 2f, 1000 to -2f, 4000 to 3f, 20000 to 5f),
        "Pop" to listOf(20 to -1f, 125 to 3f, 500 to 2f, 2000 to -1f, 4000 to -2f, 20000 to -1f),
        "Jazz" to listOf(20 to 3f, 250 to 1f, 1000 to -2f, 4000 to 2f, 20000 to 4f),
        "Classical" to listOf(20 to 4f, 250 to 0f, 2000 to 0f, 8000 to 3f, 20000 to 4f),
        "Electronic" to listOf(20 to 5f, 125 to 3f, 1000 to -2f, 4000 to 2f, 20000 to 5f),
        "Loudness" to listOf(20 to 6f, 250 to 1f, 1000 to -1f, 4000 to 2f, 20000 to 5f)
    )

    val presetNames: List<String> get() = PRESETS.keys.toList()

    fun graphicFrequencies(bands: Int): FloatArray = when (bands) {
        5 -> DspChain.GRAPHIC_5
        15 -> DspChain.GRAPHIC_15
        else -> DspChain.GRAPHIC_10
    }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _perOutput.value = p.getBoolean(KEY_PER_OUTPUT, false)
        p.getString(KEY_PROFILES, null)?.let { json ->
            runCatching {
                val o = JSONObject(json)
                o.keys().forEach { k -> profiles[k] = o.getString(k) }
            }
        }
        p.getString(KEY, null)?.let { json -> fromJson(json)?.let { _settings.value = it } }
    }

    // ---- persistence ---------------------------------------------------------------------

    private fun toJson(s: DspSettings): String = JSONObject()
        .put("enabled", s.enabled)
        .put("preamp", s.preampDb.toDouble())
        .put("gEnabled", s.graphicEnabled)
        .put("gBands", s.graphicBands)
        .put("gGains", JSONArray(s.graphicGains.map { it.toDouble() }))
        .put("pEnabled", s.parametricEnabled)
        .put("param", JSONArray(s.parametric.map {
            JSONObject().put("on", it.enabled).put("f", it.freqHz.toDouble())
                .put("g", it.gainDb.toDouble()).put("q", it.q.toDouble())
        }))
        .put("bass", s.bassDb.toDouble())
        .put("treble", s.trebleDb.toDouble())
        .put("balance", s.balance.toDouble())
        .put("limiter", s.limiter)
        .put("ceiling", s.limiterCeilingDb.toDouble())
        .put("bassBoost", s.bassBoost)
        .put("virt", s.virtualizer)
        .put("loud", s.loudnessGainMb)
        .put("preset", s.preset)
        .toString()

    private fun fromJson(json: String): DspSettings? = try {
        val o = JSONObject(json)
        val gains = o.optJSONArray("gGains") ?: JSONArray()
        val params = o.optJSONArray("param") ?: JSONArray()
        DspSettings(
            enabled = o.optBoolean("enabled", true),
            preampDb = o.optDouble("preamp", 0.0).toFloat().coerceIn(-24f, 24f),
            graphicEnabled = o.optBoolean("gEnabled", true),
            graphicBands = o.optInt("gBands", 10).let { if (it == 5 || it == 15) it else 10 },
            graphicGains = (0 until gains.length()).map { gains.optDouble(it, 0.0).toFloat().coerceIn(-15f, 15f) },
            parametricEnabled = o.optBoolean("pEnabled", true),
            parametric = (0 until minOf(params.length(), MAX_PARAMETRIC)).mapNotNull { i ->
                params.optJSONObject(i)?.let {
                    ParametricBand(
                        enabled = it.optBoolean("on", true),
                        freqHz = it.optDouble("f", 1000.0).toFloat().coerceIn(20f, 20000f),
                        gainDb = it.optDouble("g", 0.0).toFloat().coerceIn(-15f, 15f),
                        q = it.optDouble("q", 1.0).toFloat().coerceIn(0.1f, 18f)
                    )
                }
            },
            bassDb = o.optDouble("bass", 0.0).toFloat().coerceIn(-15f, 15f),
            trebleDb = o.optDouble("treble", 0.0).toFloat().coerceIn(-15f, 15f),
            balance = o.optDouble("balance", 0.0).toFloat().coerceIn(-1f, 1f),
            limiter = o.optBoolean("limiter", true),
            limiterCeilingDb = o.optDouble("ceiling", -1.0).toFloat().coerceIn(-12f, 0f),
            bassBoost = o.optInt("bassBoost", 0).coerceIn(0, 1000),
            virtualizer = o.optInt("virt", 0).coerceIn(0, 1000),
            loudnessGainMb = o.optInt("loud", 0).coerceIn(0, 1500),
            preset = o.optString("preset", "Flat")
        )
    } catch (e: Exception) {
        null
    }

    private fun persist() {
        val s = _settings.value
        val p = prefs ?: return
        val json = toJson(s)
        val editor = p.edit().putString(KEY, json)
        if (_perOutput.value) {
            profiles[_output.value.name] = json
            val all = JSONObject()
            profiles.forEach { (k, v) -> all.put(k, v) }
            editor.putString(KEY_PROFILES, all.toString())
        }
        editor.apply()
    }

    fun update(block: (DspSettings) -> DspSettings) {
        _settings.update(block)
        persist()
    }

    fun publishCaps(caps: DspCaps) {
        _caps.value = caps
    }

    // ---- per-output profiles -------------------------------------------------------------

    fun setPerOutput(on: Boolean) {
        _perOutput.value = on
        prefs?.edit()?.putBoolean(KEY_PER_OUTPUT, on)?.apply()
        if (on) persist() // the current settings become this output's profile
    }

    /** Called by the playback service when the audio route changes. */
    fun onOutputChanged(kind: OutputKind) {
        if (kind == _output.value) return
        _output.value = kind
        if (!_perOutput.value) return
        val saved = profiles[kind.name]?.let { fromJson(it) }
        if (saved != null) _settings.value = saved else persist() // new output starts from current settings
        prefs?.edit()?.putString(KEY, toJson(_settings.value))?.apply()
    }

    // ---- editing helpers -----------------------------------------------------------------

    fun setGraphicBands(count: Int) {
        val n = if (count == 5 || count == 15) count else 10
        update { s ->
            if (s.graphicBands == n) s else s.copy(graphicBands = n, graphicGains = List(n) { 0f }, preset = "Flat")
        }
    }

    fun setGraphicGain(index: Int, db: Float) {
        update { s ->
            val n = s.graphicBands
            if (index !in 0 until n) return@update s
            val gains = (0 until n).map { s.graphicGains.getOrElse(it) { 0f } }.toMutableList()
            gains[index] = db.coerceIn(-15f, 15f)
            s.copy(graphicGains = gains, preset = "Custom")
        }
    }

    fun applyPreset(name: String) {
        val curve = PRESETS[name] ?: return
        update { s ->
            val freqs = graphicFrequencies(s.graphicBands)
            s.copy(graphicGains = freqs.map { interpolateDb(curve, it.toInt()).coerceIn(-15f, 15f) }, preset = name)
        }
    }

    fun addParametricBand() {
        update { s ->
            if (s.parametric.size >= MAX_PARAMETRIC) s
            else s.copy(parametric = s.parametric + ParametricBand(), preset = "Custom")
        }
    }

    fun changeParametric(index: Int, block: (ParametricBand) -> ParametricBand) {
        update { s ->
            if (index !in s.parametric.indices) s
            else s.copy(parametric = s.parametric.mapIndexed { i, b -> if (i == index) block(b) else b }, preset = "Custom")
        }
    }

    fun removeParametric(index: Int) {
        update { s ->
            if (index !in s.parametric.indices) s
            else s.copy(parametric = s.parametric.filterIndexed { i, _ -> i != index }, preset = "Custom")
        }
    }

    fun reset() {
        update { DspSettings(enabled = it.enabled, graphicBands = it.graphicBands, graphicGains = List(it.graphicBands) { 0f }) }
    }

    /** Builds the parameter block the DSP chain runs on. */
    fun toParams(s: DspSettings): DspChain.Params {
        val p = DspChain.Params()
        p.enabled = s.enabled
        p.preampDb = s.preampDb
        p.graphicEnabled = s.graphicEnabled
        p.graphicHz = graphicFrequencies(s.graphicBands)
        p.graphicGainDb = FloatArray(s.graphicBands) { s.graphicGains.getOrElse(it) { 0f } }
        p.parametricEnabled = s.parametricEnabled
        p.parametric = s.parametric.map { DspChain.Band(it.freqHz, it.gainDb, it.q).also { b -> b.enabled = it.enabled } }.toTypedArray()
        p.bassDb = s.bassDb
        p.trebleDb = s.trebleDb
        p.balance = s.balance
        p.limiter = s.limiter
        p.limiterCeilingDb = s.limiterCeilingDb
        return p
    }

    private fun interpolateDb(curve: List<Pair<Int, Float>>, hz: Int): Float {
        if (hz <= curve.first().first) return curve.first().second
        if (hz >= curve.last().first) return curve.last().second
        for (i in 0 until curve.size - 1) {
            val (f0, g0) = curve[i]
            val (f1, g1) = curve[i + 1]
            if (hz in f0..f1) {
                val t = (ln(hz.toDouble()) - ln(f0.toDouble())) / (ln(f1.toDouble()) - ln(f0.toDouble()))
                return g0 + (g1 - g0) * t.toFloat()
            }
        }
        return 0f
    }
}
