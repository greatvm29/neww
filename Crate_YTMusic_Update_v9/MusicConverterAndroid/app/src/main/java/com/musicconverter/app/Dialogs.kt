package com.musicconverter.app

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Generic message (errors, info)
// ---------------------------------------------------------------------------

@Composable
fun MessageDialog(info: DialogInfo, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(info.title) },
        text = { Text(info.message) },
        shape = RoundedCornerShape(28.dp),
        containerColor = Crate.SurfaceHigh,
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}

// ---------------------------------------------------------------------------
// "Receipt" shown when a pressing run finishes
// ---------------------------------------------------------------------------

@Composable
private fun RowScope.Stat(label: String, value: Int, color: Color) {
    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        CountUp(value = value, fontSize = 22.sp, color = color)
        Text(label, color = Crate.Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun SummaryDialog(summary: Summary, onDismiss: () -> Unit, onPlay: ((Int) -> Unit)? = null) {
    val celebrate = summary.completed > 0 && !summary.stopped

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (celebrate) {
                ConfettiBurst(trigger = 1, modifier = Modifier.fillMaxSize())
            }
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Crate.SurfaceHigh,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (summary.stopped) "STOPPED" else "PRESSED",
                        color = if (summary.stopped) Crate.Muted else Crate.Mint,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 4.sp,
                        fontSize = 13.sp
                    )
                    CountUp(value = summary.completed, fontSize = 72.sp, color = Crate.Amber)
                    Text(
                        if (summary.completed == 1) "song added to your library" else "songs added to your library",
                        color = Crate.Muted,
                        fontSize = 14.sp
                    )

                    Spacer(Modifier.height(20.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Stat(label = "Synced\nlyrics", value = summary.syncedLyrics, color = Crate.Text)
                        Stat(label = "Plain\nlyrics", value = summary.plainLyrics, color = Crate.Text)
                        Stat(label = "Skipped", value = summary.skipped, color = Crate.Text)
                        Stat(
                            label = "Failed",
                            value = summary.failed,
                            color = if (summary.failed > 0) Crate.Danger else Crate.Text
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        if (summary.failed > 0) {
                            "Failed songs can be retried from the button below the list."
                        } else {
                            "Saved to Music/${MusicLibrary.FOLDER_NAME}"
                        },
                        color = Crate.Muted,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(20.dp))
                    if (onPlay != null && summary.completed > 0) {
                        PressButton(
                            text = "PLAY IN CRATE",
                            enabled = true,
                            stop = false,
                            onClick = { onPlay(summary.completed); onDismiss() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    PressButton(
                        text = "DONE",
                        enabled = true,
                        stop = false,
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Edit one song
// ---------------------------------------------------------------------------

@Composable
fun SongEditorDialog(
    song: Song,
    onDismiss: () -> Unit,
    onSave: (Song) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf(song.title) }
    var artist by remember {
        mutableStateOf(if (song.artist.equals("Unknown", ignoreCase = true)) "" else song.artist)
    }
    var album by remember { mutableStateOf(song.album) }
    var genre by remember { mutableStateOf(song.genre) }
    var coverMode by remember { mutableStateOf(song.coverMode) }
    var coverPath by remember { mutableStateOf(song.coverPath) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = CoverArt.importCustom(context, uri, song.videoId)
                if (path != null) {
                    coverPath = path
                    coverMode = CoverMode.CUSTOM
                } else {
                    Toast.makeText(context, "Could not read that image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val working = song.copy(
        title = title,
        artist = artist,
        album = album,
        genre = genre,
        coverMode = coverMode,
        coverPath = coverPath
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit song") },
        shape = RoundedCornerShape(28.dp),
        containerColor = Crate.SurfaceHigh,
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(song = working, size = 96.dp, corner = 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        if (song.coverUrl != null) {
                            TextButton(onClick = {
                                coverMode = CoverMode.ONLINE
                                coverPath = null
                            }) { Text("Matched cover") }
                        }
                        TextButton(onClick = {
                            coverMode = CoverMode.YOUTUBE
                            coverPath = null
                        }) { Text("YouTube thumbnail") }
                        TextButton(onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }) { Text("Choose image...") }
                        TextButton(onClick = {
                            coverMode = CoverMode.NONE
                            coverPath = null
                        }) { Text("No cover") }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Genre (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Lyrics are looked up automatically when the song is converted.",
                    color = Crate.Muted,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    working.copy(
                        title = title.trim().ifBlank { song.title },
                        artist = artist.trim().ifBlank { "Unknown" },
                        album = album.trim(),
                        genre = genre.trim()
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------------------------------------------------------------------------
// Edit every song at once
// ---------------------------------------------------------------------------

@Composable
fun BulkEditDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val path = CoverArt.importCustom(context, uri, "all")
                if (path != null) {
                    Converter.applyToAll(context, coverMode = CoverMode.CUSTOM, coverPath = path)
                    Toast.makeText(context, "Cover applied to all songs", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not read that image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit all songs") },
        shape = RoundedCornerShape(28.dp),
        containerColor = Crate.SurfaceHigh,
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Artist, album and genre are applied when you tap Apply. Leave a field empty to keep " +
                        "each song's current value.",
                    color = Crate.Muted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist for all songs") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album for all songs") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Genre for all songs") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text("Cover art (applied immediately)", color = Crate.Text, fontWeight = FontWeight.SemiBold)
                OutlinedButton(
                    onClick = {
                        Converter.applyToAll(context, coverMode = CoverMode.ONLINE)
                        Toast.makeText(context, "Using matched covers", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Use matched covers") }
                OutlinedButton(
                    onClick = {
                        Converter.applyToAll(context, coverMode = CoverMode.YOUTUBE)
                        Toast.makeText(context, "Using YouTube thumbnails", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Use YouTube thumbnails") }
                OutlinedButton(
                    onClick = {
                        Converter.applyToAll(context, coverMode = CoverMode.NONE)
                        Toast.makeText(context, "Covers removed", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Remove all covers") }
                OutlinedButton(
                    onClick = {
                        picker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Choose one image for all...") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Converter.applyToAll(context, artist = artist, album = album, genre = genre)
                onDismiss()
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
