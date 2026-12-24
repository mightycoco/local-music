# Changelog

## 0.12.0 (minor release)

- Fix local playback after stopping Cast \(\#13\) (5032609)
- Synchronize Now Playing volume with Cast receiver \(\#16\) (99bbc1f)
- Bump gradle/actions/setup\-gradle from 4\.4\.3 to 6\.5\.0 \(\#15\) (fb680cc)

## 0.11.0 (minor release)

- Prevent Media3 crash from stale loading state \(\#14\) (49d550c)

## 0.10.0 (minor release)

- Harden Cast handoff crash recovery (8345857)

## 0.9.0 (minor release)

- Add opt\-in persistent diagnostics and crash logs \(\#11\) (c45c7cd)

## Unreleased

- Synchronize Now Playing volume gestures and the volume indicator with Google Cast receiver master volume, including initial volume adoption and external receiver changes.
- Fix Cast stop handling so only the matching receiver session is released, including stop callbacks delivered before initialization or after an errored session-end callback.
- Harden Google Cast handoff recovery by releasing local engines only after receiver readiness and containing failed stop/focus-cleanup operations.
- Add bounded exception details to opt-in diagnostics with URI and absolute filesystem path redaction.
- Fix duplicate FileProvider registration and initialize diagnostics before Activity or playback Service startup.

## 0.8.0 (minor release)

- fix: release local playback after failed Cast connection attempts (d49c0bf)
- fix: keep local play available while Cast handoff is unconfirmed (96ec9b0)
- test: cover local fallback when Cast connection is unavailable (e7d5121)
- docs: define local playback as primary and Cast as optional (7b073f9)
- docs: record local\-first Cast fallback requirements (089875e)
- docs: note local playback fallback fix (96440b6)
- docs: correct line breaks in playback requirements (11e138f)
- docs: correct line breaks in playback requirements (6691c58)
- docs: fix escaped newlines in playback notes (d0ac194)
- docs: fix escaped newlines in playback notes (50c1a8b)
- Bump actions/upload\-artifact from 4\.6\.2 to 7\.0\.2 \(\#2\) (4d15b34)
- Bump actions/download\-artifact from 4\.3\.0 to 8\.0\.2 \(\#4\) (027f57d)
- Bump actions/checkout from 4\.4\.0 to 7\.0\.1 \(\#10\) (4da612d)

## 0.7.0 (minor release)

- refactor: simplify library models and dependency wiring (f3db3c1)
- feat: add configurable crossfade with preview and Cast isolation (df8f2db)
- fix: use auto\-mirrored icons in Now Playing (ffb8144)
- Release 0\.5\.0 (5e27d1f)
- Merge branch 'main' of https://github\.com/mightycoco/local\-music (97ee4da)
- fix: make playback navigation respect the current view (3f177f5)
- feat: redesign app with Material 3 Expressive and adaptive layouts (1b64e00)
- Release 0\.6\.0 (131104a)
- Merge branch 'main' of https://github\.com/mightycoco/local\-music (bdf4b11)

## 0.6.0 (minor release)

- refactor: simplify library models and dependency wiring (f3db3c1)
- feat: add configurable crossfade with preview and Cast isolation (df8f2db)
- fix: use auto\-mirrored icons in Now Playing (ffb8144)
- Release 0\.5\.0 (5e27d1f)
- Merge branch 'main' of https://github\.com/mightycoco/local\-music (97ee4da)
- fix: make playback navigation respect the current view (3f177f5)

## 0.5.0 (minor release)

- refactor: simplify library models and dependency wiring (f3db3c1)
- feat: add configurable crossfade with preview and Cast isolation (df8f2db)

## 0.4.0 (minor release)

- fix: unify signing for local and GitHub APKs (206a3dd)
- fix: prevent library browsing crashes during filter changes (c42cc6d)

## 0.3.0 (minor release)

- Update Android build tooling and target API 36 (60fa53e)
- Add local release signing scripts and CI bundle build (77eb466)
- Fix silent Radio Browser previews with audio focus (2f73ece)
- Fix playlist editor artwork for off\-page songs (5486a47)
- Fix VS Code release tasks to use signing wrapper (47472b9)
- Fix Cast receiver shutdown and improve startup reliability \- Stop receiver playback when ending a Cast session \- Add bounded startup retries and media\-channel readiness handling \- Ignore stale callbacks and cancel pending work on disconnect \- Show Cast status and errors; retain remote controls during buffering \- Avoid duplicate controllers after activity recreation \- Add regression tests and update documentation (1a5d69b)
- Add manual GitHub release workflow for signed Android APKs \- Support minor and major version increments from current main \- Commit app version changes and build a signed APK \- Push version commit and tag atomically after successful validation \- Publish the APK as a GitHub Release asset \- Add retry safeguards, version\-helper tests, and release documentation \- Fix tag\-triggered CI to build both APK and AAB artifacts (dd6c30d)
- Release workflow updates changelog (9ddf6c0)
- feat: add release notes and GitHub updates to About (a256516)
- fix: improve startup performance, stability, and release security (051b21f)
- Release 0\.2\.0 (b2d5ef3)
- Merge branch 'main' of https://github\.com/mightycoco/local\-music (2bb5274)
- Fix missing checksums (549bc17)

## 0.2.0 (minor release)

- Update Android build tooling and target API 36 (60fa53e)
- Add local release signing scripts and CI bundle build (77eb466)
- Fix silent Radio Browser previews with audio focus (2f73ece)
- Fix playlist editor artwork for off\-page songs (5486a47)
- Fix VS Code release tasks to use signing wrapper (47472b9)
- Fix Cast receiver shutdown and improve startup reliability \- Stop receiver playback when ending a Cast session \- Add bounded startup retries and media\-channel readiness handling \- Ignore stale callbacks and cancel pending work on disconnect \- Show Cast status and errors; retain remote controls during buffering \- Avoid duplicate controllers after activity recreation \- Add regression tests and update documentation (1a5d69b)
- Add manual GitHub release workflow for signed Android APKs \- Support minor and major version increments from current main \- Commit app version changes and build a signed APK \- Push version commit and tag atomically after successful validation \- Publish the APK as a GitHub Release asset \- Add retry safeguards, version\-helper tests, and release documentation \- Fix tag\-triggered CI to build both APK and AAB artifacts (dd6c30d)
- Release workflow updates changelog (9ddf6c0)
- feat: add release notes and GitHub updates to About (a256516)

## 0.1.0 - Unreleased
- Fixed local playback being blocked by failed or unavailable Cast connection attempts; Cast remains an optional handoff and confirmed receiver ownership still requires explicit termination.

- Hardened startup and lifecycle ownership with a process-scoped database, lazy preview player, asynchronous Cast initialization, and cached library refreshes.
- Fixed large-queue SQL limits, incomplete library exports, playlist save/delete/rename races, SAF duplicate detection, document error handling, playback history, audio focus, and headphone-disconnection behavior.
- Separated playback position updates from structural UI projections, bounded visible artwork work, sized unloaded Paging rows to preserve list geometry, and preserved document/editor state across rotation.
- Separated GitHub APK updates from Play builds, removed plaintext-password use from signing scripts, pinned release actions and Gradle distribution integrity, and bounded network operations.
- Added production persistence/lifecycle regressions and an isolated Android startup/scroll benchmark module.
- Added About actions for offline Markdown release notes and GitHub release checks, with verified APK downloads, installation-permission handling, and Android installer confirmation.
- Extended the manual release workflow to prepend a minor/major changelog section listing the included commits and commit it with the app version update.
- Added a manual GitHub release workflow with minor/major version selection, committed Android version updates, signed APK artifacts, atomic version tagging, and GitHub Release publication.
- Fixed tag-triggered CI to build the AAB it uploads alongside the signed APK.
- Added clone-local release signing setup through `npm run configure:signing`, while preserving environment-backed signing for tagged CI releases.
- Fixed the VS Code release APK and AAB tasks to load clone-local signing credentials through the release-build wrapper.
- Updated the app to compile and target Android API 36, with a new Play Store version code.
- Slimmed Android CI by cancelling superseded runs, avoiding duplicate branch and pull-request builds, building only consumed artifacts, and skipping recompression of APK/AAB uploads.
- Removed redundant unsigned CI artifact uploads that failed when trusted builds produced signed release outputs.
- Fixed single-song Add to queue actions interrupting active playback by appending to Media3 instead of rebuilding and preparing the full queue.
- Home song selection now preserves the Now Playing queue, appends a missing song or selects its existing entry, starts it, and keeps Media3 current-item and queue state synchronized.
- Fixed CI packaging so trusted builds publish the release-signed APK instead of an ephemeral debug-signed APK, and removed the duplicate debug-only workflow.
- Added the first Google Cast discovery slice for eligible online streams using the Default Media Receiver and standard Cast chooser.
- Added Cast receiver URI loading with request-matched playback state, confirmed-playing local pause, and remote play/pause control orchestration.
- Moved the eligible-stream Cast chooser into the Now Playing artwork action row between Favourite and More.
- Fixed Cast route-button startup and chooser crashes by using an opaque AppCompat host theme and a FragmentActivity host.
- Fixed the standard Cast dialog's Stop casting action to terminate receiver playback instead of only disconnecting the phone.
- Added bounded Cast startup recovery, receiver status refresh, visible connection errors, and regression coverage for delayed and stale callbacks; retained remote controls through rebuffering and avoided duplicate Cast controllers after activity recreation.
- Restored the persisted Queue and its last selected song on app launch, opening Now Playing when playable queue items remain and Home otherwise.
- Reconciled playlist enqueue operations against the complete active queue, persisted Home playback queues, and recovered Media3 controller connections after failures or disconnections.
- Replaced full-library Room observation and ViewModel projection with Paging 3-backed SQL filtering, a 500-song cache cap, complete Room facet aggregation, targeted playlist lookups, and composite library indexes.
- Added a 50,000-row Room query-plan instrumentation test and aligned sortable text columns and indexes with case-insensitive production ordering.
- Added vertical Now Playing artwork gestures for Android media-stream volume with a synchronized read-only volume indicator.
- Fixed Now Playing so HTTP(S) radio artwork can be switched to and from the visualizer like local cover artwork.
- Added a persisted, default-enabled Settings option that keeps the display awake while charging or connected to detected Bluetooth car audio.
- Added Radio Browser station search from the playlist editor with favicon-backed result rows.
- Added a playlist-list play action that appends new playable entries to the active Queue.
- Added playlist-scoped Radio Browser actions and a separate, replaceable station preview player with an in-search stop control.
- Fixed Radio Browser previews remaining silent by giving the dedicated preview player media audio-focus handling.
- Fixed playlist editor artwork resolution so entries are no longer limited to songs in the current paged library window.
- Persisted Radio Browser favicons with stream songs and display them in playlist rows, the compact player, and Now Playing.
- Allowed supported HTTP radio streams and surfaced Media3 playback failures in the app UI.
- Retried transient HTTP(S) radio stream read failures with bounded Media3 backoff before surfacing a playback error.
- Expanded indexed song metadata and instant search to include album artist, genre, composer, year, comments, description, and playlist membership names.
- Hardened library scans against partial-result deletion and replaced large ID reconciliation with indexed scan generations.
- Moved playlists to per-playlist Room rows, added legacy SharedPreferences migration, and bounded M3U document I/O.
- Bounded artwork ingestion and downloads, sampled bitmap decoding, synchronized cache writes, and collision-resistant cache keys.
- Reduced playback and UI churn with direct Media3 navigation, lifecycle-aware state collection, one-pass facet counts, and seek-on-release sliders.
- Restored horizontal swipe navigation across primary views with direction and distance thresholds while yielding gestures consumed by sliders and other child controls.
- Disabled app-data backup, isolated debug signing from release credentials, secured SVG XML parsing, and enabled R8 for release builds.
- Gave Car Mode a dedicated compact-player layout with 80 dp full-width transport controls, larger artwork and metadata, and progress-bar clearance without showing a persistent heading.
- Hid the system status bar while the compact player is visible and restored it when leaving the compact-player layout.
- Preserved the complete Now Playing playlist order, removed duplicate queue items, and scrolled the current song into view when entering the screen.
- Made Now Playing queue items selectable and added favourite toggles to their rows.
- Starting a song from Favourites now replaces the active and persisted Queue playlist with all starred songs.
- Added an overlaid favourite toggle to the bottom-right of the Now Playing cover artwork.
- Moved folder selection and global M3U actions to their respective Home, Settings, and Playlists screens.
- Added a persisted Settings preference to show the Now Playing visualizer instead of available cover artwork.
- Tuned visualizer response to suppress low-level bars while retaining full-height peaks.
- Added directional cover-art transitions and cover-only swipe transport controls to Now Playing.
- Made the compact mini-player progress control seekable and added bottom spacing for its slider thumb.
- Split the home Compose UI into focused files, moving library, playlist editing, settings, Now Playing, reusable song-list controls, artwork/visualizer rendering, and the compact mini-player out of the navigation shell without changing behavior.
- Added Settings management for selected local folders, including persistent source removal, library refresh, and SAF read-permission release.
- Added Settings artwork-cache size reporting and clearing, including thumbnail URI invalidation after a clear.
- Added persisted Settings defaults for the initial library filter and sort order.
- Added a Settings About section with the generated app version and scrollable open-source license notices.
- Added a persisted Settings switch for manually enabling Car Mode alongside Bluetooth car-audio detection.
- Added lifecycle-bound A2DP connection observation to refresh Car Mode as Bluetooth audio devices connect or disconnect.
- Added persistent marking for connected A2DP car devices and 80 dp MiniPlayer transport targets while preserving the full-width Car Mode controls layout.
- Added a generated adaptive launcher icon, converted from the committed SVG source during Android builds.
- Removed the generated dark teal launcher-icon background so the source artwork retains its transparent background.
- Created the initial Android Kotlin project scaffold.
- Added Gradle Kotlin DSL configuration for Compose, Media3, Room, Coroutines, and tests.
- Added Clean Architecture domain models, repository boundary, and first use case.
- Added initial Compose home screen with always-visible search, filters, and sort controls.
- Added Room song metadata schema foundation.
- Added project architecture, backlog, and build documentation.
- Added MediaStore scanning behind the repository boundary.
- Added runtime audio permission flow for indexing local songs.
- Added Room-backed library refresh with duplicate hiding.
- Added duplicate sorting and de-duplication tests.
- Added Storage Access Framework folder source persistence and recursive folder scanning.
- Added composite MediaStore plus SAF scanning with cross-source duplicate hiding.
- Added instant metadata search, filtering, sorting, and a favourites panel foundation.
- Added Media3 playback service registration and queue item mapping.
- Added M3U playlist import/export codec with tests.
- Added artwork lookup, Bluetooth car-device detection, adaptive layout, settings backup, and license foundations.
- Added persistent favourite toggles from song rows.
- Connected song taps to the Media3 playback service.
- Added SAF playlist import/export picker workflows.
- Added embedded album-art extraction, disk cache pruning, and song-list thumbnails.
- Added Bluetooth runtime permission handling and automatic Car Mode state detection.
- Added bottom navigation for Home, Now Playing, Playlists, Favourites, and Settings.
- Added Now Playing controls backed by Media3 playback commands for play, pause, next, previous, and seek.
- Added Follow System, Dark, and Light theme modes with Follow System as the default.
- Limited automatic library enumeration to the initial ViewModel refresh to keep navigation responsive.
- Synced Now Playing progress and selected song state from Media3 playback updates, including external media controls.
- Updated bottom navigation to use larger icon-only destinations.
- Scoped library search, filters, and import/export actions to the Home screen.
- Persisted imported playlists locally and added delete actions on the Playlists screen.
- Fixed favourite retention during library refresh and made playlist writes durable before returning.
- Added a playlist creation dialog and Now Playing actions to add the current song to new or existing playlists.
- Added a protected Queue playlist that is always listed first, persists its contents, and updates the active Media3 queue from Now Playing and long-press library actions.
- Added long-press media actions for queueing or adding a song to a new or existing playlist.
- Added locally embedded artwork as a subtle backdrop on Now Playing while preserving the local-files-only playback boundary.
- Added GitHub Actions support for test, debug APK, and secret-backed signed release APK/AAB builds.
- Added playlist rename and duplication actions while preserving Queue playlist protections.
- Added individual playlist M3U export from the Playlists screen.
- Added playback of saved playlists in playlist order, including transient HTTP(S) radio and remote-M3U entries without adding them to the local library.
- Persisted Media3 in-stream title and artist metadata for playing HTTP(S) playlist entries back to their local M3U playlist records.
- Added playlist entry browsing, removal, and reordering from the Playlists screen.
- Added playlist-entry favourite controls and a long-press Remove from Playlist action.
- Added playlist-editor playback that replaces the persistent Queue with the selected playlist.
- Added an Add Stream dialog for appending validated HTTP(S) radio or remote-M3U URLs to a playlist.
- Made HTTP(S) radio stations first-class common-library songs, including M3U URL expansion, normal favourites, source-aware scan retention, and Media3 metadata updates through SongDao.
- Added Now Playing elapsed/remaining time and favourite controls.
- Added Never Played and Last 30 Days smart library filters.
- Added a persisted, default-enabled Settings control for optional external artwork downloads.
- Added Home drill-down browsing for artists, albums, and folders.
- Added persisted MediaStore genre metadata and Genre drill-down browsing with a Room migration.
- Added a Now Playing queue dialog backed by the persistent local Queue playlist.
- Added synchronized Media3 shuffle and repeat controls to Now Playing.
- Added cyclic screen navigation with threshold-based horizontal swipes and Back navigation to Home.
- Removed the unsupported system-equalizer entry point, which is unavailable on current Pixel devices.
- Added local-first artwork resolution for embedded, `folder.jpg`, `cover.jpg`, and cached artwork, followed by the optional MusicBrainz and Cover Art Archive lookup.
- Updated trusted CI debug builds to use the configured stable signing key so installable artifacts can update existing app installations.
- Improved artwork loading by publishing embedded and folder artwork before optional online lookups, limiting initial remote fetches, and persisting downloaded artwork across app restarts.
- Replaced the static app bar with a compact player while a track is selected, and hide it during active Now Playing playback.
- Redesigned Now Playing as an artwork-led player with simplified primary transport controls and an overflow sheet for favourite, shuffle, repeat, queue, and playlist actions.
- Added an optional audio-reactive waveform fallback for tracks without album artwork using Media3 PCM processing, without requiring recording permission.
- Kept Now Playing seek and transport controls accessible in short landscape windows with a two-pane layout and scrollable controls pane.
- Added the active Media3 playlist below Now Playing controls and automatically position it at the current song when the screen appears or playback advances.
- Animated the current-song indicator while playback is running, rotating it left every 200 milliseconds and resetting it when paused.
- Collapsed Now Playing artwork to half height during direct portrait playlist scrolling while preserving full artwork for automatic positioning and landscape layouts.
- Kept landscape playback controls visible in a bottom-aligned artwork overlay and grouped player commands behind an explicitly injected immutable `PlaybackActions` capability.
- Replaced high-arity Home destination and shared song-list callback APIs with immutable feature capabilities, and unified portrait and landscape Now Playing inputs behind a focused render model.
