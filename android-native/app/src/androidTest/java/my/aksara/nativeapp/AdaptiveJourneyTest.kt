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
 * The installed app from launch to a real answer: open Aksara, one confirmation, ask. Contacts real public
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
        live()
        // Only the recorded answer to the one question is cleared: a new installation has none.
        context.getSharedPreferences("aksara_adaptive_pool_approval", Context.MODE_PRIVATE).edit().clear().commit()
        val launched = System.currentTimeMillis(); fun ms() = System.currentTimeMillis() - launched
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await(By.text("Allow All 13"), 240_000); note("confirmationMs", ms()); shot("j1-confirmation")
        device.findObject(By.text("Allow All 13")).click()
        assertTrue("Asked once", device.wait(Until.gone(By.text("Allow All 13")), 60_000))
        val asked = System.currentTimeMillis()
        ask("Kenapa langit berwarna biru? Jawab dalam satu ayat pendek.")
        shot("j2-asked")
        val reply = await(By.textContains("cahaya"), 240_000)
        note("firstAnswerMs", System.currentTimeMillis() - asked); note("reply", reply.text.take(300)); shot("j3-answer")
        assertFalse("Not asked again", device.hasObject(By.text("Allow All 13")))
        note("health", health().take(4_000))
    }

    private fun shell(command: String) = device.executeShellCommand(command)
    private fun live() = assumeTrue("Live journey not requested", InstrumentationRegistry.getArguments().getString("aksaraLive") == "1")
    private fun launch() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await(By.desc("Write a message to Aksara"), 240_000)
        device.wait(Until.findObject(By.text("Allow All 13")), 15_000)?.click()
    }

    @Test fun stopEndsTheAnswer() {
        live(); launch()
        ask("Terangkan sejarah tulisan Jawi dengan panjang lebar dalam sepuluh perenggan.")
        await(By.desc("Stop operation")).click()
        await(By.textContains("Response stopped")); shot("j4-stopped")
        assertFalse("Nothing keeps running", device.wait(Until.hasObject(By.desc("Stop operation")), 20_000) == true)
    }

    /** No network at all: the question is kept, a failure is stated, and Retry answers once the network is back. */
    @Test fun offlineKeepsTheQuestionAndRetryAnswers() {
        live(); launch()
        val proxy = shell("settings get global http_proxy").trim()
        val question = "Berapakah bilangan negeri di Malaysia? Jawab ringkas dengan angka."
        try {
            shell("svc wifi disable"); shell("svc data disable"); shell("settings put global http_proxy 127.0.0.1:1")
            Thread.sleep(5_000)
            val asked = System.currentTimeMillis()
            ask(question)
            await(By.desc("Retry")); note("offlineFailureMs", System.currentTimeMillis() - asked); shot("j5-offline")
            assertTrue("The question is kept", device.hasObject(By.textContains("bilangan negeri")))
        } finally {
            shell("settings put global http_proxy " + proxy.takeIf { it.isNotBlank() && it != "null" }.let { it ?: ":0" }); shell("svc wifi enable"); shell("svc data enable")
        }
        Thread.sleep(20_000)
        val retried = System.currentTimeMillis()
        await(By.desc("Retry")).click()
        val answer = await(By.text(java.util.regex.Pattern.compile("(?s).*\\b13\\b.*")), 240_000)
        note("retryAnswerMs", System.currentTimeMillis() - retried); note("retryReply", answer.text.take(200)); shot("j6-back")
    }
}
