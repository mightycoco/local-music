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
- Persistent M3U playlist import/export, basic creation/deletion, and Queue persistence with Media3 enqueue support.
- Embedded album-art extraction, disk cache pruning, and song-list thumbnails.
- Bluetooth car-audio detection, runtime Bluetooth permission handling, settings import/export, and license foundations.
- Bottom navigation with Home, Now Playing, Playlists, Favourites, and Settings destinations.
- Now Playing play, pause, previous, next, seek, playlist, and Queue controls wired through the Media3 playback boundary.
- Google Cast device discovery from Now Playing for eligible HTTP(S) radio streams.
- Follow System, Dark, and Light theme modes.
- Unit, repository, playlist persistence, artwork-cache, and settings serialization tests.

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
gradlew.bat test
```

Create a debug APK:

```cmd
gradlew.bat assembleDebug
```

Start the configured Android emulator:

```cmd
start-emulator.cmd
```

The launcher performs a cold boot and skips the saved Quick Boot snapshot. To reset the AVD to
its factory state, removing installed apps, settings, and emulator data, run:

```cmd
start-emulator.cmd /wipe
```

Output:

```text
app\build\outputs\apk\debug\app-debug.apk
```

Create a signed Google Play Store upload bundle after exporting the four signing variables described below:

```cmd
npm run build:aab
```

Output:

```text
app\build\outputs\bundle\release\app-release.aab
```

## Release Signing and CI

Debug APKs are signed with the machine-specific Android debug key and can be installed for development. Debug APKs built on different machines generally cannot update each other. Release builds fail unless every signing credential is present.

Generate and retain a private release/upload key outside the repository:

```cmd
keytool -genkeypair -keystore local-music-release.p12 -storetype PKCS12 -alias local-music -keyalg RSA -keysize 4096 -validity 10000
```

For local AAB builds, place the ignored keystore at `.github/local-music-release.p12`, then configure this clone once:

```powershell
npm run configure:signing
```

The setup command prompts for the shared PKCS#12 keystore/key password without echoing it and stores the path, alias, and password in this clone's plain-text `.git/config`. Protect access to the workstation and repository directory. Run `npm run build:aab` to execute unit tests and build the signed bundle.

GitHub Actions continues to use `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` repository secrets. The npm script detects the complete CI environment, decodes the keystore into a temporary directory, and removes it afterward. Tagged builds fail if signing secrets are incomplete. Trusted non-tag builds produce a signed release APK when secrets are available; pull requests or runs without secrets produce a development debug APK.

Keep the keystore and passwords private and backed up; they are required for app updates. Use this key as the upload key when enabling Google Play App Signing.

## Publish a GitHub Release

Once `.github/workflows/release.yml` and its helper scripts are on `main`, open **Actions → Release Android APK → Run workflow** in GitHub. Select the **main** branch and choose **minor** or **major**. The workflow checks out the current remote `main` when it starts. For the current version `0.1.0`, minor produces `0.2.0` and major produces `1.0.0`; both increment Android's `versionCode` by one and reset the patch number to zero.

The workflow requires the same four repository secrets already used by signed CI builds: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Its jobs request `contents: write` on the automatic `GITHUB_TOKEN` to push the version commit/tag and create the Release. No personal token is needed with the current unprotected `main`; any future branch or tag rules must allow this workflow's writes.

The workflow adds a section such as `## 0.2.0 (minor release)` to the top of `CHANGELOG.md`, below its title. It lists commit subjects and short hashes in chronological order since the previous stable `vX.Y.Z` tag on main's first-parent history, or all commits for the first release. Older changelog sections are preserved. The version changes and changelog are committed together before the build, so the tag contains the release's own history.

The workflow runs the release-helper and Android unit tests, builds a signed release APK, checks its version metadata, and saves a 30-day Actions artifact. It then atomically pushes the version commit to `main` and creates an annotated `vX.Y.Z` tag. A separate publication job attaches `local-music-vX.Y.Z.apk` to a draft GitHub Release and publishes it as the latest release after upload succeeds. APKs are Release assets associated with a tag; Git tags themselves do not store assets. The release remains available independently of Actions artifact retention. This workflow publishes the APK only; the existing tag-triggered CI still builds APK and AAB when a tag is pushed manually.

If the build fails, no version change or tag is pushed. If `main` changes during the build, the workflow stops instead of publishing an APK from an outdated checkout; start a new run to include current `main`. Release runs are serialized, and existing tags are never overwritten. Pushes using `GITHUB_TOKEN` do not trigger another CI run, so this workflow performs its own tests and build.

If **Publish GitHub Release** fails after the commit/tag were pushed, use **Re-run failed jobs** to retry publication using the saved APK. Do not use **Re-run all jobs**: the build job detects its `Release-Run` commit trailer and refuses to bump again. If cancellation occurs immediately after pushing but before the build job completes, or the artifact has expired, recover the existing tag explicitly: use its saved APK artifact (or rebuild that exact tag with the same signing key), then create/edit its GitHub Release and attach the APK. Never move the tag to a different commit or start a new release merely to repair its upload.

Test the release helpers locally without changing the app version or changelog:

```sh
node --test scripts/release-version.test.mjs scripts/release-changelog.test.mjs
```

## Development Notes

- Settings → About includes **What's new**, which displays the installed app's bundled changelog with GitHub-flavoured Markdown, and **Check for updates**, which checks published stable GitHub Releases. A newer release with the expected APK changes the action to **Install vX.Y.Z**. Android's per-app installation permission screen is opened when needed, followed by the standard package installer for confirmation. Updates must use the same application identity and compatible signing key; GitHub release APKs cannot replace differently signed debug or store builds.
- Local files remain the primary library. Online radio streams may be played locally and handed to compatible Google Cast devices; local files are not exposed or served over the LAN.
- Google Play services Cast framework is a narrow exception to the project's open-source dependency preference because Citation Oasis discovery and control require the official sender SDK.
- Missing artwork may optionally use MusicBrainz and Cover Art Archive only after embedded, `folder.jpg`, `cover.jpg`, and cached artwork are unavailable. The setting is enabled by default and can be disabled in Settings. Artist and album metadata is sent to those services for lookup; successful images are stored in the app cache and no audio or library data is uploaded or streamed.
- MediaStore and Storage Access Framework scanning should be implemented behind `MusicRepository`.
- UI classes must not access MediaStore directly.
- Keep feature increments small, documented, tested where practical, and buildable.
