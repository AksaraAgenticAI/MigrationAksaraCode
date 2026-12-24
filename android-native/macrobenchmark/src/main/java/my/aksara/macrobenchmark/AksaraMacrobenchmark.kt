package my.aksara.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val PACKAGE = "io.renaissance.benchmark"

@LargeTest
@RunWith(AndroidJUnit4::class)
class AksaraMacrobenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()

    @Test fun coldStartup() = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 6
    ) { startActivityAndWait() }

    /** The same start without the baseline profile, for comparison on one device. */
    @Test fun coldStartupUncompiled() = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.None(),
        startupMode = StartupMode.COLD,
        iterations = 6
    ) { startActivityAndWait() }

    @Test fun chatDashboardMotion() = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM,
        iterations = 6
    ) {
        startActivityAndWait()
        val y = device.displayHeight / 2
        val left = device.displayWidth / 5
        val right = device.displayWidth * 4 / 5
        device.swipe(left, y, right, y, 24)
        device.waitForIdle()
        device.swipe(right, y, left, y, 24)
        device.waitForIdle()
    }
    // P2: Real-device keyboard open/close frame timing.
    // Missing composer fails the test, never substitutes synthetic metrics.
    @Test fun chatKeyboardMotion() = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM,
        iterations = 6
    ) {
        startActivityAndWait()
        val composer = device.findObject(By.clazz("android.widget.EditText"))
            ?: throw AssertionError("Chat composer unavailable in UI hierarchy")
        repeat(10) {
            composer.click()
            device.waitForIdle()
            device.pressBack()
            device.waitForIdle()
        }
    }
}

/**
 * Records which code a person's first minutes run, so that Android compiles it ahead of time instead of interpreting it.
 * Needs a non-debuggable, unminified target: -PaksaraGenerateBaseline=true. Commit only a captured profile.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class AksaraBaselineProfileGenerator {
    @get:Rule val profile = BaselineProfileRule()
    @Test fun mainJourneys() {
        // The application animates continuously, so a wait for an idle screen always takes its full timeout.
        Configurator.getInstance().waitForIdleTimeout = 500
        profile.collect(packageName = PACKAGE, maxIterations = 8) {
            startActivityAndWait()
            fun find(selector: BySelector) = device.wait(Until.findObject(selector), 20_000)
                ?: throw AssertionError("Missing in the main journey: $selector")
            fun pause() = Thread.sleep(1_500)
            fun back() {
                device.pressBack()
                pause()
                if (!device.hasObject(By.pkg(PACKAGE))) startActivityAndWait()
            }
            for (page in listOf("Settings", "Dashboard")) {
                find(By.desc(page)).click()
                pause()
                val x = device.displayWidth / 2
                device.swipe(x, device.displayHeight * 3 / 5, x, device.displayHeight * 2 / 5, 20)
                pause()
                back()
            }
            // Without a network the question stays unanswered; writing and sending it is what is recorded.
            find(By.clazz("android.widget.EditText")).apply { click(); text = "Terangkan relativiti" }
            find(By.desc("Hantar soalan")).click()
            pause()
            back()
            val y = device.displayHeight / 2
            device.swipe(device.displayWidth / 5, y, device.displayWidth * 4 / 5, y, 25)
            pause()
            device.swipe(device.displayWidth * 4 / 5, y, device.displayWidth / 5, y, 25)
            pause()
        }
    }
}
