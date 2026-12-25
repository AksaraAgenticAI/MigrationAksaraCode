package my.aksara.nativeapp

import android.graphics.Paint
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.nativeapp.core.design.AksaraVisualPolicy
import my.aksara.nativeapp.core.design.FluidityTypography
import my.aksara.nativeapp.core.design.KeptTypefaces
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeptTypefacesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun width(face: android.graphics.Typeface, text: String) = Paint().apply { typeface = face; textSize = 40f }.measureText(text)

    /** A crash of the performance run: text was measured with a typeface whose font file had been released. */
    @Test fun aTypefaceStaysUsableAfterTheCachesDroppedEverythingElse() {
        val axes = AksaraVisualPolicy.nativeBodyAxes
        val face = KeptTypefaces.cut(context, R.font.inter_variable, axes)
        val before = width(face, "Antara cahaya dan gelap 0")
        repeat(4) { round ->
            // More typefaces than any cache of the system holds, none of them kept.
            repeat(24) {
                val passing = Paint().apply { typeface = context.resources.getFont(R.font.inter_variable) }
                assertTrue(passing.setFontVariationSettings("'wght' ${100 + round * 24 + it}"))
                width(passing.typeface, "x$round$it")
            }
            Runtime.getRuntime().gc()
            System.runFinalization()
            // A text that was not measured before asks the font file itself.
            assertTrue(width(face, "Kucing $round membaca ${System.nanoTime()}") > 0f)
        }
        assertSame(face, KeptTypefaces.cut(context, R.font.inter_variable, axes))
        assertEquals(before, width(face, "Antara cahaya dan gelap 0"), 0f)
    }

    @Test fun composeGetsTheSameTypefaceWithTheAxesOfItsWeight() {
        fun resolve(weight: Int) = createFontFamilyResolver(context).resolve(FluidityTypography.body, FontWeight(weight)).value as android.graphics.Typeface
        assertSame(resolve(550), resolve(550))
        assertTrue("A heavier cut is wider", width(resolve(700), "Aksara") > width(resolve(400), "Aksara"))
    }
}
