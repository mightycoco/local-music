# Performance validation

## Production-path benchmarks

The `:benchmark` instrumentation module measures the real launcher and Room/Paging UI with AndroidX Macrobenchmark. It targets the `githubBenchmark` app variant: release optimizations and minification, a debug signing key, `debuggable=false`, and shell profiling enabled. Its application ID is `com.localmusic.player.benchmark`, so installing/running it cannot overwrite the production app or its data.

The suite measures the cached SAF-backed library path (the production 15-minute fallback cache):

- Cold startup with an empty cached library.
- Cold and warm startup with 50,000 cached songs.
- Cold startup with 50,000 songs, a persisted 1,000-item queue, and 1,000 cached covers.
- Frame timing while scrolling the real 50,000-row Paging list down and back up.

Fixture preparation is outside the measured region. A fixture activity compiled **only** into `app/src/benchmark` seeds the actual Room database in batches and creates small local audio/artwork files. A benchmark-only, read-only DocumentsProvider exposes a real directory and WAV document; configuring it gives the production scanner a nullable change token and exercises its normal 15-minute cached SAF path. The 50,000-row catalog remains synthetic and is intentionally not a scan benchmark. External artwork lookup is disabled to keep network variability out of these measurements. These datasets measure cached startup, restoration, and rendering; they do not measure MediaStore generation-token performance, MediaStore/SAF enumeration, or decoder quality.

The harness uses the standard AndroidJUnitRunner and Macrobenchmark output storage. Macrobenchmark's temporary Android/media files change MediaStore's global generation, so a MediaStore-only synthetic fixture would correctly trigger reconciliation and disappear. The SAF fixture avoids that interference while retaining normal production refresh logic. Assertions fail if the prepared library or restored queue disappears.

The benchmark APK alone contains the fixture activity, DocumentsProvider, and profiling manifest entry. Production `githubRelease` and `playRelease` artifacts contain none of these. The fixture also checks its `.benchmark` application ID before modifying data.

## Build and run

Use an unlocked physical device running Android 14 (API 34) or later with USB debugging enabled, a stable power/thermal state, and no simultaneous workload. Earlier Android versions reinstall the target when Macrobenchmark resets compilation, erasing prepared data; the suite explicitly skips those versions. The harness grants audio-library and Bluetooth permissions before measuring so permission prompts cannot replace the tested screen. Use a dedicated device/profile; benchmarks intentionally replace the isolated benchmark app's database.

Compile the benchmark harness and target without a connected device:

```powershell
.\gradlew.bat :benchmark:assembleBenchmark :app:assembleGithubBenchmark
```

Run all startup and scroll scenarios:

```powershell
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest
```

Run just the empty-library cold-start scenario (the larger fixture scenarios are optional):

```powershell
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.localmusic.player.benchmark.StartupAndScrollBenchmark#coldEmptyLibrary'
```

For emulator functional validation, use the explicit smoke mode. It preserves all fixture/queue assertions and three compilation warmups, but uses three measured startup iterations and two scroll iterations. The normal physical-device suite retains ten and five iterations. Emulator measurements validate execution and artifact collection, not device performance:

```powershell
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest '-Pandroid.testInstrumentationRunnerArguments.benchmarkSmoke=true' '-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR'
```

The startup scenarios collect `StartupTimingMetric` and `FrameTimingMetric` over ten measured iterations after compilation warmup. Scrolling collects `FrameTimingMetric` over five iterations. Startup timing measures initial display; the app does not currently emit a fully-drawn marker, so do not describe the result as time to a fully populated library. Waits in the harness additionally fail the test if navigation or restored queue content never appears.

AndroidX writes benchmark JSON and Perfetto traces into the instrumentation outputs under `benchmark/build/outputs/connected_android_test_additional_output/`. Preserve those artifacts, the Git revision, device/model, Android version, build variant, compilation mode, refresh rate, and thermal state. Compare medians and tail frame timings on the same device; do not equate a desktop unit-test budget with Android startup latency.

Functional validation on an API 35 x86_64 emulator exercised all five scenarios successfully: ten measured cold 50,000-song starts, three iterations for each other startup scenario, and two scroll iterations, all after three compilation warmups. JSON reports, Perfetto traces, and logs are retained locally under `build/audit-benchmark/{cold50k,startup-smoke,scroll-smoke}`. These emulator checks validate execution, fixture/queue assertions, and artifact collection; they are not a physical-device performance baseline. No physical-device timings have been recorded. See the [Android Macrobenchmark guide](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) for environment requirements and trace interpretation.

## Additional device scenarios

Before accepting a performance release, also capture Perfetto traces for a real first MediaStore scan, a large SAF tree, a changed source after cached launch, search/filter/sort/facet changes, and a long playback queue with the visualizer enabled. Repeat rotation/background/foreground transitions to check resource ownership. Debug builds enable StrictMode logging for main-thread disk/network work and leaked activities/closeable resources; use non-debuggable benchmark builds for timing.

The app uses 100-song pages and a 500-song Paging cache, refresh change tokens with bounded cache lifetimes, and incremental metadata reconciliation. Progress/visualizer state is separated from structural library state. These are implementation properties, not substitutes for measured results. Cache statistics, visible artwork work, and URI query batching have dedicated correctness tests.

Unloaded Paging rows reserve normal list-row space. Returning zero-height content for those rows can make a lazy layout measure many unloaded items and disrupt scroll positioning; see [Compose's lazy-list guidance](https://developer.android.com/develop/ui/compose/lists).

## Database query plans and correctness

`LibraryQueryPlanTest` seeds an in-memory Room database with 50,000 rows and checks the actual SQL query plans. It verifies sortable text indexes and documents the intentional table scan for contains-search (`LIKE '%query%'`). It does not measure app startup or scrolling.

```powershell
.\gradlew.bat :app:connectedGithubDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.localmusic.player.data.database.LibraryQueryPlanTest'
```

Run the other Room instrumentation tests to validate real transaction and migration behavior. The former `LibraryProjectionPerformanceTest` was removed because it timed an unused in-memory projection rather than the production Room/Paging path.

On 8 December 2026, all ten database and SAF instrumentation tests passed on an isolated Android 15 (API 35), x86_64 emulator. Coverage includes migrations from every prior schema, transaction rollback, 1,201-row lookups/exports, 50,000-row query plans, and provider-failure handling. The same worktree passed 170 GitHub-variant and 133 Play-variant JVM tests, 30 release/signing helper tests, both lint checks with zero errors, and strict dependency verification. Signed GitHub APK and Play APK/AAB builds also passed signature and packaged-manifest checks. Both signed APKs installed and rendered successfully without fatal exceptions or ANRs; the Play APK also replaced the GitHub APK with the same signing identity. Existing lint warnings remain; these checks do not establish physical-device performance or Cast receiver compatibility.
