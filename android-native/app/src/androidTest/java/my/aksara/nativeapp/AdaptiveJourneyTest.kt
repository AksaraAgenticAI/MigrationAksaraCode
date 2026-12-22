package my.aksara.nativeapp

import android.content.Context
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The installed app from launch to a real answer: open Aksara and ask, with nothing in between. Contacts real public
 * providers with fixed synthetic questions, so it runs only with -e aksaraLive 1. Writes what happened, with
 * times, to files/evidence. An emulator run is not evidence from a physical device.
 */
class AdaptiveJourneyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context get() = instrumentation.targetContext
    private val evidence get() = File(context.getExternalFilesDir(null), "evidence").apply { mkdirs() }
    private val log = JSONObject()
    private fun shot(name: String) { device.takeScreenshot(File(evidence, "$name.png")) }
    private fun await(what: BySelector, ms: Long = 120_000) = device.wait(Until.findObject(what), ms) ?: throw AssertionError("Not shown: $what").also { shot("missing") }
    private fun note(key: String, value: Any?) { log.put(key, value ?: JSONObject.NULL); File(evidence, "journey.json").writeText(log.toString(1)) }
    private fun health() = context.filesDir.parentFile!!.resolve("shared_prefs").listFiles().orEmpty().filter { "public" in it.name }.joinToString("\n") { it.readText() }

    private fun ask(question: String) {
        await(By.desc("Write a message to Aksara")).click()
        await(By.clazz("android.widget.EditText")).text = question
        await(By.desc("Hantar soalan")).click()
    }

    @Test fun openAksaraAndStartChatting() {
        assumeTrue("Live journey not requested", InstrumentationRegistry.getArguments().getString("aksaraLive") == "1")
        // Only the recorded provider approval is cleared: a new installation has none.
        context.getSharedPreferences("aksara_adaptive_pool_approval", Context.MODE_PRIVATE).edit().clear().commit()
        val launched = System.currentTimeMillis(); fun ms() = System.currentTimeMillis() - launched
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await(By.desc("Write a message to Aksara"), 240_000); note("chatReadyMs", ms())
        assertFalse("Main Chat opens without a provider question", device.wait(Until.hasObject(By.text("Allow All 13")), 8_000) == true)
        shot("j1-main-chat")
        val asked = System.currentTimeMillis()
        ask("Kenapa langit berwarna biru? Jawab dalam satu ayat pendek.")
        shot("j2-asked")
        val reply = await(By.textContains("cahaya"), 240_000)
        note("firstAnswerMs", System.currentTimeMillis() - asked); note("reply", reply.text.take(300)); shot("j3-answer")
        assertFalse("Nor while chatting", device.hasObject(By.text("Allow All 13")))
        note("health", health().take(4_000))
    }
}
