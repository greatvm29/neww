package com.lyricflow

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lyrics.init(this)
        setContent { MaterialTheme(darkColorScheme()) { Screen() } }
    }

    @Composable
    private fun Screen() {
        val renderer = remember { Renderer() }
        var frame by remember { mutableLongStateOf(0) }
        LaunchedEffect(Unit) { while (true) withFrameNanos { frame = it } }
        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) renderer.start() }
        val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
            if (it != null) {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                Lyrics.setFolder(it)
            }
        }
        LifecycleResumeEffect(Unit) {
            renderer.start()
            onPauseOrDispose { renderer.stop() }
        }
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                frame
                drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height) }
            }
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) {
                TextButton({ startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Access") }
                TextButton({ folder.launch(null) }) { Text("LRC folder") }
                TextButton({ mic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Audio") }
                TextButton({
                    startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(this@MainActivity, LyricWallpaper::class.java)))
                }) { Text("Wallpaper") }
            }
        }
    }
}

class LyricWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = object : Engine() {
        private val renderer = Renderer()
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private val tick = object : Runnable {
            override fun run() {
                if (!visible) return
                surfaceHolder.lockHardwareCanvas()?.let {
                    try { renderer.draw(it, it.width.toFloat(), it.height.toFloat()) }
                    finally { surfaceHolder.unlockCanvasAndPost(it) }
                }
                handler.postDelayed(this, 33)
            }
        }
        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(tick)
            if (visible) { Lyrics.init(this@LyricWallpaper); renderer.start(); tick.run() } else renderer.stop()
        }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(tick)
            renderer.stop()
        }
    }
}
