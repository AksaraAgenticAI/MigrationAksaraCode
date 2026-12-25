package my.aksara.nativeapp.feature.card

import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.feature.library.EditorialMotif
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PoemCardTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val poem=CardContent((1..4).joinToString("\n\n"){s->(1..6).joinToString("\n"){"rangkap $s, baris $it yang cukup panjang"}},"Puisi Ujian",art=CardArt.Poem(1))

    @Test fun everyBackgroundAndShapeDrawsAFullPicture() {
        val quote=CardContent("Know thyself.",credit="Socrates\nPhaedrus",art=CardArt.Wisdom(EditorialMotif.COLUMNS,0xFF39424C))
        for(content in listOf(poem,quote,CardContent("Satu ayat sahaja.")))for(background in CardBackground.entries)for(shape in CardShape.entries) {
            val set=PoemCardPicture.compose(content,background,shape,null)
            assertTrue(set.pages.isNotEmpty());assertFalse(set.more)
            val picture=PoemCardPicture.draw(context,set,set.pages.lastIndex)
            assertEquals(shape.width,picture.width);assertEquals(shape.height,picture.height)
            // Opaque to the corners: nothing of the card is left unpainted.
            for(x in listOf(0,shape.width/2,shape.width-1))for(y in listOf(0,shape.height/2,shape.height-1))assertEquals(255,picture.getPixel(x,y) ushr 24)
            // The words are there: below the drawing at the top, some row has more than the background's one colour. Which
            // row depends on where the lines fall, and the middle one can lie between two of them.
            assertTrue("$background $shape",(shape.height/3 until shape.height*9/10 step 4).any{y->(0 until shape.width step 4).map{picture.getPixel(it,y)}.toSet().size>1})
            picture.recycle()
        }
    }
    @Test fun oneStanzaMakesASmallerSetThanTheWholePoem() {
        val whole=PoemCardPicture.compose(poem,CardBackground.KITTENS,CardShape.POST,null)
        val one=PoemCardPicture.compose(poem,CardBackground.KITTENS,CardShape.POST,2)
        assertTrue(whole.pages.size>1);assertTrue(one.pages.joinToString("\n").startsWith("rangkap 3"))
    }
    @Test fun sharingSendsReadableCopiesOfEveryCard():Unit=runBlocking {
        val set=PoemCardPicture.compose(poem,CardBackground.MIST,CardShape.POST,null)
        val chooser=PoemCardPicture.share(context,set)
        @Suppress("DEPRECATION") val intent=chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("image/png",intent.type)
        assertEquals(set.pages.size,intent.clipData!!.itemCount)
        val uris=(0 until intent.clipData!!.itemCount).map{intent.clipData!!.getItemAt(it).uri}
        uris.forEach{uri->context.contentResolver.openInputStream(uri)!!.use{assertEquals(1080,BitmapFactory.decodeStream(it)!!.width)}}
        assertEquals(Intent.ACTION_SEND,PoemCardPicture.shareIntent(listOf(Uri.parse("content://a/1"))).action)
        assertEquals(Intent.ACTION_SEND_MULTIPLE,PoemCardPicture.shareIntent(listOf(Uri.parse("content://a/1"),Uri.parse("content://a/2"))).action)
    }
    @Test fun theDialogPreparesACardAndFollowsTheChoices() {
        compose.setContent{PoemCardDialog(poem){}}
        fun ready()=compose.waitUntil(10_000){runCatching{compose.onNodeWithTag("card-save").assertIsEnabled()}.isSuccess}
        ready()
        compose.onNodeWithText("Post 1:1").performScrollTo().performClick()
        ready()
        compose.onNodeWithTag("card-preview").assertExists()
        compose.onNodeWithTag("card-share").assertIsEnabled()
    }
}
