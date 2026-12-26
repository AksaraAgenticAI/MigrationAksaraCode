package my.aksara.nativeapp.feature.chat

import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    /** A reply is written in pieces. All of it is there at the end, as tall as the same reply opened later. */
    @Test fun aReplyThatWasWatchedLooksLikeTheSameReplyOpenedLater() {
        val text = "# Tajuk\n\nJawapan **pertama** yang agak panjang supaya ia mengambil lebih daripada satu baris.\n\n1. Satu\n2. Dua\n\n" +
            "**Kedua** pula di sini.\n\n- titik\n- lagi\n\nPenutup *selesai*."
        val asked = Message("u", "user", "Soalan", 1794117600000L)
        fun reply(words: String, incomplete: Boolean, id: String = "a") = ChatState(loaded = true, busy = incomplete,
            messages = listOf(asked, Message(id, "assistant", words, 1794117600000L, incomplete = incomplete)))
        val live = mutableStateOf(reply("", true))
        // As the app does it: the screen itself does not follow the words.
        val screen = androidx.compose.runtime.derivedStateOf(SameButForWords) { live.value }
        val grows = { id: String -> growingReply(live.value, id) }
        compose.setContent { AksaraScreen(screen.value, growingReply = grows, fixedTimestamp = 1794117600000L) }
        fun shown(): List<TextView> {
            var views = emptyList<TextView>()
            compose.runOnUiThread { views = texts(compose.activity.window.decorView).filter { it.isAttachedToWindow && it.text.isNotBlank() } }
            return views
        }
        fun letters(value: String) = value.filter(Char::isLetterOrDigit)
        fun height(id: String) = compose.onNodeWithTag("chat-message-$id").fetchSemanticsNode().size.height
        for (n in 1..text.length step 9) {
            compose.runOnUiThread { live.value = reply(text.take(n), true) }
            compose.waitForIdle()
        }
        compose.runOnUiThread { live.value = reply(text, false) }
        val all = letters(text.replace("1.", "").replace("2.", ""))
        compose.waitUntil(5_000) { letters(shown().joinToString("") { it.text }) == all }
        assertTrue("written in pieces", shown().size > 1)
        compose.waitForIdle()
        val watched = height("a")
        // Another message: nothing of the watched one is used again.
        compose.runOnUiThread { live.value = reply(text, false, "b") }
        compose.waitUntil(5_000) { shown().let { it.size == 1 && letters(it[0].text.toString()) == all && it[0].text is Spanned } }
        compose.waitForIdle()
        assertTrue("$watched and ${height("b")}", kotlin.math.abs(watched - height("b")) <= 3)
    }

    /** The light of a sung line covers what has been sung and no more, on one row, over two and from right to left. */
    @Test fun theLightOfASungLineEndsWhereTheVoiceIs() {
        val shown = mutableStateOf("mmmmmmmmmm" to 0L)
        compose.setContent {
            val (text, at) = shown.value
            // One second for each letter, and a player that stands still there.
            val media = IslandMedia("Song", playing = false, durationMs = 100_000, positionMs = at,
                lyrics = listOf(LyricLine(0, text, listOf(LyricMark(0, 0), LyricMark(text.length, text.length * 1_000L)))))
            Box(Modifier.background(Color.Black)) { key(text, at) {
                SungLine(media, 0, text, TextStyle(color = Color.White, fontSize = 20.sp, fontFamily = FontFamily.Monospace), 2, Modifier.width(260.dp).testTag("sung"))
            } }
        }
        /** The brightest point in a part of the line, all in shares of its size. */
        fun light(text: String, at: Long, x: ClosedFloatingPointRange<Float>, y: ClosedFloatingPointRange<Float> = 0f..1f): Int {
            compose.runOnUiThread { shown.value = text to at }; compose.waitForIdle()
            val picture = compose.onNodeWithTag("sung").captureToImage().toPixelMap()
            fun steps(range: ClosedFloatingPointRange<Float>, size: Int) = (range.start * (size - 1)).toInt()..(range.endInclusive * (size - 1)).toInt()
            return steps(y, picture.height).maxOf { row -> steps(x, picture.width).maxOf { (picture[it, row].red * 255).toInt() } }
        }
        val dim = 130..185
        val short = "mmmmmmmmmm"
        assertTrue("before the voice", light(short, 0, 0f..1f) in dim)
        assertTrue("sung", light(short, 5_000, 0f..0.1f) > 235)
        assertTrue("still to come", light(short, 5_000, 0.32f..1f) in dim)
        assertTrue("over", light(short, 10_000, 0.32f..1f) > 235)
        val long = "mmmmmmmmmm mmmmmmmmmm mmmmmmmmmm mmmmmmmmmm mmmmmmmmmm"
        assertTrue("the first row is lit first", light(long, 10_000, 0f..0.3f, 0f..0.4f) > 235)
        assertTrue("the second waits", light(long, 10_000, 0f..1f, 0.6f..1f) in dim)
        val arabic = "\u0645\u0645\u0645\u0645\u0645\u0645\u0645\u0645\u0645\u0645"
        for (at in 0L..10_000L step 2_500L) light(arabic, at, 0f..1f)
    }
}
