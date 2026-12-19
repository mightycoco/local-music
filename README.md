# Local Music

Local Music is an Android music player focused on local audio playback with optional online radio streams. The project is designed for source-first development in Visual Studio Code using Kotlin, Gradle, Jetpack Compose, AndroidX Media3, Room, Coroutines, Flow, MVVM, and Clean Architecture.

## Current Increment

This repository currently contains a buildable local-playback foundation and selected end-user features. The remaining product requirements are tracked explicitly in `TODO.md`.

- Gradle Kotlin DSL Android app module.
- Compose Material 3 application shell.
- Clean Architecture package layout.
- Domain models for songs, filters, and sort orders.
- Repository boundary that keeps UI isolated from MediaStore.
- Room schema foundation for local song metadata.
- Initial home screen with visible search, filters, and sorting controls.
- MediaStore library scanning with Room-backed persistence.
- Storage Access Framework folder-source scanning with persisted tree URIs.
- Runtime audio permission request for Android 13+ and legacy storage access.
- Duplicate hiding across MediaStore and user-selected folders.
- Instant metadata search, filters, sorting, and adaptive library layout.
- Persistent favourites with song-row toggle controls.
- Media3 playback service, queue mapping, and song-tap playback.
- Optional 0–30 second crossfade between automatic local-song transitions, with one public player and queue.
- Separate foreground radio preview that waits for both main engines to stop before starting.
- Persistent M3U playlist import/export, basic creation/deletion, and Queue persistence with Media3 enqueue support.
- Embedded album-art extraction, disk cache pruning, and song-list thumbnails.
- Bluetooth car-audio detection, runtime Bluetooth permission handling, settings import/export, and license foundations.
- A bottom bar on phones and a navigation rail on wider windows for Home, Now Playing, Playlists, Favourites, and Settings. The mini player sits below the current page.
- Now Playing play, pause, previous, next, seek, playlist, and Queue controls wired through the Media3 playback boundary.
- Google Cast device discovery from Now Playing for eligible HTTP(S) radio streams.
- Saved System, Light, and Dark themes, with optional wallpaper colors on Android 12 and later.
- Unit, repository, playlist persistence, artwork-cache, and settings serialization tests.
- Optional, size-limited on-device diagnostic journal for playback, radio, Cast and fatal crash events. Logs are opt-in, private to app storage, and can be opened in an external text editor or deleted from Settings even when logging is disabled.

## Build From VS Code

Install the Android SDK and JDK 17 before building. In `cmd.exe`, make sure Java is available to Gradle:

```cmd
set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot"
set "ANDROID_HOME=%AppData%\..\Local\Android\SDK"
set "ANDROID_SDK=%AppData%\..\Local\Android\SDK"
set "PATH=%JAVA_HOME%\bin;%PATH%"
```

Run tests:

```cmd
gradlew.bat testGithubDebugUnitTest testPlayDebugUnitTest
```

Create a signed debug APK that can replace an installation from GitHub (uses the existing release keystore):

```cmd
npm run build:debug
```

Use a connected Android device or an SDK-managed emulator to install the APK. Configure signing as described below first; the build prompts for passwords when they are not already in the environment.

Output:

```text
app\build\outputs\apk\github\debug\app-github-debug.apk
```

For a release APK with the same certificate, run `npm run build:apk`. Its output is `app/build/outputs/apk/github/release/app-github-release.apk`.

For development without the release key, run `gradlew.bat assembleGithubDevelopment`. This creates `app/build/outputs/apk/github/development/app-github-development.apk` with the separate application ID `com.localmusic.player.development` and the machine's debug certificate. It installs alongside the main app.

Create a signed Google Play upload bundle using the signing environment or an interactive password prompt:

```cmd
npm run build:aab
```

Output:

```text
app\build\outputs\bundle\playRelease\app-play-release.aab
```

## Release Signing and CI

Local debug and release APKs for the main app use the same existing signing key as GitHub CI and GitHub Releases. The public SHA-256 certificate fingerprint is pinned in `gradle/signing-certificate.sha256`. Gradle checks the selected keystore and alias against this pin before packaging either build type, including direct Gradle builds. Packaging fails if credentials are missing or the certificate differs. Unit tests and compilation do not require the private key.

The app has two distribution flavors. **github** includes the APK updater and its installation permission; **play** opens the Google Play listing and contains no APK-downloading/installation code or FileProvider. Both include offline release notes. Their application ID and version are shared; signing keys determine whether one installed build can update another.

Use the existing private release/upload key outside the repository. For a new checkout, obtain that same keystore from your private backup; generating a replacement key would prevent updates to existing installations. Configure its path and alias:

```cmd
npm run configure:signing -- "%USERPROFILE%\.local-music\release.p12" local-music
```

Configuration saves only the external path and alias in clone-local Git metadata. It never stores a password. Interactive builds prompt without echo; unattended builds must supply `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` in the environment. CI can supply `ANDROID_KEYSTORE_BASE64` instead of the path. Passwords are passed to Gradle through its environment, never process command arguments.

If this clone used the old plaintext-password setup, first move the existing keystore to a private directory outside the checkout, then run `configure:signing` with that path. Successful explicit reconfiguration removes the obsolete `localmusic.signing.password` entry without reading it. Builds no longer read that entry. Existing keys/configuration are not moved or deleted automatically.

Run `npm run build:apk` for the signed GitHub release APK, `npm run build:debug` for the compatible debug APK, or `npm run build:aab` for the signed Play bundle. The legacy `npm run build:aab -- assembleRelease` and `bundleRelease` arguments still map to the GitHub APK and Play bundle tasks. Both flavors' debug/release packaging require the pinned certificate; isolated `development` and `benchmark` builds use the machine's debug certificate and separate application IDs.

GitHub Actions continues to use `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` repository secrets. `ANDROID_KEYSTORE_BASE64` must contain the same existing keystore used locally, with its corresponding alias/passwords. The local and CI build commands use the same npm helper, which decodes CI's keystore into a temporary directory and removes it afterward. Tagged builds fail if signing secrets are incomplete. Trusted non-tag builds produce a signed release APK when secrets are available; pull requests or runs without secrets produce the isolated development APK. Every main-app APK is subject to the same certificate pin; changing a secret to another key fails the build instead of producing an incompatible update.

Keep the keystore and passwords private and backed up; they are required for app updates. The fingerprint file contains only a public certificate hash. Do not change it to bypass a signing error.

Run `node scripts/check-signing-guard.mjs` to check that missing credentials and a different test certificate are rejected. This integration check requires JDK 17 and the Android SDK, creates only a temporary test keystore, and does not use your signing credentials. Both GitHub workflows run it before building artifacts.

An update also requires the same application ID and a suitable `versionCode`: Android normally rejects downgrades, and the in-app updater requires a strictly higher version. Use current `main` when building locally after a GitHub release. Older debug APKs signed with a machine's debug key cannot be updated by the pinned key; export app data before uninstalling such an old debug installation and installing a compatible build. With Google Play App Signing, the APK delivered by Play may use a different certificate from the upload key; cross-channel updates require that Play's app-signing certificate also matches.

## Publish a GitHub Release

Once `.github/workflows/release.yml` and its helper scripts are on `main`, open **Actions → Release Android APK → Run workflow** in GitHub. Select the **main** branch and choose **minor** or **major**. The workflow checks out the current remote `main` when it starts. For the current version `0.1.0`, minor produces `0.2.0` and major produces `1.0.0`; both increment Android's `versionCode` by one and reset the patch number to zero.

The workflow requires the same four repository secrets already used by signed CI builds: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Its jobs request `contents: write` on the automatic `GITHUB_TOKEN` to push the version commit/tag and create the Release. No personal token is needed; repository branch and tag rules must allow this workflow's writes.

The workflow adds a section such as `## 0.2.0 (minor release)` to the top of `CHANGELOG.md`, below its title. It lists commit subjects and short hashes in chronological order since the previous stable `vX.Y.Z` tag on main's first-parent history, or all commits for the first release. Older changelog sections are preserved. The version changes and changelog are committed together before the build, so the tag contains the release's own history.

The workflow runs the release-helper and both distribution variants' Android unit tests, builds a signed GitHub release APK, checks its version metadata, and saves a 30-day Actions artifact. It then atomically pushes the version commit to `main` and creates an annotated `vX.Y.Z` tag. A separate publication job attaches `local-music-vX.Y.Z.apk` to a draft GitHub Release and publishes it as the latest release after upload succeeds. APKs are Release assets associated with a tag; Git tags themselves do not store assets. The release remains available independently of Actions artifact retention. This workflow publishes the APK only; the existing tag-triggered CI still builds APK and AAB when a tag is pushed manually.

If the build fails, no version change or tag is pushed. If `main` changes during the build, the workflow stops instead of publishing an APK from an outdated checkout; start a new run to include current `main`. Release runs are serialized, and existing tags are never overwritten. Pushes using `GITHUB_TOKEN` do not trigger another CI run, so this workflow performs its own tests and build.

If **Publish GitHub Release** fails after the commit/tag were pushed, use **Re-run failed jobs** to retry publication using the saved APK. Do not use **Re-run all jobs**: the build job detects its `Release-Run` commit trailer and refuses to bump again. If cancellation occurs immediately after pushing but before the build job completes, or the artifact has expired, recover the existing tag explicitly: use its saved APK artifact (or rebuild that exact tag with the same signing key), then create/edit its GitHub Release and attach the APK. Never move the tag to a different commit or start a new release merely to repair its upload.

If publication failed with only `Process completed with exit code 1`, check the build annotations for `Skip output 'artifact' since it may contain secret.` Earlier workflow versions passed the artifact name between jobs; GitHub could suppress that output when it matched a signing secret. The download action then downloaded all artifacts into named subdirectories, leaving the expected APK path empty. The workflow now passes the upload's numeric artifact ID, rejects missing outputs before downloading, and extracts the selected artifact directly into `dist`.

Re-running an old run uses its original workflow revision, so pushing a workflow fix does not repair that run. To finish an affected release without another version bump:

1. Open the original release run's summary and download its `local-music-vX.Y.Z-apk-attempt-N` artifact. Extract `local-music-vX.Y.Z.apk` from the ZIP.
2. Open **Releases → Draft a new release** (or edit the existing draft). Select the **existing** `vX.Y.Z` tag and generate release notes.
3. Attach the extracted APK, verify its versioned filename, and publish. Select **Set as the latest release** only if this is still the newest version; leave existing published releases unchanged.

For the affected `v0.2.0` release, the saved artifact is `local-music-v0.2.0-apk-attempt-1` in [run 48040454524](https://github.com/mightycoco/local-music/actions/runs/48040454524). Its retention ends on January 7, 2027. Use that run's APK to preserve the existing tag's build.

Test the release helpers locally without changing the app version or changelog:

```sh
node --test scripts/*.test.mjs
```

## Build Dependency Review

GitHub Actions references are pinned to reviewed commit SHAs and the Gradle wrapper checks its distribution SHA-256. Dependabot proposes weekly Actions and Gradle updates. Gradle dependency verification metadata pins resolved artifacts; review checksum changes alongside any dependency update, including both app flavors, their tests, and the benchmark module. Regenerate metadata only for an intentional dependency change, then rerun the normal build with verification enabled. Do not disable verification to bypass an unexpected mismatch.

When updating verification metadata, validate without signing credentials using refreshed dependency resolution: `./gradlew testGithubDebugUnitTest testPlayDebugUnitTest assembleGithubDevelopment --dependency-verification strict --refresh-dependencies` (use `gradlew.bat` on Windows). A warm cache can hide missing metadata checksums that a fresh CI runner needs. If verification reports an omitted artifact, compare it with the upstream repository's published checksum and add only the verified entry; keep existing checksums and strict verification intact.

## Development Notes

Settings groups appearance, playback, library, driving, diagnostics, and app information. Diagnostics logging is off by default; Settings → Diagnostics can enable it, open the saved log in an external text editor, or delete it regardless of the logging toggle. On wider windows, choose a category on the left. Open **Music folders** to manage additional sources or **Bluetooth devices** to set up automatic car mode.

Settings → Playback provides **Crossfade between songs** and a **0–30 second** duration slider. Crossfade starts disabled, remembers a default duration of 5 seconds, and applies only to automatic transitions between eligible local songs. Manual selection, seeking, radio streams, previews, and casting do not crossfade. A duration of 0 keeps ordinary sequential playback.

Radio preview uses a separate service-owned player after both main engines have stopped. Preview stops when leaving Radio Browser or backgrounding the app and is unavailable while Cast ownership is active or unresolved. Main playback resumes only on an explicit playback action. See [Architecture](ARCHITECTURE.md#crossfade-playback) for playback ownership and [TODO](TODO.md) for outstanding device verification.

- Settings → About Local Music includes **What's new**, which displays the installed app's bundled changelog with GitHub-flavoured Markdown, and a distribution-specific update action. GitHub builds offer **Check for updates**, which checks published stable GitHub Releases. Play builds open Google Play and never request permission to install unknown apps. A newer release with the expected APK changes the action to **Install vX.Y.Z**. Android's per-app installation permission screen is opened when needed, followed by the standard package installer for confirmation. Updates must use the same application identity and compatible signing key; GitHub release APKs cannot replace differently signed debug or store builds.
- Local files remain the primary library. Online radio streams may be played locally and handed to compatible Google Cast devices; local files are not exposed or served over the LAN.
- Google Play services Cast framework is a narrow exception to the project's open-source dependency preference because Citation Oasis discovery and control require the official sender SDK.
- Missing artwork may optionally use MusicBrainz and Cover Art Archive only after embedded, `folder.jpg`, `cover.jpg`, and cached artwork are unavailable. To opt in, turn on **Download missing artwork** under Settings → Appearance. Artist and album metadata is sent to those services for lookup; successful images are stored in the app cache and no audio or library data is uploaded or streamed.
- MediaStore and Storage Access Framework scanning should be implemented behind `MusicRepository`.
- UI classes must not access MediaStore directly.
- Keep feature increments small, documented, tested where practical, and buildable.

ViewModels call repository and playback-controller interfaces directly for ordinary operations. `LibraryOperations.kt` keeps the use cases that perform actual import/export or station-saving work; simple forwarding classes are unnecessary. Repository/controller interfaces remain the test boundaries.

Room reads `Song` and `LibraryFacet` projections directly. `SongEntity` remains the persistence model for writes, scan bookkeeping, column settings, and indexes; the shared SQL projection and source converter preserve the existing schema and unknown-source fallback. Keep conversions where the representations differ, such as playlist text versus parsed entries. Playback position remains separate from structural UI state so progress updates do not rebuild the library.

The dependency checksum baseline is generated from the resolved graph, with representative artifacts checked against upstream repositories. It is not an exhaustive independent provenance or vulnerability audit; review future verification-metadata changes explicitly.
