package com.relay.pacompanion

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Talks to Poweramp through its public Intent API (poweramp_api_lib / PowerampAPI.java).
 * Strings below are copied from that file so this project needs no extra library.
 */
object PowerampBridge {
    const val PKG = "com.maxmpz.audioplayer"
    private const val API_RECEIVER = "com.maxmpz.audioplayer.player.PowerampAPIReceiver"

    const val ACTION_API_COMMAND = "com.maxmpz.audioplayer.API_COMMAND"
    const val ACTION_STATUS_CHANGED = "com.maxmpz.audioplayer.STATUS_CHANGED"
    private const val ACTION_SCAN_DIRS = "com.maxmpz.audioplayer.ACTION_SCAN_DIRS"
    private const val EXTRA_COMMAND = "cmd"

    const val CMD_TOGGLE_PLAY_PAUSE = 1
    const val CMD_PAUSE = 2
    const val CMD_NEXT = 4
    const val CMD_PREVIOUS = 5
    private const val CMD_OPEN_TO_PLAY = 20

    fun isInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(PKG) != null

    private fun send(context: Context, intent: Intent) {
        intent.component = ComponentName(PKG, API_RECEIVER)
        context.sendBroadcast(intent)
    }

    /** Stops the old song immediately while the next one loads. */
    fun pause(context: Context) = command(context, CMD_PAUSE)

    fun command(context: Context, cmd: Int) {
        send(context, Intent(ACTION_API_COMMAND).putExtra(EXTRA_COMMAND, cmd))
    }

    /**
     * Plays one streamed song right now in Poweramp (its own engine, EQ and output).
     * Poweramp opens our provider's document URI; the audio is streamed, not stored.
     */
    fun playNow(context: Context, song: Song) {
        PickStore.remember(song)
        playUri(context, DocumentsContract.buildDocumentUri(RelayProvider.authority(context), "t:${song.id}"))
    }

    /** OPEN_TO_PLAY with any content:// URI Poweramp can open (a streamed song, or a saved file). */
    fun playUri(context: Context, uri: Uri) {
        runCatching { context.grantUriPermission(PKG, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val intent = Intent(ACTION_API_COMMAND)
            .putExtra(EXTRA_COMMAND, CMD_OPEN_TO_PLAY)
            .setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send(context, intent)
    }

    /**
     * Asks Poweramp to rescan its Music Folders so the Up Next list shows up in its library.
     * Poweramp only honours this while this app is in the foreground (call it from a button).
     */
    fun rescan(context: Context) {
        send(context, Intent(ACTION_SCAN_DIRS))
    }

    fun open(context: Context) {
        context.packageManager.getLaunchIntentForPackage(PKG)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(it)
        }
    }
}
