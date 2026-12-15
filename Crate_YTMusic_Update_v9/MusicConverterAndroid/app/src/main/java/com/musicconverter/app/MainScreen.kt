package com.musicconverter.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.musicconverter.app.core.Progress

private fun phaseLabel(phase: Phase, allPressed: Boolean, hasSongs: Boolean): String =
    if (phase == Phase.EXTRACTING) "FINDING SONGS"
    else if (phase == Phase.MATCHING) "MATCHING"
    else if (phase == Phase.CONVERTING) "NOW PRESSING"
    else if (phase == Phase.UPDATING) "UPDATING"
    else if (allPressed) "ALL PRESSED"
    else if (hasSongs) "READY TO PRESS"
    else "NOTHING YET"

@Composable
fun MainScreen(
    sharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
    onPlayPressed: ((Int) -> Unit)? = null,
    playing: Boolean = false,
    onOpenPlayer: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    onOpenEqualizer: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by Converter.state.collectAsState()

    var url by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showBulkEdit by remember { mutableStateOf(false) }

    // A link shared from the YouTube app fills the field and starts extraction.
    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            url = sharedUrl
            onSharedUrlConsumed()
            Converter.extract(context, sharedUrl)
        }
    }

    fun beginConversion() {
        Converter.convert(context)
        ConversionService.start(context)
    }

    // Android 13+ needs a runtime permission to show the progress notification.
    // Conversion works either way; this only affects whether the notification is visible.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { beginConversion() }

    fun onPressClicked() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginConversion()
        }
    }

    // ---- derived values for the hero + dock -------------------------------
    val total = state.songs.size
    val converting = state.phase == Phase.CONVERTING
    val matching = state.phase == Phase.MATCHING

    val nowSong = state.songs.getOrNull(state.nowIndex)?.song ?: state.songs.firstOrNull()?.song
    val cover by produceState<Bitmap?>(null, nowSong) {
        value = if (nowSong == null) null else CoverArt.preview(nowSong)
    }
    val glow = rememberGlow(cover)

    val activePercents = state.songs
        .filter { it.status == SongStatus.CONVERTING }
        .map { it.progress }
        .toFloatArray()
    val overall = if (matching) {
        if (state.matchTotal == 0) 0f else (state.doneCount.toFloat() / state.matchTotal).coerceIn(0f, 1f)
    } else {
        Progress.overall(state.doneCount, total, activePercents)
    }
    val eta = if (converting) {
        Progress.formatEta(
            Progress.etaSeconds(
                System.currentTimeMillis() - state.startedAt,
                (overall * total).toDouble(),
                total
            )
        )
    } else {
        ""
    }

    val allPressed = total > 0 && state.songs.all {
        it.status == SongStatus.COMPLETED || it.status == SongStatus.SKIPPED
    }
    val failedCount = state.songs.count { it.status == SongStatus.FAILED }

    val pressLabel = if (converting) {
        "STOP"
    } else if (matching) {
        "STOP MATCHING"
    } else if (failedCount > 0) {
        "RETRY FAILED ($failedCount)"
    } else if (total > 0) {
        "PRESS ALL ($total)"
    } else {
        "PRESS ALL"
    }

    Box(modifier = Modifier.fillMaxSize().background(Crate.Ink)) {
        // ambient glow from the current cover, fading into the ink background
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(520.dp)
                .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.28f), Color.Transparent)))
        )

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "CRATE",
                            color = Crate.Text,
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            letterSpacing = 4.sp
                        )
                        Text(
                            "playlist pressing plant",
                            color = Crate.Muted,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                    }
                    if (onOpenPlayer != null) {
                        ModeToggle(
                            playerSelected = false,
                            playing = playing,
                            onConvert = {},
                            onPlayer = onOpenPlayer
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = Crate.Text)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (onOpenLibrary != null) {
                                DropdownMenuItem(text = { Text("Library") }, onClick = { menuOpen = false; onOpenLibrary() })
                            }
                            if (onOpenEqualizer != null) {
                                DropdownMenuItem(text = { Text("Equalizer") }, onClick = { menuOpen = false; onOpenEqualizer() })
                            }
                            if (onOpenSettings != null) {
                                DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onOpenSettings() })
                            }
                            DropdownMenuItem(
                                text = { Text("Match artist & cover art") },
                                enabled = !state.busy && state.songs.any { !it.song.verified },
                                onClick = {
                                    menuOpen = false
                                    Converter.matchUnverified(context)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Update yt-dlp") },
                                enabled = !state.busy,
                                onClick = {
                                    menuOpen = false
                                    Converter.updateEngine(context)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Reset history") },
                                enabled = !state.busy,
                                onClick = {
                                    menuOpen = false
                                    Converter.resetHistory(context)
                                }
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = Crate.Surface,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    shadowElevation = 16.dp
                ) {
                    Column(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        Text(
                            state.statusText,
                            color = if (state.statusIsError) Crate.Danger else Crate.Muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                        LaneSelector(
                            selected = state.lanes,
                            enabled = !state.busy,
                            onSelect = { n -> Converter.setLanes(context, n) }
                        )
                        Spacer(Modifier.height(12.dp))
                        PressButton(
                            text = pressLabel,
                            enabled = converting || matching || (!state.busy && total > 0),
                            stop = converting || matching,
                            onClick = {
                                if (converting || matching) Converter.cancel() else onPressClicked()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftChip(text = "Open folder", enabled = true, onClick = { openMusicFolder(context) })
                            SoftChip(
                                text = "Clear",
                                enabled = !state.busy && total > 0,
                                onClick = {
                                    url = ""
                                    Converter.clear(context)
                                }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // ---- hero: the turntable + what is being pressed right now ----
                item(key = "hero") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Turntable(
                            spinning = converting || matching,
                            progress = overall,
                            cover = cover,
                            glow = glow,
                            modifier = Modifier.fillMaxWidth().height(220.dp)
                        )
                        NowPressing(
                            state = state,
                            nowSong = nowSong,
                            overall = overall,
                            eta = eta,
                            allPressed = allPressed
                        )
                    }
                }

                // ---- playlist link input ----
                item(key = "input") {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            placeholder = { Text("Paste a YouTube playlist link") },
                            singleLine = true,
                            enabled = !state.busy,
                            shape = RoundedCornerShape(28.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { Converter.extract(context, url) }),
                            trailingIcon = {
                                IconButton(
                                    onClick = { Converter.extract(context, url) },
                                    enabled = !state.busy
                                ) {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = "Find songs",
                                        tint = Crate.Amber
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SoftChip(
                            text = "Paste from clipboard",
                            enabled = !state.busy,
                            onClick = {
                                val clip = clipboard.getText()?.text
                                if (!clip.isNullOrBlank()) url = clip.trim()
                            }
                        )
                    }
                }

                // ---- Find -> Match -> Press ----
                item(key = "stepper") {
                    StageStepper(phase = state.phase, hasSongs = total > 0, allPressed = allPressed)
                }

                if (total == 0) {
                    item(key = "empty") { EmptyCrate() }
                } else {
                    item(key = "header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 12.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "THE CRATE  \u00B7  $total",
                                color = Crate.Muted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                letterSpacing = 2.sp,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { showBulkEdit = true },
                                enabled = !state.busy
                            ) { Text("Edit all") }
                        }
                    }
                    itemsIndexed(
                        state.songs,
                        key = { index, item -> "$index-${item.song.url}" }
                    ) { index, item ->
                        SleeveRow(
                            item = item,
                            enabled = !state.busy,
                            onClick = { editingIndex = index }
                        )
                    }
                }
            }
        }
    }

    // ---- dialogs -----------------------------------------------------------
    editingIndex?.let { index ->
        state.songs.getOrNull(index)?.let { current ->
            SongEditorDialog(
                song = current.song,
                onDismiss = { editingIndex = null },
                onSave = { updated ->
                    Converter.updateSong(context, index, updated)
                    editingIndex = null
                }
            )
        }
    }

    if (showBulkEdit) {
        BulkEditDialog(onDismiss = { showBulkEdit = false })
    }

    state.summary?.let { summary ->
        SummaryDialog(summary = summary, onDismiss = { Converter.dismissSummary() }, onPlay = onPlayPressed)
    }

    state.dialog?.let { info ->
        MessageDialog(info = info, onDismiss = { Converter.dismissDialog() })
    }
}

/** Headline under the turntable: what is happening, which song, and how far along we are. */
@Composable
private fun NowPressing(
    state: UiState,
    nowSong: Song?,
    overall: Float,
    eta: String,
    allPressed: Boolean
) {
    val total = state.songs.size
    val animatedOverall by animateFloatAsState(
        targetValue = overall,
        animationSpec = tween(durationMillis = 300),
        label = "overall"
    )
    val counter = if (state.phase == Phase.CONVERTING) {
        "%02d / %02d".format(state.doneCount, total)
    } else if (state.phase == Phase.MATCHING) {
        "%02d / %02d".format(state.doneCount, state.matchTotal)
    } else if (total > 0) {
        "$total songs"
    } else {
        ""
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(
            phaseLabel(state.phase, allPressed, total > 0),
            color = Crate.Amber,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            letterSpacing = 3.sp
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = nowSong?.title ?: "Drop a playlist",
            color = Crate.Text,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (nowSong != null) nowSong.artist else "Paste a link below to begin",
            color = Crate.Muted,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Crate.Line)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedOverall)
                    .fillMaxHeight()
                    .background(Crate.AccentBrush)
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                counter,
                color = Crate.Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
            Spacer(Modifier.weight(1f))
            if (eta.isNotBlank()) {
                Text("~$eta left", color = Crate.Muted, fontSize = 12.sp)
            }
        }
    }
}

/** ui.py: open_downloads - opens Music/MusicConverter in the system file manager. */
private fun openMusicFolder(context: Context) {
    try {
        val uri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Music/${MusicLibrary.FOLDER_NAME}"
        )
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "Your songs are in Music/${MusicLibrary.FOLDER_NAME}",
            Toast.LENGTH_LONG
        ).show()
    }
}
