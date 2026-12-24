# TODO

## Current Foundation

- [x] Create VS Code friendly Android/Kotlin project skeleton.
- [x] Add Clean Architecture package layout.
- [x] Add initial Compose home screen with visible search, filters, and sorting controls.
- [x] Add Room metadata schema foundation.
- [x] Add initial domain use case test.
- [x] Support clone-local Git configuration for local signing and environment-backed tagged-CI release bundles.
- [x] Add a manual minor/major GitHub release workflow that commits app versions, builds a signed APK, and publishes a version tag with a Release asset.
- [x] Generate a versioned minor/major changelog section from included commits during each manual release.
- [x] Add What's new and GitHub update/install actions in About, with Markdown notes and system installation permission handling.
- [ ] Validate an end-to-end signed GitHub APK update on a device, including denied/granted install permission and installer cancellation.

## Persistent diagnostics

- [x] Add opt-in, app-private diagnostic logging with a bounded UTF-8 journal.
- [x] Initialize crash capture at process startup so playback-service-only process starts are covered.
- [x] Keep ordinary journal writes off the playback and UI threads.
- [x] Serialize enable/disable, writes, and deletion; invalidate queued writes when deleting.
- [x] Record bounded exception summaries with URI and absolute-path redaction alongside crash stack frames.
- [x] Expose open/delete actions through Settings callbacks, with live status refresh and visible operation errors.
- [x] Add compact, expanded, dark, and large-text Settings previews.
- [ ] Validate diagnostics logging, crash capture, FileProvider opening, and deletion on a physical Android device.
- [x] Add automated tests for URI and absolute-path redaction.
- [ ] Add automated tests for byte-limit rollover and concurrent disable/delete.

## Repository audit fixes

- [x] Batch large playlist/queue SQL lookups and stream full-library exports independently of Paging.
- [x] Serialize playlist mutations, preserve startup edits, and make Room renames transactional.
- [x] Preserve distinct SAF files and avoid deletion after incomplete provider enumeration.
- [x] Correct player lifecycle ownership, audio focus/noisy handling, service-owned history, and live-queue metadata hydration.
- [x] Recover document failures and preserve export/editor selection across rotation.
- [x] Cache source refreshes, skip unchanged row writes, and remove disk enumeration from the ViewModel constructor.
- [x] Separate playback-position emissions and bound artwork scheduling for visible items.
- [x] Separate GitHub/Play distribution capabilities and harden signing/network/release integrity.
- [x] Add real persistence/lifecycle regressions and isolated Android startup/scroll benchmarks.
- [x] Run all ten database and SAF-provider instrumentation tests on an isolated Android 15 emulator.
- [x] Exercise all five startup/scroll benchmark scenarios on the emulator and retain JSON/Perfetto output.
- [ ] Run instrumentation and benchmark scenarios on connected Android hardware; record startup/frame timings.

## Next Feature Slice

- [x] Add MediaStore scanner using `MediaStore.DATE_ADDED` for newest-added ordering.
- [x] Add runtime audio permission flow for Android 13+ and legacy storage read permission.
- [x] Persist scanned songs into Room.
- [x] Replace `InMemoryMusicRepository` with a Room-backed repository.
- [x] Add repository tests for sorting and duplicate hiding.

## Backlog

- [x] Storage Access Framework folder sources.
- [x] Duplicate detection across MediaStore and user folders.
- [x] Instant metadata search.
- [x] Media3 playback service and queue.
- [x] Playlists with M3U import/export.
- [x] Favourites screen foundation.
- [x] Artwork disk cache.
- [x] Artwork lookup pipeline foundation.
- [x] Bluetooth car device detection foundation.
- [x] Adaptive layouts for tablets and foldables.
- [x] Settings import/export and licenses foundation.
- [x] Keep display on, when charging or connected to car via bluetooth. Make this always-on configurable and persist the setting

## Follow-up Backlog

- [x] Persist and toggle favourites from the song list.
- [x] Connect song taps to the Media3 playback service.
- [x] Complete playlist management: open/play playlists, rename, duplicate, remove entries, reorder entries, and export an individual playlist.
	- [x] Append HTTP(S) radio-stream or remote-M3U URLs from the playlist editor.
	- [x] Play HTTP(S) playlist entries through the existing Media3 queue without indexing them in the local library.
- [x] Add album-art extraction, disk cache pruning, and UI image loading.
- [x] Complete Car Mode: observe A2DP connection changes, allow marking devices as cars, and apply driving-safe 80-96dp touch targets and simplified controls.
	- [x] Persist an explicit user-controlled Car Mode override in Settings.
	- [x] Observe A2DP connection changes while Bluetooth access is available.
	- [x] Preserve the compact-player full-width transport layout with 80 dp Car Mode targets and additional spacing.
- [x] Complete Now Playing: shuffle, repeat, swipe navigation, a system equalizer entry point, elapsed/remaining time, favourites, and queue contents.
	- [x] Show the active playback playlist below the controls and position it at the current song whenever Now Playing becomes visible.
	- [x] Change Android media-stream volume with vertical artwork dragging and show a read-only volume indicator.
	- [ ] While casting, adopt the receiver's master volume, route vertical artwork volume gestures to the Cast device, and keep the indicator synchronized with external receiver-volume changes.
- [x] The selection of the screen must be at the bottom (Home/Now Playing/Playlists/Favourites/Settings)
- [x] The default setting for the theme must be "Follow System", other options are Dark, Light
- [x] The navigation is very slow. The enumeration of media files seems to be done on any UI input
- [x] Keep Now Playing progress and selected song synchronized with Media3 playback state and external media controls.
- [x] Favourite songs must be persisted and retained across library refreshes/app restarts.
- [x] Playlist screen must allow deleting playlists
- [x] Now Playing must allow adding to a new/existing playlist
- [x] Queueing of items must update both the persistent Queue playlist and active Media3 playback queue; Queue cannot be deleted, can be cleared, and is always listed first.
- [x] Append single-song queue actions without interrupting or re-preparing the currently playing item.
- [x] Preserve the active queue when selecting a Home song, append it only when absent, start it, and scroll its Now Playing entry into view.
- [x] Restore the persisted Queue and last selected song at startup, opening Now Playing only when the queue contains playable items.
- [x] Playlists must be persisted and loaded after app restart.
- [x] Media list items must have a long press menu with the options to queue, add to a new/existing playlist
- [x] Creating a playlist should just show a modal dialog with a generic TextInput field and Cancel/Create buttons
- [x] The bottom nav buttons must have a larger icon, no text (home, now playing, playlists, favourites, settings)
- [x] The media list filters and search bar should only be visible on the home screen, not on the other screens.
- [x] Complete offline artwork source priority: embedded artwork, folder.jpg, cover.jpg, then cached artwork.
- [x] Add an optional external artwork lookup from a free media/artist artwork provider. Request it only after all offline artwork sources fail, persist successful downloads, and avoid repeated downloads after app restart.
- [x] Add a default-enabled Settings switch to opt out of external artwork downloading. This exception applies only to artwork metadata; local audio files remain the sole library and playback source, with no streaming or cloud music library support.
- [x] Resolve embedded and folder artwork before background online artwork lookups, and limit initial remote fetches to keep the library responsive.
- [x] Show a compact playback bar with artwork, track information, transport controls, and seekable progress outside the active Now Playing screen.
- [x] Harden scanning, playlist persistence, artwork I/O, playback state, release packaging, and app-data privacy after the production optimization audit.
- [x] Migrate legacy SharedPreferences playlists into per-playlist Room rows without losing installed-user data.

## Remaining Prompt Requirements

- [x] Implement Google Cast handoff for online HTTP(S) streams; physical receiver validation remains below.
	- [x] Keep local playback available during unconfirmed Cast connection attempts; release tentative Cast ownership when connection or initialization fails before receiver handoff.
	- [x] Add regression coverage for failed connection fallback and confirmed receiver ownership remaining fail-closed.
	- [x] Configure the Default Media Receiver and show the standard Cast chooser only for eligible Now Playing streams.
	- [ ] Validate Citation Oasis discovery and receiver-side playback with a known HTTPS MP3 and a saved app stream.
	- [x] Add remote stream state, URI load orchestration, acknowledged stop of both main engines after receiver playback/adoption, and remote play/pause controls.
	- [x] Make the standard Cast dialog stop receiver playback, bound startup retries, and display connection status/errors.
	- [x] Add fake-connection JVM coverage for startup, retry, stop/disconnect cancellation, and stale callbacks.
	- [x] Retain shared Cast observation beyond UI/service leases and reconcile a durable unresolved-session marker after process restart.
	- [x] Keep preview/local-start suppression through receiver buffering, errors, delayed stopping, and stale handoff acknowledgements.
	- [ ] On Citation Oasis, verify repeated first-selection starts, Stop casting silencing the speaker, rotation, background/reconnect, and stop during connection; record any remaining `LocalMusicCast` log codes.
	- [ ] Add a dedicated remote stop/disconnect action and remote-owned control states to Now Playing.
	- [x] Add focused ownership-gate, lifetime, reconciliation, and handoff state tests.
	- [ ] Add dedicated Now Playing Cast UI coverage on a receiver-capable device.

- [x] Implement configurable crossfade for automatic transitions between local queue songs.
	- [x] Use two coordinated Media3 engines behind one logical Player to preload and overlap decoded audio with complementary gains.
	- [x] Keep manual song selection, Previous, Next, seeking, and queue-item selection on the normal non-crossfading path.
	- [x] Add a persisted Settings switch, initially disabled, and include it in settings import/export.
	- [x] Add a Settings slider from 0 to 30 seconds, enabled while crossfade is on; remember 5 seconds by default.
	- [x] Bound overlap for short tracks and bypass unknown-duration media, streams, self-repeat, and unavailable or failed successors.
	- [x] Coordinate one MediaSession, stable queue identities, shuffle/repeat, history, per-engine visualizer processing, and service-owned audio focus.
	- [x] Move separate radio preview into the service and require a completed stop/release barrier for both main engines before preview starts.
	- [x] Add unit and real-player tests for timing, 30-second overlap, three-song engine reuse, pause/resume, ownership transfer, and background MediaController resume.
- [ ] Complete crossfade release and device validation.
	- [x] Pass the API 35 instrumentation suite, including stale-command acknowledgement and release-failure regressions (29 tests).
	- [x] Validate signed GitHub release APK and Play release AAB packaging, release lint, and the shared production signing certificate.
	- [ ] Run playback, preview-stop, focus, and background scenarios on API 26.
	- [ ] Verify speaker/headset/Bluetooth acoustic quality, clicks/dropouts, formats, and system audio-effect/offload compatibility on physical hardware.
	- [ ] Run the Citation Oasis start/stop/reconnect matrix with crossfade enabled and disabled.
	- [ ] Measure feature-off startup and overlap CPU, allocations, and battery use against the baseline.

- [ ] Verify all required local formats on device and document Media3 fallback behavior: MP3, AAC, M4A, FLAC, WAV, AIFF, OGG, and Opus.
- [x] Complete Home filters: Artists, Albums, Genres, and Folders provide local drill-down browsing.
- [x] Expand the song metadata model and instant search to include album artist, genre, composer, year, comments, description, and playlist names.
- [x] Complete Settings: artwork cache controls, default filter/sort, Car Mode and Bluetooth preferences, About/version, and licenses UI.
	- [x] Manage selected local folders from Settings, including removal and persisted URI permission release.
	- [x] Show the artwork cache size and clear cached artwork from Settings.
	- [x] Persist configurable default library filter and sort selections.
	- [x] Show the application version and open-source license notices in Settings.
	- [x] Persist a manual Car Mode override alongside Bluetooth detection.
	- [x] Update Car Mode when A2DP device connections change.
	- [x] Keep Now Playing transport and seek controls accessible in short phone-landscape content using a two-pane layout and scrollable controls pane.
- [x] Prepare integration boundaries for notification controls, lock-screen controls, home-screen widgets, and Android Auto without implementing the surfaces yet.
- [ ] Validate performance with a 50,000+ song library: pagination or bounded loading, indexed filtering/sorting, bounded artwork work, and measurable UI responsiveness.
	- [x] Add indexed scan-generation reconciliation, one-pass facet counts, bounded artwork/document I/O, and release-only slider seeking.
	- [x] Add a reproducible 50,000-song projection responsiveness benchmark and document the device-validation protocol.
	- [x] Replace accumulated SQL result windows with a bounded Paging 3-backed list so scrolling cannot retain the complete library in ViewModel/UI state.
	- [x] Query artist, album, genre, and folder facet counts in Room so drill-down counts represent the complete filtered library rather than a loaded page.
	- [x] Verify supported Room filter/sort query plans against the 50,000-song dataset and add any missing composite indexes, including genre, folder, and name order paths.
	- [ ] Capture target-device frame timings for search, filters, sorting, browse facets, and long-list scrolling with 50,000 scanned tracks; record the measured result and responsiveness threshold.
- [x] Group the Home ViewModel and factory dependencies into typed feature-owned bundles once their ownership boundaries are stable; keep explicit composition and directional dependencies without a service locator.
- [x] Separate high-frequency playback position from structural library/queue/artwork state, and extract feature-owned persistence/artwork coordinators and typed dependencies.
- [x] Continue the class/function-size, KDoc coverage, duplicate UI-flow, and Mermaid documentation review. The home shell now delegates library, playlist, settings, Now Playing, shared song-list, artwork/visualizer, and mini-player UI to focused Compose files.
- [x] Select and integrate MusicBrainz and Cover Art Archive with rate-limit handling, attribution, privacy disclosure, error handling, and cache behavior. It must never supply audio playback or a cloud music library.
- [x] Add bounded automatic reconnection for transient HTTP(S) live-stream read failures while preserving terminal playback errors after retries are exhausted.
- [x] Add playlist-scoped Radio Browser actions and separate foreground station preview that waits for both main engines to stop/release.
