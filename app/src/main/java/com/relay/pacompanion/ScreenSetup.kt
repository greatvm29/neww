package com.relay.pacompanion

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Setup: Poweramp connection, notifications, background running, save format, engine, diagnostics. */
@Composable
fun SetupScreen(vm: RelayViewModel) {
    val engineNote by vm.engineNote.collectAsStateWithLifecycle()
    val format by vm.format.collectAsStateWithLifecycle()
    val timings by vm.timings.collectAsStateWithLifecycle()
    val taste by vm.taste.collectAsStateWithLifecycle()
    val tasteOn by vm.tasteEnabled.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val askNotifications = LocalAskNotifications.current
    val installed = vm.powerampInstalled()
    val notificationsOn = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    ContentWidth {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Setup", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

            InfoCard(
                title = if (installed) "Poweramp connected" else "Poweramp not found",
                body = if (installed) "Tap any song to play it in Poweramp." else "Install Poweramp (build 862 or newer), then come back.",
                color = if (installed) Crate.Mint else Crate.Danger
            )

            InfoCard(
                title = "Show Up Next inside Poweramp's library",
                body = "1. In Poweramp open Settings > Library > Music Folders.\n" +
                    "2. Tap + and choose \"Relay\", then confirm.\n" +
                    "3. Add songs in Discover, open Collection, tap Sync to Poweramp, then open Folders > Relay in Poweramp.\n\n" +
                    "Songs there behave like normal tracks: queues, playlists, crossfade, EQ.",
                color = Crate.Amber
            )

            InfoCard(
                title = "Save format",
                body = "MP3 192 kbps: converted, tagged with cover and lyrics (same as the original Crate download).\n" +
                    "M4A original: no conversion, much faster, no quality loss, same tags.",
                color = Crate.Amber
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FormatButton("MP3 192k", format == Downloader.Format.MP3) { vm.setFormat(Downloader.Format.MP3) }
                    FormatButton("M4A original", format == Downloader.Format.M4A) { vm.setFormat(Downloader.Format.M4A) }
                }
            }

            InfoCard(
                title = if (notificationsOn) "Progress notifications are on" else "Progress notifications are off",
                body = "While songs save, a notification shows which song, the step (downloading, converting, tagging), " +
                    "a progress bar and a Cancel button, even when Relay is closed.",
                color = if (notificationsOn) Crate.Mint else Crate.Danger
            ) {
                if (!notificationsOn) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33) askNotifications()
                            ctx.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
                    ) { Text("Allow notifications") }
                }
            }

            InfoCard(
                title = "Keep saves running in the background",
                body = "Saves run in a foreground service with a wake lock, so they continue when you leave the app. " +
                    "If your phone's battery saver still stops them, set Relay to Unrestricted / Don't optimise.",
                color = Crate.Amber
            ) {
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Battery settings") }
            }

            InfoCard(
                title = if (tasteOn) "Recommendations: learning" else "Recommendations: paused",
                body = (if (taste.events == 0) "Nothing learned yet. " else "${taste.events} signals so far. ") +
                    (if (taste.artists.isNotEmpty()) "Top artists: ${taste.artists.joinToString(", ")}. " else "") +
                    (if (taste.genres.isNotEmpty()) "Top genres: ${taste.genres.joinToString(", ")}. " else "") +
                    "Relay learns from what you play, queue, save, finish and skip. It all stays on this phone; " +
                    "only song names are sent out, to find similar music.",
                color = if (tasteOn) Crate.Mint else Crate.Muted
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FormatButton(if (tasteOn) "Learning on" else "Learning off", tasteOn) { vm.setTasteEnabled(!tasteOn) }
                    OutlinedButton(onClick = vm::resetTaste, enabled = taste.events > 0) { Text("Reset taste") }
                }
            }

            InfoCard(
                title = "Streaming leaves nothing behind",
                body = "Streamed audio goes from YouTube into Poweramp and is never written to storage. Only titles, " +
                    "cover images and lyrics are cached, so replays are instant. Use Save to keep a song.",
                color = Crate.Amber
            )

            var hasCookies by remember { mutableStateOf(CookieStore.has(ctx)) }
            var cookieNote by remember { mutableStateOf("") }
            val pickCookies = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    cookieNote = if (CookieStore.import(ctx, uri)) "Cookies imported."
                    else "That file has no YouTube cookies in cookies.txt format."
                    hasCookies = CookieStore.has(ctx)
                }
            }
            InfoCard(
                title = if (hasCookies) "YouTube cookies added" else "YouTube cookies (optional)",
                body = "Used only after the anonymous attempts fail. Use a spare account: it can get banned. " + cookieNote,
                color = Crate.Amber
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = { pickCookies.launch(arrayOf("*/*")) }) { Text("Import cookies.txt") }
                    if (hasCookies) OutlinedButton(onClick = {
                        CookieStore.clear(ctx); hasCookies = false; cookieNote = ""
                    }) { Text("Remove") }
                }
            }

            Button(onClick = vm::updateEngine, colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) {
                Text("Update yt-dlp")
            }
            if (engineNote.isNotEmpty()) Text(engineNote, color = Crate.Muted)
            Text("If searches or playback start failing, update yt-dlp. YouTube changes often.",
                color = Crate.Muted, style = MaterialTheme.typography.bodySmall)

            if (timings.isNotEmpty()) {
                InfoCard(
                    title = "Last saves: where the time went",
                    body = timings.joinToString("\n\n"),
                    color = Crate.Muted
                )
            }
        }
    }
}

@Composable
private fun FormatButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}
