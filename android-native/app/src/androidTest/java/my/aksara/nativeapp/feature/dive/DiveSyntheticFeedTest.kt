package my.aksara.nativeapp.feature.dive

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Device-side functional fixture; scripted plans are intentional, inference is NOT under test. */
class DiveSyntheticFeedTest {
    @Test fun actualServiceExecutesSyntheticFeedAndLocalApproval() {
        // Never change accessibility settings of a physical phone. The test APK is the target.
        assumeTrue("Disposable emulator only", Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("sdk_gphone") || Build.HARDWARE.contains("ranchu"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val fixture = instrumentation.context.packageName
        assertNotEquals(target.packageName, fixture)
        val service = ComponentName(target, DiveAccessibilityService::class.java)
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        // UiAutomation uses Runtime.exec(command), not a shell. Quoting an argument would
        // persist literal quote characters in enabled_accessibility_services and prevent binding.
        fun rawArgument(value: String): String {
            require(value.isNotEmpty() && value.none { it.isWhitespace() || it.isISOControl() }) {
                "Invalid emulator settings argument"
            }
            return value
        }
        fun getSetting(key: String) = shell("settings --user current get secure $key")
        fun putSetting(key: String, value: String) {
            shell("settings --user current put secure $key ${rawArgument(value)}")
            assertEquals("Emulator secure setting must match exactly: $key", value, getSetting(key))
        }
        fun restore(key: String, original: String) {
            if (original == "null") shell("settings --user current delete secure $key")
            else if (original.isNotEmpty()) putSetting(key, original)
            else shell("settings --user current delete secure $key")
        }
        val services = "enabled_accessibility_services"
        val enabled = "accessibility_enabled"
        val originalServices = getSetting(services)
        val originalEnabled = getSetting(enabled)
        fun accessibilityDiagnostics(): String = shell("dumpsys accessibility").lineSequence()
            .filter { it.contains("enabled", ignoreCase = true) || it.contains("bound", ignoreCase = true) ||
                it.contains("binding", ignoreCase = true) || it.contains("suppress", ignoreCase = true) ||
                it.contains(service.className) }
            .take(45).joinToString("\n")
        fun waitFor(message: String, timeout: Long = 12_000, condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + timeout
            while (SystemClock.uptimeMillis() < deadline) {
                if (condition()) return
                SystemClock.sleep(100)
            }
            fail("$message; phase=${DiveRuntime.state.value.session.phase}, receipts=${DiveRuntime.state.value.receipts}")
        }
        fun visible(text: String): Boolean {
            val root = automation.rootInActiveWindow ?: return false
            if (root.packageName?.toString() != fixture) return false
            fun matches(node: AccessibilityNodeInfo): Boolean {
                if (node.isVisibleToUser && node.text?.toString() == text) return true
                return (0 until node.childCount).any { node.getChild(it)?.let(::matches) == true }
            }
            return matches(root)
        }
        val manager = target.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val goal = "Open $fixture, scroll the synthetic feed, like it, enter a draft and post locally"
        val draft = "A lovely synthetic garden!"
        val kinds = listOf(DiveActionKind.OPEN_APP, DiveActionKind.SCROLL, DiveActionKind.TAP,
            DiveActionKind.TYPE_TEXT, DiveActionKind.TAP)
        val planner = DivePlanner { input ->
            val step = input.receipts.count { it.accepted }
            fun select(label: String, action: DiveActionKind): Int? = input.screen.elements.singleOrNull {
                it.label == label && action in it.kinds
            }?.index
            when (step) {
                0 -> DivePlan.Action(DiveActionKind.OPEN_APP, app = fixture)
                1 -> select("Synthetic feed", DiveActionKind.SCROLL)?.let {
                    DivePlan.Action(DiveActionKind.SCROLL, index = it, direction = DiveDirection.FORWARD)
                } ?: DivePlan.Finish(false, "Fixture feed unavailable")
                2 -> select("Like", DiveActionKind.TAP)?.let { DivePlan.Action(DiveActionKind.TAP, index = it) }
                    ?: DivePlan.Finish(false, "Fixture Like unavailable")
                3 -> select("Editable field", DiveActionKind.TYPE_TEXT)?.let {
                    DivePlan.Action(DiveActionKind.TYPE_TEXT, index = it, text = draft)
                } ?: DivePlan.Finish(false, "Fixture editor unavailable")
                4 -> select("Post", DiveActionKind.TAP)?.let { DivePlan.Action(DiveActionKind.TAP, index = it) }
                    ?: DivePlan.Finish(false, "Fixture post unavailable")
                else -> {
                    assertTrue(input.assessmentOnly)
                    val visiblePost = input.screen.elements.singleOrNull { it.label == "Posted locally" && it.kinds.isEmpty() }
                    assertNotNull("Current read-only posted status must be observed", visiblePost)
                    DivePlan.Finish(true, "Synthetic local post",
                        listOf(DiveEvidenceRef.Receipt(5), DiveEvidenceRef.Element(visiblePost!!.index)))
                }
            }
        }
        try {
            // Preserve any pre-existing emulator settings, never touch another user's services.
            val original = if (originalServices == "null") emptyList() else originalServices.split(':').filter { it.isNotBlank() }
            val desired = (original + service.flattenToString()).distinct().joinToString(":")
            putSetting(services, desired)
            putSetting(enabled, "1")
            try {
                waitFor("Service not connected", timeout = 25_000) {
                    manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
                        val si = it.resolveInfo.serviceInfo
                        si.packageName == target.packageName && si.name == service.className
                    }
                }
            } catch (failure: AssertionError) {
                throw AssertionError("${failure.message}\nsettings=$services:${getSetting(services)} " +
                    "$enabled:${getSetting(enabled)}\n${accessibilityDiagnostics()}", failure)
            }
            // Start from Home rather than pre-launching fixture: the production service must launch it.
            shell("input keyevent KEYCODE_HOME")
            waitFor("Home screen unavailable") { automation.rootInActiveWindow?.packageName?.toString()?.let {
                it != fixture && it != "com.android.systemui"
            } == true }
            instrumentation.runOnMainSync { DiveRuntime.begin() }
            waitFor("Runtime did not attach service") {
                var started = false
                instrumentation.runOnMainSync { started = DiveRuntime.startTask(goal, planner) }
                started
            }
            val approved = mutableSetOf<String>()
            waitFor("Synthetic task did not finish", timeout = 90_000) {
                val state = DiveRuntime.state.value
                state.pendingApproval?.let { pending ->
                    val step = state.receipts.count { it.accepted }
                    // Approvals in this fixture are granted only for the isolated local UI, never external apps.
                    assertEquals(fixture, state.packageName)
                    when (step) {
                        2 -> assertTrue(pending.description.contains("Like", ignoreCase = true))
                        3 -> assertTrue(pending.description.contains(draft) && pending.description.contains("Editable field"))
                        4 -> {
                            assertTrue(pending.description.contains("Post", ignoreCase = true))
                            assertTrue("Actual draft must be visible before local approval", visible(draft))
                        }
                        else -> fail("Unexpected approval at step $step: ${pending.description}")
                    }
                    if (pending.actionId !in approved) {
                        var accepted = false
                        instrumentation.runOnMainSync {
                            accepted = DiveRuntime.approve(pending.generation, pending.actionId, pending.revision)
                        }
                        if (accepted) approved.add(pending.actionId)
                    }
                }
                !state.session.taskRunning && state.receipts.isNotEmpty()
            }
            val receipts = DiveRuntime.state.value.receipts
            assertEquals(kinds, receipts.map { it.kind })
            assertTrue(receipts.all { it.accepted })
            assertEquals(DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE, DiveRuntime.state.value.objective?.status)
            assertTrue(receipts[0].screenChanged)
            assertTrue(receipts[1].screenChanged)
            assertTrue(receipts[2].screenChanged)
            assertTrue("Android must report actual editor change", receipts[3].inputChangeObserved)
            assertTrue("Local post requires explicit approval", approved.size >= 3)
            waitFor("No actual local post result") { visible("Posted locally") }
            assertTrue("Real Like state not observed", visible("Liked"))
        } finally {
            instrumentation.runOnMainSync { DiveRuntime.stop() }
            try { restore(services, originalServices) } finally { restore(enabled, originalEnabled) }
            shell("input keyevent KEYCODE_HOME")
        }
    }
}
