package my.aksara.nativeapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.platform.AttachmentReader
import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AttributionAndLiteUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()

    @Test fun cinematicSplashFinishesAndRestoredLaunchSkipsIt() {
        compose.mainClock.autoAdvance = false
        var restored by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            androidx.compose.runtime.key(restored) {
                my.aksara.nativeapp.feature.splash.AksaraLaunchGate(
                    initialIntro = !restored, reducedMotion = false
                ) { my.aksara.nativeapp.core.design.AksaraText("Chatbox sedia") }
            }
        }
        compose.onNodeWithTag("aksara-splash-screen").assertExists()
        compose.mainClock.advanceTimeBy(2400)
        compose.onNodeWithTag("aksara-splash-screen").assertDoesNotExist()
        compose.onNodeWithText("Chatbox sedia").assertIsDisplayed()
        compose.runOnIdle { restored = true }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("aksara-splash-screen").assertDoesNotExist()
    }

    @Test fun lockedSplashIdentityAndDarkLaunchResources() {
        compose.setContent { my.aksara.nativeapp.feature.splash.AksaraSplashContent() }
        compose.onNodeWithText("AKSARA A.I.").assertIsDisplayed()
        compose.onNodeWithText("ANTARA AKSARA DAN CODE").assertIsDisplayed()
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val theme = context.resources.newTheme().apply { applyStyle(R.style.Theme_Aksara_Launch,true) }
        val color = android.util.TypedValue()
        org.junit.Assert.assertTrue(theme.resolveAttribute(android.R.attr.windowSplashScreenBackground,color,true))
        assertEquals(0xFF03040C.toInt(),color.data)
        val out = java.io.File(context.getExternalFilesDir(null),"visual").apply { mkdirs() }
        compose.waitForIdle()
        // Capture this rendered Compose surface, rather than the previous SurfaceFlinger frame.
        val bitmap = compose.onNodeWithTag("aksara-splash-screen").captureToImage().asAndroidBitmap()
        val colors = mutableSetOf<Int>()
        for (y in 0 until bitmap.height step 8) for (x in 0 until bitmap.width step 8) {
            colors.add(bitmap.getPixel(x,y))
        }
        org.junit.Assert.assertTrue("Splash evidence must contain rendered artwork",colors.size > 16)
        java.io.File(out,"ui-polish-v2-splash.png").outputStream().use {
            org.junit.Assert.assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    }

    @Test fun actualProviderIsAttachedToIndividualMessage() {
        compose.setContent {
            AksaraScreen(ChatState(messages = listOf(
                Message("u", "user", "Uji provider"),
                Message("a1", "assistant", "Jawapan Gemini.", provider = "gemini"),
                Message("a2", "assistant", "Jawapan Groq.", provider = "groq"),
                Message("a3", "assistant", "Belum diketahui.")
            ), loaded = true))
        }
        compose.onNodeWithText("Gemini").assertExists()
        compose.onNodeWithText("Groq").assertExists()
        compose.onNodeWithText("Belum disahkan").assertExists()
        compose.onNodeWithContentDescription("Code Engine").assertDoesNotExist()
        compose.onNodeWithContentDescription("Terminal").assertDoesNotExist()
    }

    @Test fun attachmentAloneEnablesSubmitAndGeneratesRealRequest() {
        var submitted = ""
        compose.setContent {
            AksaraScreen(ChatState(loaded = true),attachmentName = "gambar.jpg",
                onSend = { submitted = it; true })
        }
        compose.onNodeWithContentDescription("Hantar soalan").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Sila analisis kandungan lampiran ini.",submitted) }
    }

    @Test fun oversizedCameraImageIsCompressedForActualInlineUpload() {
        val bitmap=Bitmap.createBitmap(1600,1600,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(1600*1600)
        var seed=0x12345678
        for (i in pixels.indices) {
            seed=seed xor (seed shl 13)
            seed=seed xor (seed ushr 17)
            seed=seed xor (seed shl 5)
            pixels[i]=Color.rgb(seed and 255,(seed ushr 8) and 255,(seed ushr 16) and 255)
        }
        bitmap.setPixels(pixels,0,1600,0,0,1600,1600)
        val raw=ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG,100,raw)
        bitmap.recycle()
        org.junit.Assert.assertTrue(raw.size()>3_600_000)
        val (mime,compressed)=AttachmentReader.prepareImage(raw.toByteArray(),"image/png")
        assertEquals("image/jpeg",mime)
        org.junit.Assert.assertTrue(compressed.size <= 3_600_000)
        org.junit.Assert.assertNotNull(android.graphics.BitmapFactory.decodeByteArray(compressed,0,compressed.size))
    }

    @Test fun uploadProgressDisablesSendAndAllowsCancellation() {
        var stopped=false
        compose.setContent {
            AksaraScreen(ChatState(loaded=true),attachmentName="video.mp4",
                attachmentLoading=true,uploadStatus="Muat naik video.mp4: 48%",
                onCancelUpload={stopped=true})
        }
        compose.onNodeWithText("Muat naik video.mp4: 48%").assertExists()
        compose.onNodeWithContentDescription("Hantar soalan").assertIsNotEnabled()
        compose.onNodeWithText("Batal").performClick()
        compose.runOnIdle { org.junit.Assert.assertTrue(stopped) }
    }

    @Test fun pickerIsNotShownAsCodeTool() {
        compose.setContent { AksaraScreen(ChatState(loaded = true),initialOverlay = "attachments") }
        compose.onNodeWithText("Foto").assertExists()
        compose.onNodeWithText("Video").assertExists()
        compose.onNodeWithText("Dokumen").assertExists()
        compose.onNodeWithText("Audio").assertExists()
        compose.onNodeWithText("Kod").assertDoesNotExist()
        compose.onNodeWithText("Dokumen teks sehingga 100 KB", substring = true).assertDoesNotExist()
    }

    @Test fun onlySiapaAkuIsShownAsTheWelcomeStarter() {
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        compose.onNodeWithText("Siapa Aku").assertExists()
        compose.onNodeWithText("The Coder Poet").assertDoesNotExist()
        compose.onNodeWithTag("thinking-glass-button").assertDoesNotExist()
        compose.onNodeWithTag("send-glass-button").assertDoesNotExist()
        compose.onNodeWithText("Tanya atau lampirkan fail").assertDoesNotExist()
    }


    @Test fun composerThinkingLabelKeepsEditorAndExistingModeIds() {
        val selected = androidx.compose.runtime.mutableStateOf("cahaya")
        compose.setContent {
            AksaraScreen(ChatState(loaded=true,mode=selected.value),onMode={ selected.value=it })
        }
        val editor=compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I")
        compose.onNodeWithTag("thinking-glass-button").assertDoesNotExist()
        editor.performClick().assertIsFocused()
        editor.performTextInput("Draft retained")
        compose.onNodeWithTag("thinking-glass-button").assertExists().performClick()
        compose.onNodeWithText("Deep Reasoning",substring=false).performClick()
        compose.runOnIdle { assertEquals("gelap",selected.value) }
        editor.assertIsFocused()
        compose.onNodeWithTag("thinking-glass-button").assert(
            androidx.compose.ui.test.SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription,"Deep Reasoning · Sedia"))
        compose.onNodeWithTag("send-glass-button").assertIsEnabled()
    }

    @Test fun thinkingAndProviderPanelsRemainAboveSuggestions() {
        compose.setContent {
            AksaraScreen(ChatState(loaded=true,mode="adaptive"),attachmentName="fixture.txt")
        }
        compose.onNodeWithTag("thinking-glass-button").performClick()
        compose.onNodeWithTag("thinking-mode-panel").assertIsDisplayed()
        compose.onNodeWithTag("thinking-provider-panel").assertIsDisplayed()
        compose.onNodeWithText("BYOK").assertExists()
        compose.onNodeWithText("Hybrid").assertExists()
        compose.onNodeWithText("Automatically adjusts reasoning depth.").assertDoesNotExist()
        val thinking=compose.onNodeWithTag("thinking-mode-panel").fetchSemanticsNode().boundsInRoot
        val provider=compose.onNodeWithTag("thinking-provider-panel").fetchSemanticsNode().boundsInRoot
        val suggestions=compose.onNodeWithTag("thinking-suggestion-row").fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Thinking and provider must be visually separated",thinking.bottom<=provider.top)
        org.junit.Assert.assertTrue("Provider must not overlap suggestions",provider.bottom<=suggestions.top)
    }

    @Test fun smartComposerIdleAndTypingKeepVoiceAndConditionalSend() {
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        val editor=compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I")
        compose.onNodeWithTag("thinking-glass-button").assertDoesNotExist()
        compose.onNodeWithTag("send-glass-button").assertDoesNotExist()
        compose.onNodeWithTag("voice-composer-button").assertExists()
        editor.performClick().assertIsFocused()
        compose.onNodeWithTag("thinking-glass-button").assertExists()
        compose.onNodeWithTag("send-glass-button").assertDoesNotExist()
        editor.performTextInput("First line\nSecond line")
        compose.onNodeWithTag("send-glass-button").assertIsEnabled()
        editor.performTextClearance()
        compose.onNodeWithTag("send-glass-button").assertDoesNotExist()
        editor.assertIsFocused()
    }

    @Test fun nativeMenusUseSharedLiquidGlassModalChrome() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Carian, sesi dan memori").performClick()
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        compose.onNodeWithText("×").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        compose.onNodeWithText("Buka Voice & pilih peranti").assertDoesNotExist()
        compose.onNodeWithText("×").performClick()
        compose.onNodeWithContentDescription("Explore").performClick()
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
        compose.onNodeWithText("×").performClick()
        compose.onNodeWithContentDescription("Connection").performClick()
        compose.onNodeWithTag("aksara-glass-modal").assertExists()
    }

    @Test fun voicePreviewKeepsThreePrimaryActionsWithoutPttOrCcButtons() {
        compose.setContent {
            AksaraScreen(ChatState(loaded=true),initialOverlay="voice-fixture")
        }
        compose.onNodeWithContentDescription("Tamatkan sesi").assertExists()
        compose.onNodeWithText("PTT").assertDoesNotExist()
        compose.onNodeWithText("PTT ON").assertDoesNotExist()
        compose.onNodeWithText("CC").assertDoesNotExist()
    }

    @Test fun searchHubContainsMessagesSessionsAndMemory() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Carian, sesi dan memori").performClick()
        compose.onNodeWithText("Cari Mesej").assertExists()
        compose.onNodeWithText("Sesi & Sejarah").assertExists()
        compose.onNodeWithText("Memori").assertExists()
        compose.onNodeWithText("Sesi & Sejarah").performClick()
        compose.onNodeWithText("Import JSON").assertExists()
        compose.onNodeWithText("Memori").performClick()
        compose.onNodeWithText("Urus Memori & Privasi dalam Tetapan").assertExists()
    }

    @Test fun externalHomeRequiresConfirmationAndCancelStaysInApp() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Explore").performClick()
        compose.onNodeWithText("Laman Utama").performClick()
        compose.onNodeWithText("Buka Laman Utama?").assertExists()
        compose.onNodeWithText("Anda akan dibawa keluar", substring = true).assertExists()
        compose.onNodeWithText("Batal").performClick()
        compose.onNodeWithText("Buka Laman Utama?").assertDoesNotExist()
    }

    @Test fun composerRemainsFocusableAndPortalHidesExperimentalEngines() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Tulis mesej untuk Aksara A.I.").performClick().assertIsFocused()
        compose.onNodeWithContentDescription("Explore").performClick()
        compose.onNodeWithText("Explore").assertExists()
        compose.onNodeWithText("Game · Linux").assertDoesNotExist()
        compose.onNodeWithText("Laman Utama").assertExists()
        compose.onNodeWithText("Image Generation").assertExists()
        compose.onNodeWithText("Sastera").assertExists()
        compose.onNodeWithText("Prestasi A.I.").assertDoesNotExist()
        compose.onNodeWithText("Sesi & Sejarah").assertDoesNotExist()
        compose.onNodeWithText("Settings").assertDoesNotExist()
        compose.onNodeWithText("Security Lab").assertDoesNotExist()
        compose.onNodeWithText("Pengetahuan & Rujukan").assertDoesNotExist()
        compose.onNodeWithText("Privasi & Tetapan").assertDoesNotExist()
    }
}
