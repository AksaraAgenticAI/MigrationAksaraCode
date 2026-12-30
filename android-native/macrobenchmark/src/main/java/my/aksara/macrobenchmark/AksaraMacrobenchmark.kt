package my.aksara.macrobenchmark

import android.os.SystemClock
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

    // Partial is what a person has after installation: the baseline profile and nothing else. None and Full are the ends of
    // the scale, and show how much any profile could gain on the same device.
    @Test fun coldStartup() = start(CompilationMode.Partial(), 15)
    @Test fun warmStartup() = start(CompilationMode.Partial(), 15, StartupMode.WARM)
    @Test fun hotStartup() = start(CompilationMode.Partial(), 15, StartupMode.HOT)
    @Test fun coldStartupUncompiled() = start(CompilationMode.None())
    @Test fun coldStartupCompiled() = start(CompilationMode.Full())
    @Test fun chatDashboardMotion() = motion(CompilationMode.Partial())
    @Test fun chatDashboardMotionUncompiled() = motion(CompilationMode.None())
    @Test fun chatDashboardMotionCompiled() = motion(CompilationMode.Full())

    private fun start(compilation: CompilationMode, starts: Int = 6, mode: StartupMode = StartupMode.COLD) = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = mode,
        iterations = starts
    ) { startActivityAndWait() }

    private fun motion(compilation: CompilationMode) = benchmark.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = 6
    ) {
        startActivityAndWait()
        val y = device.displayHeight / 2
        val left = device.displayWidth / 5
        val right = device.displayWidth * 4 / 5
        device.swipe(left, y, right, y, 24)
        Thread.sleep(1_000)
        device.swipe(right, y, left, y, 24)
        Thread.sleep(1_000)
    }

    // Give every journey its own frame distribution and trace; launch/setup is not in the measured block.
    @Test fun settingsOpenCloseMotion() = pageMotion("Settings", "Customize")
    @Test fun dashboardTapAndScrollMotion() = pageMotion("Dashboard", "Explore AKSARA", scroll = true)
    @Test fun attachmentOpenCloseMotion() = pageMotion("Attachments", "Attachment")
    @Test fun settingsSubpageMotion() = pageMotion("Settings", "Customize", nested = "Themes")

    private fun pageMotion(button: String, visible: String, scroll: Boolean = false, nested: String? = null) {
        val configuration = Configurator.getInstance()
        val previous = configuration.waitForIdleTimeout
        configuration.waitForIdleTimeout = 500
        try {
            benchmark.measureRepeated(
                packageName = PACKAGE,
                metrics = listOf(FrameTimingMetric()),
                compilationMode = CompilationMode.Partial(),
                iterations = 6,
                setupBlock = { startActivityAndWait() }
            ) {
                fun find(selector: BySelector) = device.wait(Until.findObject(selector), 10_000)
                    ?: throw AssertionError("Missing from navigation journey: $selector")
                fun settle() = Thread.sleep(650)
                repeat(5) {
                    find(By.desc(button)).click()
                    find(By.text(visible)); settle()
                    if (nested != null) {
                        find(By.text(visible)).click()
                        find(By.text(nested)); settle()
                        device.pressBack()
                        find(By.text(visible)); settle()
                    }
                    if (scroll) {
                        val x = device.displayWidth / 3
                        val upper = device.displayHeight * 2 / 5
                        val lower = device.displayHeight * 4 / 5
                        device.swipe(x, lower, x, upper, 20); settle()
                        device.swipe(x, upper, x, lower, 20); settle()
                    }
                    device.pressBack()
                    if (!device.wait(Until.gone(By.text(visible)), 10_000))
                        throw AssertionError("Page did not close: $visible")
                    settle()
                }
            }
        } finally { configuration.waitForIdleTimeout = previous }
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
        // Back is pressed only once the keyboard is open, because without a keyboard it leaves the chat. The composer is looked
        // up each time: its node is replaced when the layout moves with the keyboard.
        fun keyboard(open: Boolean) {
            val end = SystemClock.uptimeMillis() + 10_000
            while (device.executeShellCommand("dumpsys input_method").contains("mInputShown=true") != open) {
                if (SystemClock.uptimeMillis() > end) throw AssertionError("Keyboard did not ${if (open) "open" else "close"}")
                Thread.sleep(100)
            }
            Thread.sleep(400)
        }
        repeat(10) {
            (device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
                ?: throw AssertionError("Chat composer unavailable in UI hierarchy")).click()
            keyboard(open = true)
            device.pressBack()
            keyboard(open = false)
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
