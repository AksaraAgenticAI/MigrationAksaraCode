package my.aksara.nativeapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

    @Test fun packagedHumanisticInkArtworkDecodesInColorWithTransparentBounds() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val assets = my.aksara.nativeapp.core.design.HumanisticArtwork.inkArtworkResources()
        assertEquals(92,assets.size)
        assets.forEach { (id,res) ->
            val bitmap = android.graphics.BitmapFactory.decodeResource(context.resources,res,
                android.graphics.BitmapFactory.Options().apply { inScaled=false; inPreferredConfig=Bitmap.Config.ARGB_8888 })
                ?: throw AssertionError("Cannot decode Humanistic artwork: $id")
            try {
                assertEquals(id,96,bitmap.width)
                assertEquals(id,96,bitmap.height)
                val pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                org.junit.Assert.assertTrue("$id lacks transparent bounds",pixels.any { Color.alpha(it)==0 })
                val visible=pixels.filter { Color.alpha(it)>=192 }
                org.junit.Assert.assertTrue("$id has no visible artwork",visible.isNotEmpty())
                val colored=visible.count {
                    val r=Color.red(it);val g=Color.green(it);val b=Color.blue(it)
                    val high=maxOf(r,g,b);val low=minOf(r,g,b)
                    high>=70 && high-low>=16 && !(b>r+35 && b>g+25)
                }
                org.junit.Assert.assertTrue("$id must contain colored, non-blue visible pixels",
                    colored>=visible.size*.95)
            } finally { bitmap.recycle() }
        }
    }

    @Test fun coldAndRestoredLaunchExposeChatImmediatelyWithoutComposeSplash() {
        compose.mainClock.autoAdvance = false
        var restored by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            androidx.compose.runtime.key(restored) {
                my.aksara.nativeapp.feature.splash.AksaraLaunchGate(
                    initialIntro = !restored, reducedMotion = false
                ) { my.aksara.nativeapp.core.design.AksaraText("Chatbox sedia") }
            }
        }
        compose.onNodeWithTag("aksara-splash-screen").assertDoesNotExist()
        compose.onNodeWithText("Chatbox sedia").assertIsDisplayed()
        compose.runOnIdle { restored = true }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("aksara-splash-screen").assertDoesNotExist()
        compose.onNodeWithText("Chatbox sedia").assertIsDisplayed()
    }

    @Test fun systemLaunchRetainsBrandedResourcesWithoutRetiredComposeArtwork() {
        compose.setContent { my.aksara.nativeapp.feature.splash.AksaraSplashContent() }
        compose.onNodeWithText("AKSARA").assertDoesNotExist()
        compose.onNodeWithText("ANTARA AKSARA DAN CODE").assertDoesNotExist()
        compose.onNodeWithTag("aksara-splash-screen").assertDoesNotExist()
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val theme = context.resources.newTheme().apply { applyStyle(R.style.Theme_Aksara_Launch,true) }
        val color = android.util.TypedValue()
        val icon = android.util.TypedValue()
        org.junit.Assert.assertTrue(theme.resolveAttribute(android.R.attr.windowSplashScreenBackground,color,true))
        assertEquals(context.getColor(R.color.aksara_launch_midnight),color.data)
        org.junit.Assert.assertTrue(theme.resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon,icon,true))
        assertEquals(R.drawable.aksara_launch_logo_inset,icon.resourceId)
    }

    @Test fun actualProviderIsAttachedToIndividualMessage() {
        compose.setContent {
            AksaraScreen(ChatState(messages = listOf(
                Message("u", "user", "Uji provider"),
                Message("a1", "assistant", "Jawapan pertama.", provider = "gemini", model = "fixture-gemini"),
                Message("a2", "assistant", "**Jawapan kedua.**", provider = "groq", model = "fixture-groq")
            ), loaded = true))
        }
        fun details(text: String, model: String) {
            compose.onNodeWithText(text, substring = true).performTouchInput { longClick() }
            compose.onNodeWithText("Details").performClick()
            compose.onNodeWithText(model).assertExists()
            compose.onNode(hasContentDescription("Back") or hasContentDescription("Kembali")).performClick()
        }
        details("Jawapan pertama.", "fixture-gemini")
        details("Jawapan kedua.", "fixture-groq")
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

    @Test fun attachmentProcessingDisablesComposerSend() {
        var submitted = false
        compose.setContent {
            AksaraScreen(ChatState(loaded=true),attachmentName="video.mp4",
                attachmentLoading=true,uploadStatus="Uploading attachment · 48%",
                onSend={submitted=true;true})
        }
        compose.onNodeWithTag("send-glass-button").assertIsNotEnabled()
        compose.runOnIdle { org.junit.Assert.assertFalse(submitted) }
    }

    @Test fun attachmentSheetUsesCurrentActionsAndRetainsDocumentPicker() {
        var picked = ""
        compose.setContent { AksaraScreen(ChatState(loaded = true),initialOverlay = "attachments",
            onPickAttachment = { picked = it }) }
        listOf("Camera Vision","Photos","Documents","Connector","Web Search","Smart Clipboard").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        listOf("Record Video","Video","Audio","Kod").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Documents").performClick()
        compose.runOnIdle { assertEquals("Dokumen",picked) }
    }

    @Test fun connectorOwnsSkillAndMcpDirectory() {
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        compose.onNodeWithText("Skills").assertDoesNotExist()
        compose.onNodeWithText("Connector").performClick()
        compose.onNodeWithText("Skill").assertExists()
        compose.onNodeWithText("MCP").assertExists()
        compose.onNodeWithText("Google Workspace").assertExists()
        compose.onNodeWithText("MCP Plugins").assertDoesNotExist()
    }

    @Test fun attachmentWebSearchOpensInformationalDialogWithoutSelector() {
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        compose.onNodeWithText("On").assertDoesNotExist()
        compose.onNodeWithText("Off").assertDoesNotExist()
        compose.onNodeWithText("Web Search").performClick()
        compose.onNodeWithText("Always available").assertExists()
        compose.onNodeWithText("Aksara searches the web when needed\nfor relevant, up-to-date information.").assertExists()
    }

    @Test fun attachmentHidesDedicatedRecordVideoShortcut() {
        compose.setContent { AksaraScreen(ChatState(loaded=true),initialOverlay="attachments") }
        compose.onNodeWithText("Record Video").assertDoesNotExist()
        compose.onNodeWithText("Camera Vision").assertExists()
    }

    @Test fun currentWelcomeStartersAndIdleComposer() {
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        listOf("Beyond the Code","Words of Wisdom","Puisi Gaya Bebas").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("The Coder Poet").assertDoesNotExist()
        compose.onNodeWithTag("thinking-glass-button").assertDoesNotExist()
        compose.onNodeWithTag("send-glass-button").assertDoesNotExist()
    }

    @Test fun composerThinkingLabelKeepsDraftAndExistingModeIds() {
        val selected = androidx.compose.runtime.mutableStateOf("cahaya")
        compose.setContent {
            AksaraScreen(ChatState(loaded=true,mode=selected.value),onMode={ selected.value=it })
        }
        val editor=compose.onNodeWithTag("input")
        editor.performClick().performTextInput("Draft retained")
        compose.onNodeWithTag("thinking-glass-button").performClick()
        compose.onNodeWithTag("thinking-provider-panel").assertIsDisplayed()
        compose.onNodeWithText("Adaptive").performClick()
        compose.onNode(hasText("Thinking Mode") or hasText("Mod Pemikiran")).performClick()
        compose.onNodeWithText("Deep Reasoning",substring=false).performClick()
        compose.runOnIdle { assertEquals("gelap",selected.value) }
        compose.onNode(hasContentDescription("Back") or hasContentDescription("Kembali")).performClick()
        editor.assertTextContains("Draft retained")
        compose.onNodeWithTag("send-glass-button").assertIsEnabled()
    }

    @Test fun oneProviderPanelOwnsThinkingNavigation() {
        compose.setContent {
            AksaraScreen(ChatState(loaded=true,mode="adaptive"),attachmentName="fixture.txt")
        }
        compose.onNodeWithTag("thinking-glass-button").performClick()
        compose.onNodeWithTag("thinking-provider-panel").assertIsDisplayed()
        compose.onNodeWithTag("thinking-mode-panel").assertDoesNotExist()
        compose.onNodeWithText("BYOK").assertExists()
        compose.onNodeWithText("Hybrid").assertDoesNotExist()
        compose.onNodeWithText("Adaptive").performClick()
        compose.onNode(hasText("Thinking Mode") or hasText("Mod Pemikiran")).performClick()
        listOf("Quick Thinking","Autonomous","Deep Reasoning").forEach {
            compose.onNodeWithText(it).assertExists()
        }
    }

    @Test fun smartComposerIdleAndTypingKeepVoiceAndConditionalSend() {
        compose.setContent { AksaraScreen(ChatState(loaded=true)) }
        val editor=compose.onNodeWithTag("input").assert(hasContentDescription("Write a message to Aksara"))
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
        fun openAndClose(description:String) {
            compose.onNodeWithContentDescription(description).performClick()
            compose.onNodeWithTag("aksara-glass-modal").assertExists()
            compose.onNodeWithText("×").assertDoesNotExist()
            compose.onNode(hasContentDescription("Back") or hasContentDescription("Kembali")).performClick()
            compose.onNodeWithTag("aksara-glass-modal").assertDoesNotExist()
        }
        openAndClose("Search")
        openAndClose("Settings")
        openAndClose("Aksara HUB")
    }

    @Test fun voicePreviewKeepsThreePrimaryActionsWithoutPttOrCcButtons() {
        compose.setContent {
            AksaraScreen(ChatState(loaded=true),initialOverlay="voice-fixture")
        }
        compose.onNode(hasContentDescription("End call") or hasContentDescription("Tamatkan sesi")).assertExists()
        compose.onNodeWithText("PTT").assertDoesNotExist()
        compose.onNodeWithText("PTT ON").assertDoesNotExist()
        compose.onNodeWithText("CC").assertDoesNotExist()
    }

    @Test fun searchHubAndMemoryManagementRemainSeparate() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasContentDescription("Search messages, titles or sessions") or hasContentDescription("Cari mesej, tajuk atau sesi")).assertExists()
        compose.onNode(hasText("New Chat") or hasText("Chat Baharu")).assertExists()
        compose.onNode(hasContentDescription("Back") or hasContentDescription("Kembali")).performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasText("Memory & Privacy") or hasText("Memori & Privasi")).performClick()
        compose.onNode(hasText("Session") or hasText("Sesi")).performClick()
        compose.onNode(hasText("Choose a session") or hasText("Pilih sesi")).assertDoesNotExist()
        compose.onNode(hasText("Open Session") or hasText("Buka sesi dipilih")).assertDoesNotExist()
        compose.onNode(hasText("Open all messages") or hasText("Buka semua mesej")).assertDoesNotExist()
        compose.onNodeWithText("Import JSON").assertExists()
        compose.onNode(hasText("Export All Sessions") or hasText("Eksport semua sesi")).assertExists()
    }

    @Test fun hubDoesNotExposeRetiredMainWebsiteEntry() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithContentDescription("Aksara HUB").performClick()
        compose.onNodeWithText("Aksara HUB").assertExists()
        compose.onNodeWithText("Main Website").assertDoesNotExist()
        compose.onNodeWithText("Laman Utama").assertDoesNotExist()
        compose.onNodeWithText("Browser").assertExists()
        compose.onNode(hasContentDescription("Back") or hasContentDescription("Kembali")).performClick()
        compose.onNodeWithTag("input").assertExists()
    }

    @Test fun composerRemainsFocusableAndHubHidesExperimentalEngines() {
        compose.setContent { AksaraScreen(ChatState(loaded = true)) }
        compose.onNodeWithTag("input").performClick().assertIsFocused()
        compose.onNodeWithContentDescription("Aksara HUB").performClick()
        listOf("Browser","Literature","Generate Image","Generate Video").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        listOf("Music Player","Video Editor","Image Generation","Game · Linux","Play Station","Main Website","Laman Utama","System Monitor","Security Lab").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }

}
