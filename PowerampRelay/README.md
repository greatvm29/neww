# Relay - a companion app for Poweramp

Search YouTube (yt-dlp) and play the result **in Poweramp**, with Poweramp's own engine, EQ and
output. Streamed songs are never written to storage, yet they arrive with the right artist, album,
genre, cover art and lyrics. A Save button keeps any song as a properly tagged file (Crate's
original download, restored).

## What it does

| | |
|---|---|
| **Search** | YouTube search, or paste a video / playlist link. Results are upgraded in the background to the accurate artist, title, album and cover (Deezer, then iTunes). |
| **Tap a song** | Loads stream + tags + cover + lyrics *in parallel*, then tells Poweramp to play it. |
| **Download arrow** | Save to `Music/Relay` as MP3 192k (same as Crate) or the original M4A. Tags, cover and lyrics (timed when they fit, LRCLIB) are embedded. Poweramp picks the file up like any other. |
| **Up Next** | A list exposed to Poweramp as a Track Provider folder ("Relay"), so Poweramp itself queues, crossfades and shuffles it. |
| **Saved** | Everything in `Music/Relay`: play in Poweramp, or delete. |
| **Now Playing** | Cover, lyrics, transport (controls Poweramp), Save, Up Next. |

## How streamed songs get their tags

Poweramp reads the audio through a file descriptor that `RelayProvider` hands out. Its bytes come from
HTTP range requests to YouTube (`HttpRangeCallback`), kept only in a 512 KB memory window. On the way
through, `core/Mp4Tagger.java` swaps the tiny `moov` header for one containing iTunes-style tags
(title, artist, album artist, album, genre, **lyrics**, **cover**). YouTube's M4A audio is fragmented, so
inserting bytes into `moov` is safe and the audio itself is untouched. In library mode the same data
is also served through the provider's cursor columns, thumbnail and lyrics column.

`tests/run_core.sh` proves this against a real fragmented M4A: ffprobe reads every tag and the cover,
the decoded audio is bit-identical, duration is unchanged.

## Why it loads faster

- **Parallel**: yt-dlp, metadata, cover, lyrics and the MP4 header all load at the same time.
- **Right client first**: tries yt-dlp's `android_vr` client first (direct URLs, no JavaScript signature
  solving), then `android`, then the default.
- **No extra round trip**: file size and link expiry are read from the URL itself (`clen`, `expire`).
- **Prepared before Poweramp asks**: the app prepares a song, then tells Poweramp to play it.
- **Next songs warmed**: when Poweramp opens a song from Up Next, the next two are resolved with ONE yt-dlp
  start (Python start-up is a big part of the wait). Adding to Up Next also prefetches.
- **Cached**: metadata, lyrics and cover (a few KB per song, never audio) are cached; replays are instant.

## Build

Push this folder to a GitHub repo. The workflow runs the core tests and builds `app-debug.apk`
(Actions > Build debug APK > Artifacts). Or upload a zip and `auto-unzip.yml` unpacks it and starts the
build. Locally: Android Studio, JDK 17. Default ABI is arm64-v8a (`-Pabis=arm64-v8a,armeabi-v7a`).

Run `bash tests/run_core.sh` any time (needs ffmpeg + ffprobe) and `python3 tests/kcheck.py app/src/main/java/com/relay/pacompanion`.

## Status: written but not yet compiled on Android

The Java core and the MP4 tagger are tested here. The Kotlin/Android layer was written without an Android
toolchain, so expect a compile error or two and test on a real device. First things to check:

- **Poweramp build 862+** is required for track providers.
- **Tap-to-play** sends `OPEN_TO_PLAY` with a document URI. Poweramp documents content URIs there; if your
  build refuses it, use Up Next + Sync.
- **Sync** broadcasts `com.maxmpz.audioplayer.ACTION_SCAN_DIRS` (name taken from a Poweramp forum post). If it
  does nothing, use Rescan inside Poweramp.
- **Lyrics in library mode**: the provider answers any projection column whose name contains "lyric", because
  Poweramp's exact column constant couldn't be read offline. Tap-to-play lyrics don't depend on this (they are in the stream).
- **Batch prefetch** uses `YoutubeDLRequest(List<String>)`. If your youtubedl-android version lacks it, swap `resolveBatch` for a loop.
- **Audio format**: asks yt-dlp for m4a (AAC) first. Non-fragmented or webm streams are served untagged.
- YouTube changes often: *Update yt-dlp* on the Setup tab fixes most breakage.

Downloading from YouTube is against its terms of service. Fine for personal use, not for publishing.
