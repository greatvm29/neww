# Build verification

## Run in the packaging environment (`bash tests/run_all.sh`)
- Kotlin structural checker: **0 errors, 0 warnings** across 36 Kotlin + 11 Java files. **This is not a Kotlin compiler.**
- Java core unit tests: **364 passed, 0 failed** (adds DSP chain, ID3 reader, M3U tests).
- Real-MP3 integration suite: **56 passed, 0 failed** (adds the player-side ID3 reader against ffmpeg- and app-written files).

## NOT verified
- **No Gradle / Android SDK was available**, so the Kotlin/Compose code has never been compiled here. The new Kotlin
  (DspProcessor, DspStore, DspScreen, LyricsPanel, LyricsReader, PlayerPrefs, AudioEngine mode logic, Library changes)
  was reviewed by hand against the Media3/Compose APIs, but a compile error is possible. Treat a green
  local `gradle assembleDebug` build as the first real verification, and expect to fix small compile errors if it fails.
- Nothing has been run on a device: audio output, EQ audibility, category repeat/shuffle behaviour, lyrics scrolling,
  Bluetooth/USB profile switching and the new Settings screens are all untested on hardware.
