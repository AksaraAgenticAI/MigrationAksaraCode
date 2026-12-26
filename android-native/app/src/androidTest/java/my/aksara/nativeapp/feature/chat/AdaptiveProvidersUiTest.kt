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

/** The thirteen provider rows and the Adaptive pages, on a real device. Fixtures only: no provider is contacted. */
class AdaptiveProvidersUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()
    private val context: Context get() = compose.activity.applicationContext
    private val store get() = context.getSharedPreferences("aksara_adaptive_pool_approval", Context.MODE_PRIVATE)
    private lateinit var kept: Map<String, *>
    private lateinit var theme: String

    @Before fun remember() { kept = store.all; theme = AksaraThemeState.theme; store.edit().clear().commit() }
    @After fun restore() {
        store.edit().clear().apply { kept.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Set<*> -> putStringSet(k, v.map { it.toString() }.toSet()) } } }.commit()
        compose.runOnUiThread { AksaraThemeState.set(theme) }
    }

    /** What the retired 8/13 choice left behind no longer matters; the separate privacy switch still does. */
    @Test fun aRecordedProviderChoiceIsIgnoredButContextSharingOffIsKept() {
        assertTrue(AdaptiveContextSharing.allowed(context))
        store.edit().putBoolean("ordinary_chat_pool_v1", false).putBoolean("direct_public_pool_v1", false)
            .putStringSet("adaptive_recipients_declined_v2", PublicProviderCatalog.ids).commit()
        assertFalse(AdaptiveContextSharing.allowed(context))
        scene("dark") { Column(Modifier.verticalScroll(rememberScrollState())) { for (id in PublicProviderCatalog.ids) ProviderHealthContent(ChatState(loaded = true), {}, expandedId = id, onExpandedChange = {}) } }
        for (text in listOf("Review Provider Access", "Allow All", "Keep Original", "Approval", "approve")) compose.onAllNodesWithText(text, substring = true).assertCountEquals(0)
    }

    private fun scene(name: String, content: @Composable BoxScope.() -> Unit) {
        compose.runOnUiThread { AksaraThemeState.set(name) }
        compose.setContent {
            val haze = remember { HazeState() }
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze))
            CompositionLocalProvider(LocalBackdrop provides haze) { Box(Modifier.fillMaxSize().padding(12.dp)) { content() } }
        }
        compose.waitForIdle()
    }
    private fun keep(name: String, bitmap: Bitmap) = File(context.getExternalFilesDir(null), "evidence").apply { mkdirs() }
        .let { d -> File(d, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    /** Where a node lies, also when the edge of the list cuts it off: scrolling to a name leaves the line under it outside. */
    private fun androidx.compose.ui.semantics.SemanticsNode.placed() = androidx.compose.ui.geometry.Rect(positionInRoot, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()))

    @Test fun everyProviderRowShowsItsMarkLabelAndStatusInEveryTheme() {
        val names = ProviderConnectionStatus.expected.map { ProviderIdentity.of(it)!!.name }
        assertEquals(13, names.size)
        scene("default") { AksaraGlassSurface(Modifier.fillMaxWidth().testTag("list"), radius = 28.dp, role = LiquidGlassRole.Modal) {
                Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) { ProviderHealthContent(ChatState(loaded = true), {}, expandedId = "", onExpandedChange = {}) } } }
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            for ((i, name) in names.withIndex()) {
                val row = compose.onNodeWithText(name, useUnmergedTree = true).performScrollTo().assertIsDisplayed().fetchSemanticsNode().placed()
                val access = compose.onAllNodesWithText(providerAccessLabel(ProviderConnectionStatus.expected[i]), substring = true, useUnmergedTree = true).fetchSemanticsNodes().map { it.placed() }
                assertTrue("$look $name: access under the name", access.any { kotlin.math.abs(it.left - row.left) < 2f && it.top >= row.bottom - 2f && it.top - row.bottom < 24f })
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
                compose.onNodeWithText(detail, substring = true).assertIsDisplayed()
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
                compose.onNodeWithText("Free Fallback", substring = true).assertIsDisplayed()
            }
        }
    }
}
