package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.PublicProviderCatalog
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The one approval for Adaptive's recipients and the thirteen provider rows, on a real device. Fixtures only: no provider is contacted. */
class AdaptivePoolUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()
    private val context: Context get() = compose.activity.applicationContext
    private val store get() = context.getSharedPreferences("aksara_adaptive_pool_approval", Context.MODE_PRIVATE)
    private lateinit var kept: Map<String, *>
    private lateinit var theme: String
    private val new = AdaptivePoolConsent.added

    @Before fun remember() { kept = store.all; theme = AksaraThemeState.theme; store.edit().clear().commit() }
    @After fun restore() {
        store.edit().clear().apply { kept.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Set<*> -> putStringSet(k, v.map { it.toString() }.toSet()) } } }.commit()
        compose.runOnUiThread { AksaraThemeState.set(theme) }
    }
    private fun approved() = PublicProviderCatalog.ids.filter { AdaptivePoolConsent.direct(context, it) }.toSet()

    @Test fun earlierApprovalsStandAndAreNeverExtendedSilently() {
        assertEquals(5, new.size)
        assertEquals(AdaptivePoolConsent.Decision.UNDECIDED, AdaptivePoolConsent.decision(context))
        assertEquals("Only the provider the original approval named", PublicProviderCatalog.previouslyApproved, approved())
        store.edit().putBoolean("ordinary_chat_pool_v1", true).commit()
        assertEquals("Approving the original pool is not an approval of new recipients", PublicProviderCatalog.previouslyApproved, approved())
        store.edit().putBoolean("direct_public_pool_v1", true).commit()
        assertEquals("The former switch was an approval of all five", AdaptivePoolConsent.Decision.ALL, AdaptivePoolConsent.decision(context))
        assertEquals(PublicProviderCatalog.ids, approved())
        store.edit().putBoolean("direct_public_pool_v1", false).commit()
        assertEquals("Switched off is an answer: not asked again", AdaptivePoolConsent.Decision.ORIGINAL, AdaptivePoolConsent.decision(context))
        store.edit().remove("direct_public_pool_v1").putStringSet("adaptive_recipients_v2", new.drop(1).toSet()).commit()
        assertEquals("A recipient that was never shown needs its own answer", AdaptivePoolConsent.Decision.UNDECIDED, AdaptivePoolConsent.decision(context))
        assertFalse(new.first() in approved())
    }

    private fun scene(name: String, content: @Composable BoxScope.() -> Unit) {
        compose.runOnUiThread { AksaraThemeState.set(name) }
        compose.setContent {
            val haze = remember { HazeState() }
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze), ocean = true)
            CompositionLocalProvider(LocalBackdrop provides haze) { Box(Modifier.fillMaxSize().padding(12.dp)) { content() } }
        }
        compose.waitForIdle()
    }
    private fun keep(name: String, bitmap: Bitmap) = File(context.getExternalFilesDir(null), "evidence").apply { mkdirs() }
        .let { d -> File(d, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    /** Leaving the review unanswered is not an answer, and it never extends the approval. */
    @Test fun closingTheReviewWithoutAnAnswerRecordsNothing() {
        scene("dark") { AdaptivePoolReview(true) }
        compose.onAllNodesWithText("Allow All 13").assertCountEquals(0)
        compose.onNodeWithText("Adaptive uses 8 of 13 providers.").assertIsDisplayed()
        compose.onNodeWithText("Review Provider Access").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Allow All 13").assertIsDisplayed()
        androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).pressBack(); compose.waitForIdle()
        compose.onAllNodesWithText("Allow All 13").assertCountEquals(0)
        assertEquals(AdaptivePoolConsent.Decision.UNDECIDED, AdaptivePoolConsent.decision(context))
        assertEquals(PublicProviderCatalog.previouslyApproved, approved())
    }

    @Test fun oneAnswerDecidesForAllThirteenAndCanBeWithdrawn() {
        var open by mutableStateOf(true)
        scene("dark") { AdaptivePoolReview(true); if (open) AdaptivePoolConfirmation { open = false } }
        for (id in new) compose.onAllNodesWithText(ProviderIdentity.of(id)!!.name, substring = true).onFirst().assertExists()
        compose.onNodeWithText("Allow All 13").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(PublicProviderCatalog.ids, approved()); assertFalse(open)
        compose.onNodeWithText("Adaptive uses 13 of 13 providers.").assertIsDisplayed()
        compose.onNodeWithText("Review Provider Access").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Keep Original 8").performClick(); compose.waitForIdle()
        assertEquals(PublicProviderCatalog.previouslyApproved, approved())
        assertEquals(AdaptivePoolConsent.Decision.ORIGINAL, AdaptivePoolConsent.decision(context))
        compose.onNodeWithText("Adaptive uses 8 of 13 providers.").assertIsDisplayed()
    }

    @Test fun everyProviderRowShowsItsMarkLabelAndStatusInEveryTheme() {
        val names = ProviderConnectionStatus.expected.map { ProviderIdentity.of(it)!!.name }
        assertEquals(13, names.size)
        scene("default") { AksaraGlassSurface(Modifier.fillMaxWidth().testTag("list"), radius = 28.dp, role = LiquidGlassRole.Modal) {
                Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) { ProviderHealthContent(ChatState(loaded = true), {}, expandedId = "", onExpandedChange = {}) } } }
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            for ((i, name) in names.withIndex()) {
                val row = compose.onNodeWithText(name, useUnmergedTree = true).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val access = compose.onAllNodesWithText(providerAccessLabel(ProviderConnectionStatus.expected[i]), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
                assertTrue("$look $name: inline label", access.any { it.left >= row.right && kotlin.math.abs(it.center.y - row.center.y) < 12f })
            }
            compose.onNodeWithText(names.first(), useUnmergedTree = true).performScrollTo(); compose.waitForIdle()
            keep("providers-$look", compose.onNodeWithTag("list").captureToImage().asAndroidBitmap())
        }
    }

    /** Android draws each mark across its own box; a path it misreads leaves a fragment in one corner. */
    @Test fun everyMarkIsDrawnWhole() {
        for (id in ProviderConnectionStatus.expected) {
            val asset = my.aksara.nativeapp.core.design.AksaraVectorIcons.drawables.getValue(humanisticProviderArtwork.getValue(id))
            val size = 96; val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            context.getDrawable(asset)!!.apply { setBounds(0, 0, size, size); draw(android.graphics.Canvas(bitmap)) }
            val inked = (0 until size).flatMap { x -> (0 until size).filter { y -> android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 60 }.map { x to it } }
            val width = inked.maxOf { it.first } - inked.minOf { it.first }; val height = inked.maxOf { it.second } - inked.minOf { it.second }
            assertTrue("$id covers ${width}x$height of $size", maxOf(width, height) > size * .75f && minOf(width, height) > size * .4f)
        }
    }

    /** The real selector panel over the wallpaper, page by page, in each theme. */
    @Test fun everyAdaptivePageFitsAndReturns() {
        scene("default") { Column(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth().padding(bottom = 60.dp).testTag("panel")) {
            ComposerThinkingPopover(ChatState(loaded = true, memoryEnabled = true), {}, {}, {}) } }
        val rows = AdaptiveMenuRoutes.groups.map { AdaptiveMenuRoutes.identity(it) }
        assertEquals(listOf("Alibaba" to "Cloud", "ChatGPT" to "Codex", "Aksara" to "Free Fallback", "Askesis" to "Dreaming Memory", "Thinking Mode" to "Routing"), rows)
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            val tops = rows.map { (name, detail) ->
                compose.onNodeWithText(detail).assertIsDisplayed()
                compose.onNodeWithText(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
            }
            assertEquals("Owner order", tops.sorted(), tops)
            keep("models-$look", compose.onRoot().captureToImage().asAndroidBitmap())
            compose.onNodeWithText("BYOK").performClick(); compose.waitForIdle()
            keep("byok-$look", compose.onRoot().captureToImage().asAndroidBitmap())
            compose.onNodeWithText("Adaptive").performClick(); compose.waitForIdle()
            for ((page, expected) in listOf("Alibaba" to "Incoming", "ChatGPT" to "ChatGPT Codex", "Aksara" to "Nara Router", "Askesis" to "E5-Small Retrieval", "Thinking Mode" to "Thinking Mode")) {
                compose.onNodeWithText(page).performClick(); compose.waitForIdle()
                compose.onNodeWithText(expected).assertExists()
                keep("page-${page.lowercase().replace(' ', '-')}-$look", compose.onRoot().captureToImage().asAndroidBitmap())
                compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
                compose.onNodeWithText("Free Fallback").assertIsDisplayed()
            }
        }
    }
}
