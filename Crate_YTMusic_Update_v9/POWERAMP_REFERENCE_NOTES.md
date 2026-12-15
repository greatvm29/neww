# Poweramp reference research

This project uses Poweramp's public product pages and official user guides to reproduce the user-facing mental model with original code and assets. The installed reference can differ by version, skin and user settings, so the public guides are a behavioural baseline rather than pixel measurements.

## Behaviour captured from the official guides

- **Player screen:** artwork is the main interaction surface. Horizontal swipes change tracks; tapping or swiping down opens the current song in its library category; swiping up opens lyrics; long-press opens contextual actions. The player exposes visualization, sleep timer, repeat, shuffle, five-button transport, waveform seeking, elapsed/duration and audio metadata.
- **Library:** the home page is a category index. Categories drill down into artists/albums/tracks. A mini-player stays available in library views. List options are specific to the current category and include view style, sorting and reverse sorting. Long-press supports track actions and multi-selection.
- **Queue vs playlists:** the queue is a temporary playback interruption and should return to the normal category after it ends; playlists are persistent, ordered collections. Play Next inserts ahead of the rest of the queue; Add to Queue appends.
- **Playback modes:** repeat and shuffle are richer than simple on/off controls. Repeat (off/all/category/track) and shuffle (off/songs/categories/both) are implemented in AudioEngine; the category modes rely on contiguous album/artist runs in the queue.

## Official sources

- Player UI guide: https://forum.powerampapp.com/kb/en_us/guides/the-player-screen-aka-the-player-user-interface-player-ui-r53/
- Library browsing guide: https://forum.powerampapp.com/kb/en_us/guides/using-the-library-to-browse-your-music-collection-r54/
- Queue vs category and playlists: https://forum.powerampapp.com/kb/en_us/guides/what-is-the-difference-between-playing-by-%E2%80%98category%E2%80%99-or-playlists-and-using-the-%E2%80%98queue%E2%80%99-r3/
- Repeat and shuffle guide: https://forum.powerampapp.com/kb/en_us/guides/how-to-use-the-%E2%80%98playrepeat%E2%80%99-and-%E2%80%98shuffle%E2%80%99-modes-in-poweramp-r4/
- Playlist guide: https://forum.powerampapp.com/kb/en_us/guides/creating-and-using-playlists-r47/
- Current feature catalogue: https://powerampapp.com/

## Important distinction

The app is still not a full Poweramp replacement (see IMPLEMENTATION_STATUS.md for the exact gaps). This document records the reference behaviours being implemented; it does not imply that every feature above is complete. The implementation status file is the source of truth for what currently exists and what remains outstanding.
