package my.aksara.nativeapp

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import app.concat.editor.api.Commands
import app.concat.editor.concat
import java.io.File
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.dashboard.moduleIntent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0: exercise the installed upstream Editor, not a mock Compose design.
 * The offline emulator creates one temporary local project with a deterministic, valid 30 fps H.264/AAC clip.
 * It never downloads a model, sends speech, generates captions, or touches an owner's files.
 */
class ConcatAppearanceDeviceTest {
    @Test fun realEditorChromeAndToolsFollowAllHostThemes() = AppOnScreen().use { app ->
        assertEquals("Disposable emulator only", "1", app.shell("getprop ro.kernel.qemu").trim())
        assertEquals("Offline emulator only", "1", app.shell("settings get global airplane_mode_on").trim())
        val prefs = app.app.getSharedPreferences("aksara_appearance_v1", 0)
        val before = prefs.all.toMap()
        val editor = app.app.concat
        val token = SystemClock.uptimeMillis()
        val projectName = "Forge appearance $token"
        val clip = File(editor.mediaDir, "concat-appearance-$token.mp4")
        var project: String? = null
        try {
            // An idle emulator's screenrecord can contain unusable timing metadata.
            // Use an actual 90-frame, 30 fps H.264 Baseline/YUV420P video with
            // silent AAC audio, generated from FFmpeg testsrc2/anullsrc, not
            // a mocked media record. Concat must import and decode its real bytes.
            app.instrumentation.context.assets.open("concat-appearance-fixture.mp4").use { input ->
                clip.outputStream().use { input.copyTo(it) }
            }
            assertEquals("Fixture packaged without truncation", 61_055L, clip.length())
            project = runBlocking {
                val api = editor.api
                val path = api.createProject(editor.projectsDir.absolutePath, projectName, 720, 1280, 30)
                project = path // also clean up if real import or clip insertion fails
                val imported = api.import(path, clip.absolutePath).media.first { it.path == clip.absolutePath }.id
                assertEquals(1, api.apply(path, Commands.addClipsInSequence(listOf(imported), 0.0)).clips.size)
                api.close(path, save = true)
                path
            }
            val path = checkNotNull(project)
            for (theme in listOf("light", "dark", "default")) {
                app.main { AksaraAppearanceController(app.app).apply { reset(); theme(theme) } }
                assertTrue(prefs.edit().putString("forge_concat_appearance_receipt", theme).commit())
                fun open(projectPath: String? = null, tool: String? = null) {
                    val intent = moduleIntent(app.app, DashboardModules.EDITOR_ACTIVITY)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    projectPath?.let { intent.putExtra("open", it) }
                    tool?.let { intent.putExtra("tool", it) }
                    app.app.startActivity(intent)
                }
                fun home() = app.see(By.text("Powered By Concat"), 30_000)
                fun marker(text: String): BySelector = By.text(text)
                fun saveAndClose() {
                    app.tap(By.desc("Save and close")) { app.find(By.text("Powered By Concat")) != null }
                    home()
                }

                open()
                home()
                val dashboardLabels = listOf("Editor", "New project", "Auto captions", "Text to speech", "Templates", "Projects").map(::marker)
                capture(app, theme, "dashboard", dashboardLabels, checkPage = true)

                app.tap(By.text("New project")) { app.find(By.text("Create")) != null }
                capture(app, theme, "new-project", listOf(marker("30 fps"), marker("Create"), marker("Cancel")))
                app.tap(By.text("Cancel")) { app.find(By.text("Create")) == null }
                home()

                app.tap(By.text("Templates")) { app.find(By.textStartsWith("No templates yet")) != null }
                val templateText = By.textStartsWith("No templates yet")
                capture(app, theme, "templates", listOf(marker("Templates"), templateText))
                app.device.pressBack()
                home()

                app.tap(By.desc("Settings")) { app.find(By.text("Language")) != null }
                capture(app, theme, "settings", listOf(marker("Settings"), marker("Language")), checkPage = true)
                app.device.pressBack()
                home()

                // Launch the actual populated timeline and both real tool panels.
                // The fixture keeps an editable clip; nothing is rendered/exported or sent to a provider.
                open(path)
                capture(app, theme, "timeline", listOf(marker(projectName), marker("Export")), checkPage = true)
                saveAndClose()

                open(path, "captions")
                capture(app, theme, "captions", listOf(marker("Auto captions"), marker("Speech model")))
                app.tap(By.desc("Close")) { app.find(By.text("Speech model")) == null }
                saveAndClose()

                open(path, "speech")
                capture(app, theme, "speech", listOf(marker("Text to speech"), marker("What should be said"), marker("Model")))
                app.tap(By.desc("Close")) { app.find(By.text("What should be said")) == null }
                saveAndClose()
            }
        } finally {
            project?.let { path ->
                runCatching { runBlocking { editor.api.close(path, save = false) } }
                // Only this suite's unique, locally created fixture may be removed.
                val file = File(path)
                if (file.canonicalFile.parentFile == editor.projectsDir.canonicalFile &&
                    file.name.contains(token.toString())) file.deleteRecursively()
            }
            clip.delete()
            val edit = prefs.edit().clear()
            before.forEach { (key, value) -> when (value) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            } }
            check(edit.commit())
        }
    }

    /** Record real emulator screenshots and quantify local foreground/background contrast.
     * The most common colour in each text node is its actual rendered background;
     * ignore anti-aliased edges rather than accepting near-matching ghost text.
     */
    private data class LabelSnapshot(val bounds: Rect, val text: String)

    // UiAutomator objects are cached accessibility handles. Compose can replace them
    // during an animation or hierarchy dump, so never retain a UiObject2 across either.
    private fun snapshot(app: AppOnScreen, selectors: List<BySelector>): List<LabelSnapshot>? {
        return try {
            val result = mutableListOf<LabelSnapshot>()
            for ((index, selector) in selectors.withIndex()) {
                val node = app.find(selector) ?: return null
                val bounds = Rect(node.visibleBounds)
                if (bounds.isEmpty) return null
                result.add(LabelSnapshot(bounds, node.text ?: node.contentDescription ?: "label $index"))
            }
            result
        } catch (_: StaleObjectException) {
            null // a replacement frame is required, never treat stale/missing geometry as a pass
        }
    }

    private fun capture(app: AppOnScreen, theme: String, screen: String, labels: List<BySelector>, checkPage: Boolean = false) {
        SystemClock.sleep(650)
        val folder = File(app.app.getExternalFilesDir(null), "evidence").apply { mkdirs() }
        val name = "concat-global-$theme-$screen"
        val png = File(folder, "$name.png")
        val hierarchy = File(folder, "$name.xml")
        var capturedLabels: List<LabelSnapshot>? = null
        app.until("$name stable screenshot and label geometry", 30_000) {
            // While the window still slides in, the labels are reported where it was, and the screenshot shows where it is.
            val window = app.find(By.pkg(app.app.packageName).depth(0))?.visibleBounds
            val arrived = window != null && window.left == 0 && window.width() == app.device.displayWidth
            val before = if (arrived) snapshot(app, labels) else null
            if (before == null) false else {
                assertTrue("$name screenshot missing", app.device.takeScreenshot(png))
                hierarchy.outputStream().use { app.device.dumpWindowHierarchy(it) }
                assertTrue("$name real UI hierarchy missing", hierarchy.length() > 0)
                val after = snapshot(app, labels)
                // The exact labels and their screen rectangles must agree on both
                // sides of capture; otherwise retry the entire real frame.
                if (before == after) { capturedLabels = before; true } else false
            }
        }
        val bitmap = checkNotNull(BitmapFactory.decodeFile(png.absolutePath))
        try {
            val result = JSONObject()
            checkNotNull(capturedLabels).forEachIndexed { index, label ->
                val bounds = Rect(label.bounds)
                assertTrue("$name label bounds are empty", bounds.intersect(0, 0, bitmap.width, bitmap.height) && bounds.width() > 0 && bounds.height() > 0)
                val pixels = IntArray(bounds.width() * bounds.height())
                bitmap.getPixels(pixels, 0, bounds.width(), bounds.left, bounds.top, bounds.width(), bounds.height())
                val background = pixels.asIterable().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
                val lum = Color.luminance(background)
                val enough = maxOf(5, pixels.size / 500)
                val visible = pixels.count { pixel ->
                    val ink = Color.luminance(pixel)
                    (maxOf(lum, ink) + .05f) / (minOf(lum, ink) + .05f) >= 4.5f
                }
                val text = label.text
                result.put(text, JSONObject().put("backgroundArgb", background)
                    .put("backgroundLuminance", lum.toDouble()).put("readablePixels", visible)
                    .put("requiredPixels", enough).put("minimumContrast", 4.5))
                File(folder, "$name.contrast.json").writeText(result.toString())
                assertTrue("$name [$text] readable=$visible required=$enough", visible >= enough)
                if (checkPage && index == 0) {
                    // A dark page with readable white text is still a Light-mode failure.
                    if (theme == "dark") assertTrue("$name page must be dark: $lum", lum < .12f)
                    else assertTrue("$name page must retain warm Light/Ivory: $lum", lum > .40f)
                }
            }
        } finally { bitmap.recycle() }
    }
}
