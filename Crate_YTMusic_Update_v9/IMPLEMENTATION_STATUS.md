# Implementation status — Crate Android

Crate is a Poweramp-style local music player **plus** the YouTube-playlist-to-MP3 converter, in one app.
This file is the source of truth for what exists. Nothing listed as done is a menu stub; anything
not done is listed as not done. **No Android build or on-device test has been run yet** (see BUILD_VERIFICATION.md).

## Done (code present; pure-Java parts are unit-tested, UI parts are unverified on a device)

### Audio processing (new in this update — the biggest gap before)
- Own DSP chain (`core/DspChain.java`, run by `DspProcessor.kt` inside ExoPlayer's audio pipeline, so it works on every device and does not depend on Android's Equalizer effect):
  preamp, **graphic EQ (5 / 10 / 15 bands)**, **parametric EQ (up to 16 bands: frequency, gain, Q, per-band enable)**, bass and treble shelves, **stereo balance**, **peak limiter with adjustable ceiling**.
  Unit tests measure real gains on generated sine waves (e.g. +6 dB band → +6 dB at its centre, neighbours untouched; limiter never exceeds its ceiling).
- EQ screen: tabs for Graphic / Parametric / Tone / Limiter / Device / Output, 11 presets, live response curve computed from the same filters the audio uses.
- **Per-output profiles**: speaker, wired headset, Bluetooth and USB each keep their own settings; the active output is detected from Android's audio route.
- Android device effects (bass boost, stereo widening, loudness gain) kept as a separate "Device" tab and shown as "not supported" where the device lacks them.

### Player
- Now Playing: artwork gestures (swipe L/R = prev/next, tap or swipe down = library, swipe up = lyrics, long-press = menu), 5-button transport incl. previous/next category, seek bar, rating, sleep timer, spectrum, queue with drag-reorder, three layouts, dynamic background, keep-screen-on option.
- **Lyrics (new)**: reads the lyrics the converter embeds (USLT, timed or plain) straight from the file. Timed lyrics follow playback, auto-scroll, and tap-to-seek. `core/Id3Reader.java` is tested against files written by this app and by ffmpeg (ID3v2.3 and v2.4).
- **Track info (new)**: real format, sample rate, channels, bit rate and file size read from the file itself.
- **Repeat modes (new)**: off / all / **category (album/artist run)** / track. **Shuffle modes (new)**: off / songs / **categories (track order kept)** / songs + categories; turning category shuffle off restores the original order. Both persist.
- Playback settings applied live to the player: speed (0.5–2×), skip silence, pause on headphone disconnect.
- Background playback, notification/lock-screen controls (Media3 session).

### Library
- 14 categories (songs, albums, artists, album artists, genres, composers, years, folders, recently added/played, most played, queue, playlists, Crate), detail pages, per-category search, persisted sort + reverse per category.
- **11 sort orders** (name, artist, album, album artist, genre, year, file name, date added, last played, duration, play count) and **3 view styles** (list, compact, grid; saved).
- **M3U/M3U8 import and export (new)**: import matches by file name then artist/title; export writes extended M3U8 (`core/M3u.java`, unit-tested).
- Playlists: create / rename / delete / reorder / add / remove. Queue: play next, add, reorder, remove, clear.
- Hide-short-tracks filter.

### Converter integration
- The converter is reachable from Menu, and when a run finishes the receipt offers **PLAY IN CRATE**, which queues exactly the songs just pressed. New files are rescanned automatically and lyrics cache is refreshed.

### Settings (now a real hierarchy, every switch is read by code)
Interface · Playback · Library · Audio (→ Equalizer) · About (plain statement of what is and isn't supported).

## Not done (do not assume these work)
- **Waveform seek bar** (a normal seek slider is used).
- Poweramp's full 20 categories / 22 sort orders / 10 view styles — this app has 14 / 11 / 3.
- Queue-returns-to-category behaviour; SAF folder-tree browsing (folders come from MediaStore paths).
- Multi-select, automatic playlists, tag editing, artwork editing, cue sheets.
- ReplayGain, crossfade, gapless guarantees, exclusive/bit-perfect USB, DSD, accurate output-chain diagnostics.
- Skins/fonts engine, gesture remapping, home-screen widgets, Android Auto.
- Per-output profiles are only exercised through Android's route reporting; Bluetooth/USB/headset switching is untested on hardware.
- Screenshot-level visual parity with Poweramp. The layout follows its interaction model with original styling and assets.

## Known limits of the new DSP
- Processes 16-bit PCM (the service requests it). Other formats pass through unprocessed rather than failing.
- Graphic EQ bands are cascaded filters, so adjacent bands overlap slightly; a flat +4 dB on every band measures about +4 to +5 dB in the unit test.
- Changing a setting rebuilds filters, which can cause a faint click while dragging a slider.
