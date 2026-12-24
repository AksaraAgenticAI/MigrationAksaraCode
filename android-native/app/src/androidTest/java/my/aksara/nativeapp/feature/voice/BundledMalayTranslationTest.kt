package my.aksara.nativeapp.feature.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BundledMalayTranslationTest {
    @Test fun packagedBothDirectionsTranslateWithoutRemoteProvisioning() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(BundledMalayTranslation.isPackaged(context))
        val ms = LocalVoiceTranslation.translate(context, "I love Malaysia.", "en", "ms") { error("Unexpected language pack preparation") }
        val en = LocalVoiceTranslation.translate(context, "Saya suka membaca buku.", "ms", "en") { error("Unexpected language pack preparation") }
        assertTrue(ms.isNotBlank() && !ms.equals("I love Malaysia.", true))
        assertTrue(en.isNotBlank() && !en.equals("Saya suka membaca buku.", true))
    }
}
