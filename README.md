# Relay - a companion app for Poweramp

Search YouTube (yt-dlp) and play the result **in Poweramp**, with Poweramp's own engine, EQ and
output. Streamed songs are never written to storage, yet they arrive with the right artist, album,
genre, cover art and lyrics. A Save button keeps any song as a properly tagged file (Crate's
original download, restored).

## The four screens

| | |
|---|---|
| **Discover** | Before you search: **For you** picks, each with the reason it was chosen ("Because you saved X", "Similar to Y", "Fits 3 songs you like"). Then search YouTube or paste a link. Results upgrade in the background to the accurate artist, title, album and cover. Tap = play in Poweramp (a spinner shows on the art immediately). Arrow = save. Long-press = select several, then Save / Up Next. Format pills choose MP3 192k or M4A original. Recent searches and a result cache make repeats instant. |
| **Collection** | Saved files (play in Poweramp, delete) and Up Next, with a sync-status card: how many songs Poweramp can see and when you last asked it to rescan. |
| **Queue** | Pending, running, failed and finished saves, with the phase of each (downloading, converting, tagging), per-song Cancel and Retry, and Crate's record spinning while a save runs. |
| **Setup** | Poweramp connection, how to add the Relay folder, save format, notification permission, battery settings, yt-dlp update and timing of the last saves. |

A **playback bar** stays above every screen: cover, title, a chip saying "Streaming" or "Saved file", and
Poweramp's previous / play-pause / next. Tap it for **Now Playing**: Crate's turntable (spins while Poweramp plays,
the cover is the record's label, the tonearm follows playback position), details, Save, lyrics. Two columns on wide screens.

## What changed after the first on-device test

- **Wrong song playing during a load**: the old song is now paused the instant you tap, a newer tap cancels an older
  load, and a failure leaves Poweramp paused instead of letting it skip ahead.
- **Slow feedback**: spinner on the tapped row, skeleton rows while searching, "Starting the search engine (first run
  only)" message, haptics, cached and recent searches.
- **Slow downloads**: lookups (artist, cover, lyrics) now run while the audio downloads instead of before it; M4A is fetched
  with 4 parallel range requests; MP3 uses yt-dlp's 10 MB chunking to dodge YouTube throttling; 3 songs at a time; every
  stage is timed (Setup > "where the time went", or logcat tag `RelayTiming`).
- **Notification + background**: foreground service with a live notification ("Saving 2 of 5", song, phase, % bar, Cancel),
  wake lock, notification-permission prompt on the first save, battery-settings shortcut.
- **CD animation**: Crate's `Turntable`, in Now Playing and on the Queue screen.

## Recommendations (on device)

- **What it learns from**: songs you play (+1), queue (+1.5), save (+3), hear to the end (+1), skip in the first quarter (-1.5)
  or mark "Not for me" (-5, and the song never returns). Newer signals count more (half-life 21 days). Cold start: "Learn from my saved files".
- **Where candidates come from**: YouTube's mix for your 3 best seed songs (one per artist), plus top tracks of artists Deezer lists
  as related to your favourites. Everything is looked up with a single yt-dlp start each, then identified (artist, genre) via Deezer/iTunes.
- **How they are ranked** (`core/Recommender.java`, unit-tested): artist and genre affinity, how many of your seeds' mixes contain the
  song, relatedness, a small bonus for new artists; songs you know, saved, queued or rejected are left out; at most 2 per artist and
  genre variety. A little repeatable shuffle keeps the list fresh.
- **Where you see it**: Discover > For you (refreshes quietly 4 s after launch and 45 s after your taste changes; cached), **Start radio**
  on Now Playing (10 similar songs into Up Next), "Add 10 to Up Next", and "Add picks for you" in Collection.
- **Privacy**: history lives only in this app's private storage. Only song/artist names are sent out (Deezer, YouTube) to find similar music.
  Setup shows what it learned, and has Learning on/off and Reset taste.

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
- **Playback position** for the tonearm is read from Poweramp's status broadcast (`pos`, assumed seconds) and estimated between reports; if the arm looks wrong, that extra's name or unit is the thing to check.
- **Recommendations** assume yt-dlp reports each flat entry's `playlist_id` ("RD<videoId>" for mixes, the query text for searches); if it doesn't, mixes still work for a single seed and searches fall back to result order. They also reuse the `YoutubeDLRequest(List<String>)` constructor.
- **Pause on tap** uses Poweramp's PAUSE command (id 2).
- YouTube changes often: *Update yt-dlp* on the Setup tab fixes most breakage.

Downloading from YouTube is against its terms of service. Fine for personal use, not for publishing.

## Not built yet

- A search path without Python (NewPipeExtractor) for sub-second results. It would replace yt-dlp for search and
  stream URLs, with yt-dlp kept as the fallback.
