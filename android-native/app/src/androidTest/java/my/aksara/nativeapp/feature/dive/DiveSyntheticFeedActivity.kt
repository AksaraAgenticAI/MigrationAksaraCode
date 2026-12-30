package my.aksara.nativeapp.feature.dive

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/** Test APK only. Local UI, no accounts, storage, network or external submissions. */
class DiveSyntheticFeedActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val feed = ScrollView(this).apply { contentDescription = "Synthetic feed"; isFillViewport = true }
        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        repeat(10) { card ->
            cards.addView(Button(this).apply { text = "Feed item ${card + 1}" },
                LinearLayout.LayoutParams(-1, dp(120)))
        }
        feed.addView(cards)
        column.addView(feed, LinearLayout.LayoutParams(-1, 0, 1f))
        val like = Button(this).apply {
            isAllCaps = false
            text = "Like"
            setOnClickListener { isSelected = !isSelected; text = if (isSelected) "Liked" else "Like" }
        }
        val draft = EditText(this).apply { hint = "Comment"; setSingleLine(true) }
        val post = Button(this).apply {
            isAllCaps = false
            text = "Post"
            setOnClickListener {
                if (draft.text.toString() == "A lovely synthetic garden!") {
                    text = "Posted locally"
                    isAccessibilityHeading = true
                    isEnabled = false
                }
            }
        }
        column.addView(like)
        column.addView(draft)
        column.addView(post)
        column.isFocusableInTouchMode = true
        setContentView(column)
        column.requestFocus()
    }
}
