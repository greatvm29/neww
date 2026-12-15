# Relay - a companion app for Poweramp

Search YouTube (via yt-dlp) and play the result **in Poweramp**, using Poweramp's own engine, EQ and
output. No songs are ever saved: audio is streamed from YouTube straight into Poweramp.

## How it works

| Piece | What it does |
|---|---|
| `YtEngine` | yt-dlp (youtubedl-android). Search + resolve a temporary direct audio URL. Never downloads. |
| `RelayProvider` | A Poweramp **Track Provider** (Android SAF `DocumentsProvider`). Exposes your Up Next list as tracks, with titles, durations and square cover art. |
| `HttpRangeCallback` | Gives Poweramp a *seekable file descriptor* backed by HTTP Range requests (`StorageManager.openProxyFileDescriptor`). Bytes live only in a 512 KB memory window. |
| `PowerampBridge` | Poweramp Intent API: play (`OPEN_TO_PLAY`), play/pause, next, previous, library rescan. |

Two ways to play:

1. **Tap a song** -> Poweramp plays it immediately (no setup). Plays one track at a time.
2. **Up Next + library mode** -> add songs with +, tap *Sync to Poweramp*, then play the **Relay** folder
   inside Poweramp. Poweramp sequences the list natively (queue, crossfade, gapless, playlists).
   One-time setup: Poweramp > Settings > Library > Music Folders > + > pick **Relay**.

## Build

Push this folder to a GitHub repo. The included workflow builds `app-debug.apk` (Actions > Build debug
APK > Artifacts). Or upload a zip and `auto-unzip.yml` unpacks it and starts the build.

Local: Android Studio, open the folder, Run. Needs JDK 17. Default ABI is arm64-v8a
(`-Pabis=arm64-v8a,armeabi-v7a` to add more).

## Status: written but not yet compiled or run

This was written without access to an Android toolchain, so expect to fix a compile error or two and to
test on a real device. Things worth checking first:

- **Poweramp build 862+** is required for track providers.
- **Tap-to-play** sends `OPEN_TO_PLAY` with a document URI that Poweramp must open through our provider.
  Poweramp's docs say content URIs are supported there; confirm it works on your Poweramp build.
  If it doesn't, library mode (Up Next + Sync) is the fallback.
- **Sync** broadcasts `com.maxmpz.audioplayer.ACTION_SCAN_DIRS`. If nothing happens, use Rescan inside Poweramp
  (long-press the Relay folder) - Poweramp doesn't rescan providers by itself.
- **Audio format**: asks yt-dlp for m4a (AAC) first. If a track won't decode, that's where to look.
- **YouTube links expire** and YouTube changes often; *Update yt-dlp* on the Setup tab fixes most breakage.
- Poweramp may open two tracks at once (crossfade); each gets its own stream thread.

Downloading from YouTube is against its terms of service. Fine for personal experiments, not for publishing.
