package my.aksara.nativeapp.feature.chat

import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToIndex
import io.noties.markwon.core.spans.StrongEmphasisSpan
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Bubbles share one Markdown renderer and hand their views on while scrolling. Each must still show its own text. */
class MarkdownScrollTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    /** What is on screen now, by message number; the raw source would still contain its asterisks. */
    private fun shown(): Map<Int, String> {
        var result = emptyMap<Int, String>()
        compose.runOnUiThread {
            result = texts(compose.activity.window.decorView).filter { it.isAttachedToWindow && it.text.contains("Jawapan") }.associate {
                val text = it.text as Spanned
                assertTrue("formatted: $text", text.getSpans(0, text.length, StrongEmphasisSpan::class.java).isNotEmpty() ||
                    text.getSpans(0, text.length, StyleSpan::class.java).isNotEmpty())
                Regex("\\d+").find(text)!!.value.toInt() to text.toString()
            }
        }
        return result
    }

    @Test fun repliesKeepTheirOwnTextWhileTheListScrolls() {
        val history = (0 until 30).map { i ->
            Message("m$i", if (i % 2 == 0) "user" else "assistant", if (i % 2 == 0) "Soalan $i" else
                "**Jawapan $i** dengan _penekanan_\n\n- butiran $i\n- butiran kedua\n\nPerenggan penutup $i.", 1794117600000L)
        }
        compose.setContent { AksaraScreen(ChatState(messages = history, loaded = true), fixedTimestamp = 1794117600000L) }
        val list = compose.onNode(hasTestTag("messages"))
        val seen = HashMap<Int, String>()
        for (index in (2..30 step 2) + (30 downTo 2 step 2) + (2..30 step 4)) {
            list.performScrollToIndex(index)
            compose.waitUntil(5_000) {
                var ready = false
                compose.runOnUiThread { ready = texts(compose.activity.window.decorView).filter { it.isAttachedToWindow }
                    .let { views -> views.any { "Jawapan" in it.text } && views.none { "**" in it.text } } }
                ready
            }
            for ((number, text) in shown()) {
                assertTrue(text, text.contains("butiran $number") && text.contains("penutup $number."))
                assertEquals("reply $number stays the same", seen.getOrPut(number) { text }, text)
            }
        }
        assertTrue("replies seen: ${seen.keys}", seen.size >= 12)
    }
}
