package com.musicconverter.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicconverter.app.core.DspChain
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Equaliser and DSP. Everything on the EQ / tone / balance / limiter tabs is applied by the
 * app's own DSP chain to the audio being played, on every device. The "Device effects" card uses
 * Android's built-in effects and is marked unsupported where the device lacks them.
 */
@Composable
fun DspScreen() {
    val settings by DspStore.settings.collectAsStateWithLifecycle()
    val caps by DspStore.caps.collectAsStateWithLifecycle()
    val output by DspStore.output.collectAsStateWithLifecycle()
    val perOutput by DspStore.perOutput.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("Graphic") }
    val sliderColors = SliderDefaults.colors(
        thumbColor = Crate.Amber, activeTrackColor = Crate.Amber, inactiveTrackColor = Crate.Line
    )

    Column(
        modifier = Modifier.fillMaxSize().background(Crate.Ink).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EQUALIZER", color = Crate.Text, fontWeight = FontWeight.Black, fontSize = 22.sp, letterSpacing = 4.sp)
                Text("Output: ${output.label}", color = Crate.Muted, fontSize = 11.sp, letterSpacing = 1.sp)
            }
            Switch(
                checked = settings.enabled,
                onCheckedChange = { on -> DspStore.update { it.copy(enabled = on) } },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber,
                    uncheckedThumbColor = Crate.Muted, uncheckedTrackColor = Crate.SurfaceHigh
                )
            )
        }
        Spacer(Modifier.height(12.dp))

        // Preamp first: it is the headroom control for every boost below.
        Panel {
            ValueRow("Preamp", signed(settings.preampDb) + " dB")
            Slider(
                value = settings.preampDb,
                onValueChange = { v -> DspStore.update { it.copy(preampDb = (v * 2).roundToInt() / 2f) } },
                valueRange = -15f..15f, enabled = settings.enabled, colors = sliderColors
            )
            Text("Lower the preamp when you boost bands, so peaks do not clip.", color = Crate.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("Graphic", "Parametric", "Tone", "Limiter", "Device", "Output")) { name ->
                Pill(name.uppercase(), tab == name, { tab = name })
            }
        }
        Spacer(Modifier.height(12.dp))

        when (tab) {
            "Graphic" -> GraphicTab(settings, sliderColors)
            "Parametric" -> ParametricTab(settings, sliderColors)
            "Tone" -> Panel {
                ValueRow("Bass", signed(settings.bassDb) + " dB")
                Slider(settings.bassDb, { v -> DspStore.update { it.copy(bassDb = (v * 2).roundToInt() / 2f) } },
                    valueRange = -12f..12f, enabled = settings.enabled, colors = sliderColors)
                ValueRow("Treble", signed(settings.trebleDb) + " dB")
                Slider(settings.trebleDb, { v -> DspStore.update { it.copy(trebleDb = (v * 2).roundToInt() / 2f) } },
                    valueRange = -12f..12f, enabled = settings.enabled, colors = sliderColors)
                ValueRow("Balance", balanceLabel(settings.balance))
                Slider(settings.balance, { v -> DspStore.update { it.copy(balance = if (kotlin.math.abs(v) < 0.04f) 0f else v) } },
                    valueRange = -1f..1f, enabled = settings.enabled, colors = sliderColors)
                Text("Bass and treble are shelving filters at 110 Hz and 8 kHz. Balance lowers one channel; it never boosts.",
                    color = Crate.Muted, fontSize = 11.sp)
            }
            "Limiter" -> Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Peak limiter", color = Crate.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.limiter,
                        onCheckedChange = { on -> DspStore.update { it.copy(limiter = on) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber)
                    )
                }
                ValueRow("Ceiling", signed(settings.limiterCeilingDb) + " dBFS")
                Slider(settings.limiterCeilingDb, { v -> DspStore.update { it.copy(limiterCeilingDb = (v * 2).roundToInt() / 2f) } },
                    valueRange = -12f..0f, enabled = settings.enabled && settings.limiter, colors = sliderColors)
                Text("Catches peaks created by boosts and holds the output under the ceiling instead of letting it clip.",
                    color = Crate.Muted, fontSize = 11.sp)
            }
            "Device" -> Panel {
                Text("Android device effects", color = Crate.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Provided by your phone's audio engine; sound and strength vary between devices.",
                    color = Crate.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                if (!caps.ready) {
                    Text("Device effects attach once the player starts. Play a track first.", color = Crate.Muted, fontSize = 12.sp)
                }
                ValueRow("Bass boost", if (caps.bassBoost) "${settings.bassBoost / 10}%" else "not supported")
                Slider(settings.bassBoost.toFloat(), { v -> DspStore.update { it.copy(bassBoost = v.roundToInt()) } },
                    valueRange = 0f..1000f, enabled = settings.enabled && caps.bassBoost, colors = sliderColors)
                ValueRow("Stereo widening", if (caps.virtualizer) "${settings.virtualizer / 10}%" else "not supported")
                Slider(settings.virtualizer.toFloat(), { v -> DspStore.update { it.copy(virtualizer = v.roundToInt()) } },
                    valueRange = 0f..1000f, enabled = settings.enabled && caps.virtualizer, colors = sliderColors)
                ValueRow("Loudness gain", if (caps.loudness) "+${settings.loudnessGainMb / 100}.${(settings.loudnessGainMb % 100) / 10} dB" else "not supported")
                Slider(settings.loudnessGainMb.toFloat(), { v -> DspStore.update { it.copy(loudnessGainMb = v.roundToInt()) } },
                    valueRange = 0f..1500f, enabled = settings.enabled && caps.loudness, colors = sliderColors)
            }
            else -> Panel { // "Output"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Separate settings per output", color = Crate.Text, fontSize = 14.sp)
                        Text("Speaker, wired headset, Bluetooth and USB each remember their own EQ and tone.",
                            color = Crate.Muted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = perOutput,
                        onCheckedChange = { DspStore.setPerOutput(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("Active output: ${output.label}", color = Crate.Amber, fontSize = 13.sp)
                Text("Detected from Android's audio route. Switching headphones or Bluetooth loads that output's profile.",
                    color = Crate.Muted, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(16.dp))
        Pill("RESET EQ", selected = false, onClick = { DspStore.reset() })
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GraphicTab(settings: DspSettings, sliderColors: androidx.compose.material3.SliderColors) {
    val freqs = DspStore.graphicFrequencies(settings.graphicBands)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(5, 10, 15).forEach { n ->
            Pill("$n BANDS", settings.graphicBands == n, { DspStore.setGraphicBands(n) })
        }
        Spacer(Modifier.weight(1f))
        Switch(
            checked = settings.graphicEnabled,
            onCheckedChange = { on -> DspStore.update { it.copy(graphicEnabled = on) } },
            colors = SwitchDefaults.colors(checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber)
        )
    }
    Spacer(Modifier.height(10.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(DspStore.presetNames) { name ->
            Pill(name, settings.preset == name, { DspStore.applyPreset(name) })
        }
    }
    Spacer(Modifier.height(10.dp))
    ResponseCurve(settings)
    Spacer(Modifier.height(10.dp))
    Panel {
        Row(Modifier.fillMaxWidth().height(230.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            freqs.forEachIndexed { i, hz ->
                val gain = settings.graphicGains.getOrElse(i) { 0f }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(signed(gain).removeSuffix(".0"), color = Crate.Amber, fontSize = 9.sp, maxLines = 1)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        VerticalSlider(
                            value = gain, range = -15f..15f, enabled = settings.enabled && settings.graphicEnabled,
                            onChange = { DspStore.setGraphicGain(i, (it * 2).roundToInt() / 2f) }, colors = sliderColors
                        )
                    }
                    Text(shortHz(hz), color = Crate.Muted, fontSize = 9.sp, maxLines = 1)
                }
            }
        }
    }
}

/** A Slider turned on its side using a layout rotation so it fits a graphic-EQ column. */
@Composable
private fun VerticalSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    colors: androidx.compose.material3.SliderColors
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val length = maxHeight
        Slider(
            value = value, onValueChange = onChange, valueRange = range, enabled = enabled, colors = colors,
            modifier = Modifier
                .requiredWidth(length)
                .rotate(-90f)
        )
    }
}

@Composable
private fun ParametricTab(settings: DspSettings, sliderColors: androidx.compose.material3.SliderColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Up to ${DspChain.MAX_PARAMETRIC} bands", color = Crate.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = settings.parametricEnabled,
            onCheckedChange = { on -> DspStore.update { it.copy(parametricEnabled = on) } },
            colors = SwitchDefaults.colors(checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber)
        )
    }
    ResponseCurve(settings)
    Spacer(Modifier.height(8.dp))
    if (settings.parametric.isEmpty()) {
        Panel { Text("No parametric bands yet. Add one and set its frequency, gain and Q.", color = Crate.Muted, fontSize = 13.sp) }
    }
    settings.parametric.forEachIndexed { i, band ->
        Spacer(Modifier.height(8.dp))
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Band ${i + 1}", color = Crate.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(
                    checked = band.enabled,
                    onCheckedChange = { on -> DspStore.changeParametric(i) { it.copy(enabled = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Crate.Ink, checkedTrackColor = Crate.Amber)
                )
                Spacer(Modifier.width(8.dp))
                Pill("REMOVE", false, { DspStore.removeParametric(i) })
            }
            // Frequency is a log axis: slider runs 0..1 across 20 Hz..20 kHz.
            ValueRow("Frequency", longHz(band.freqHz))
            Slider(
                value = hzToPos(band.freqHz),
                onValueChange = { p -> DspStore.changeParametric(i) { it.copy(freqHz = posToHz(p)) } },
                enabled = settings.enabled, colors = sliderColors
            )
            ValueRow("Gain", signed(band.gainDb) + " dB")
            Slider(
                value = band.gainDb,
                onValueChange = { v -> DspStore.changeParametric(i) { it.copy(gainDb = (v * 2).roundToInt() / 2f) } },
                valueRange = -15f..15f, enabled = settings.enabled, colors = sliderColors
            )
            ValueRow("Q", "%.1f".format(band.q))
            Slider(
                value = band.q,
                onValueChange = { v -> DspStore.changeParametric(i) { it.copy(q = (v * 10).roundToInt() / 10f) } },
                valueRange = 0.3f..10f, enabled = settings.enabled, colors = sliderColors
            )
        }
    }
    if (settings.parametric.size < DspChain.MAX_PARAMETRIC) {
        Spacer(Modifier.height(10.dp))
        Pill("+ ADD BAND", true, { DspStore.addParametricBand() })
    }
}

/** The combined EQ response, calculated from the same filters the audio runs through. */
@Composable
private fun ResponseCurve(settings: DspSettings) {
    val points = remember(settings) {
        val chain = DspChain(48000, 2)
        chain.configure(DspStore.toParams(settings.copy(preampDb = 0f, limiter = false)))
        (0..120).map { chain.responseDb(20.0 * (1000.0).pow(it / 120.0)) }
    }
    Box(Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(14.dp)).background(Crate.Surface)) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            val mid = size.height / 2f
            drawLine(Crate.Line, Offset(0f, mid), Offset(size.width, mid), 2f)
            val path = Path()
            points.forEachIndexed { i, db ->
                val x = size.width * i / (points.size - 1)
                val y = mid - (db.toFloat().coerceIn(-18f, 18f) / 18f) * (size.height / 2f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Crate.Amber, style = Stroke(width = 4f))
        }
    }
}

private fun hzToPos(hz: Float): Float = (ln(hz / 20f) / ln(1000f)).coerceIn(0f, 1f)
private fun posToHz(p: Float): Float {
    val hz = 20f * 1000f.pow(p.coerceIn(0f, 1f))
    return if (hz >= 1000f) (hz / 100f).roundToInt() * 100f else if (hz >= 100f) (hz / 5f).roundToInt() * 5f else hz.roundToInt().toFloat()
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Crate.Surface).padding(16.dp)) { content() }
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Crate.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = Crate.Amber, fontSize = 13.sp)
    }
}

private fun signed(db: Float): String = (if (db > 0f) "+" else "") + "%.1f".format(db)

private fun balanceLabel(b: Float): String =
    if (b == 0f) "Centre" else if (b < 0f) "Left ${(-b * 100).roundToInt()}%" else "Right ${(b * 100).roundToInt()}%"

private fun shortHz(hz: Float): String = if (hz >= 1000f) "${(hz / 1000f).let { if (it % 1f == 0f) it.toInt().toString() else "%.1f".format(it) }}k" else hz.roundToInt().toString()

private fun longHz(hz: Float): String = if (hz >= 1000f) "%.2f kHz".format(hz / 1000f) else "${hz.roundToInt()} Hz"
