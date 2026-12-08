package com.localmusic.player.benchmark

import android.os.Build
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Measures the real launcher, Room/Paging list and queue restoration in a release-like APK. */
@RunWith(AndroidJUnit4::class)
@LargeTest
@SdkSuppress(minSdkVersion = 34) // Earlier compilation resets reinstall the app and erase fixtures.
class StartupAndScrollBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val smokeRun = InstrumentationRegistry.getArguments().getString("benchmarkSmoke").toBoolean()

    @Before fun prepareDevice() {
        device.wakeUp()
        device.executeShellCommand("cmd statusbar collapse")
        device.pressHome()
        grant(if (Build.VERSION.SDK_INT >= 33) "READ_MEDIA_AUDIO" else "READ_EXTERNAL_STORAGE")
        if (Build.VERSION.SDK_INT >= 31) grant("BLUETOOTH_CONNECT")
    }

    @Test fun coldEmptyLibrary() = startup(StartupMode.COLD, songs = 0)
    @Test fun coldFiftyThousandSongs() = startup(StartupMode.COLD, songs = 50_000)
    @Test fun warmFiftyThousandSongs() = startup(StartupMode.WARM, songs = 50_000)
    @Test fun coldLargeQueueAndWarmArtworkCache() =
        startup(StartupMode.COLD, songs = 50_000, queue = 1_000, covers = 1_000)

    @Test fun scrollFiftyThousandSongs() {
        seed(songs = 50_000, covers = 1_000)
        benchmark.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(warmupIterations = 3),
            // COLD kills the app after setup; scrolling must keep its rendered list alive.
            startupMode = null,
            iterations = if (smokeRun) 2 else 5,
            setupBlock = {
                killProcess()
                pressHome()
                startActivityAndWait()
                assertTrue("The seeded Room list did not load", device.wait(
                    Until.hasObject(By.textStartsWith("Benchmark song")), 15_000
                ))
            }
        ) {
            // Snapshot coordinates: Compose/Paging can replace accessibility nodes during
            // a scroll, so retaining a UiObject2 across gestures would make it stale.
            val bounds = device.findObjects(By.pkg(PACKAGE).scrollable(true)).map { it.visibleBounds }
                .maxByOrNull { it.height() }
                ?: error("No scrollable library was rendered")
            check(bounds.intersect(0, device.displayHeight / 8,
                device.displayWidth, device.displayHeight * 7 / 8)) { "The library is off screen" }
            check(bounds.height() > device.displayHeight / 3) { "The vertical library list is missing" }
            val margin = bounds.height() / 4
            repeat(5) {
                check(device.swipe(bounds.centerX(), bounds.bottom - margin,
                    bounds.centerX(), bounds.top + margin, 10))
                device.waitForIdle()
            }
            repeat(5) {
                check(device.swipe(bounds.centerX(), bounds.top + margin,
                    bounds.centerX(), bounds.bottom - margin, 10))
                device.waitForIdle()
            }
            check(device.currentPackageName == PACKAGE) { "Scrolling left the application window" }
            assertTrue("The seeded Room list disappeared while scrolling", device.wait(
                Until.hasObject(By.pkg(PACKAGE).textStartsWith("Benchmark song")), 15_000
            ))
        }
    }

    private fun startup(mode: StartupMode, songs: Int, queue: Int = 0, covers: Int = 0) {
        seed(songs, queue, covers)
        benchmark.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(warmupIterations = 3),
            startupMode = mode,
            iterations = if (smokeRun) 3 else 10,
            setupBlock = { pressHome() }
        ) {
            startActivityAndWait()
            assertTrue("The app did not render its navigation", device.wait(
                Until.hasObject(By.desc("Home")), 15_000
            ))
            if (songs > 0) {
                assertTrue("The seeded Room list did not survive startup", device.wait(
                    Until.hasObject(By.textStartsWith("Benchmark song")), 15_000
                ))
            }
            if (queue > 0) {
                assertTrue("The persisted queue was not restored", device.wait(
                    Until.hasObject(By.text("Benchmark song 00000")), 15_000
                ))
            }
        }
    }

    private fun seed(songs: Int, queue: Int = 0, covers: Int = 0) {
        device.executeShellCommand("am force-stop $PACKAGE")
        val result = device.executeShellCommand(
            "am start -W -n $PACKAGE/$PACKAGE.BenchmarkFixtureActivity " +
                "--ei songs $songs --ei queue $queue --ei covers $covers"
        )
        check(!result.contains("Error")) { result }
        val finished = device.wait(Until.findObject(By.descStartsWith("benchmark-fixture-")), 120_000)
        check(finished?.contentDescription == "benchmark-fixture-ready") {
            finished?.text ?: "Benchmark fixture setup timed out"
        }
        device.executeShellCommand("am force-stop $PACKAGE")
    }

    private fun grant(permission: String) {
        val result = device.executeShellCommand("pm grant $PACKAGE android.permission.$permission")
        check(!result.contains("Exception") && !result.contains("Error")) { result }
    }

    private companion object {
        const val PACKAGE = "com.localmusic.player.benchmark"
    }
}
