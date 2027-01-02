package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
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
import my.aksara.nativeapp.feature.core.WorkspaceDirectory
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The eleven provider rows and the Adaptive pages, on a real device. Fixtures only: no provider is contacted. */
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
        assertEquals(11, names.size)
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

    /** What is left of ILMU, from a fixture: a name, a share, a bar and when it starts again. No ringgit. */
    @Test fun usageShowsWhatIsLeftInEveryTheme() {
        val usage = IlmuUsage(IlmuUsage.Share(82, 59_000), IlmuUsage.Share(9, 345_000), 0, paid = false, week = IlmuUsage.Share(40, 200_000))
        scene("default") { Column(Modifier.fillMaxWidth().testTag("usage")) { IlmuUsageBars(IlmuConnection("ready", usage)) } }
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            for (text in listOf("ILMU credit used up, Claw Free answers", "Today", "82% left", "Resets in 17 hr", "This Week", "40% left", "Resets in 3 days", "This Month", "9% left", "Resets in 4 days", "Claw Free", "Used up"))
                compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            compose.onAllNodesWithText("RM", substring = true, useUnmergedTree = true).assertCountEquals(0)
            keep("usage-$look", compose.onRoot().captureToImage().asAndroidBitmap())
        }
    }

    /** The week of everybody, from a fixture: names and counts only, and a phone count is an estimate. */
    @Test fun theWeekOfEverybodyIsReadableInEveryTheme() {
        val usage = PublicUsage(java.time.LocalDate.parse("2026-12-28"), listOf(PublicUsage.Row(PublicUsage.Kind.PHONES, 320, null),
            PublicUsage.Row(PublicUsage.Kind.ANSWERS, 4100, 52000, 3900), PublicUsage.Row(PublicUsage.Kind.PICTURES, 90, 90)))
        scene("default") { Column(Modifier.fillMaxWidth().testTag("public-usage")) { PublicUsageCounts(usage) } }
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            for (text in listOf("All Aksara Users", "28 Dec – 3 Jan", "Phones", "≈ 320", "Answers", "4,100", "Last week · 3,900", "52,000 in all", "Pictures", "90", "90 in all"))
                compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("Speech", useUnmergedTree = true).assertDoesNotExist()
            keep("public-usage-$look", compose.onRoot().captureToImage().asAndroidBitmap())
        }
    }

    /** Core owns provider pages over the wallpaper; all details return to the directory. */
    /** A model row of Core: the first card of the Journal below is also named Aksara. */
    private fun modelRow(name: String) = hasText(name) and !hasAnyAncestor(hasTestTag("journal-latest-change"))
    @Test fun everyAdaptivePageFitsAndReturns() {
        scene("default") { WorkspaceDirectory(WorkspaceDestination.CORE,ChatState(loaded=true,memoryEnabled=true)) }
        val rows = AdaptiveMenuRoutes.groups.map { AdaptiveMenuRoutes.identity(it) }
        assertEquals(listOf("ILMU" to "YTL AI Labs", "Aksara" to "Free Fallback", "Askesis" to "On-Device LLM", "E5-Small" to "Semantic Retrieval"), rows)
        for (look in listOf("light", "dark", "default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            val tops = rows.map { (name, detail) ->
                val row = compose.onNode(modelRow(name), useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                // The secondary words follow the name on the same line, and are smaller.
                detail.let {
                    val line = compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    assertTrue("$name: $it", line.left >= row.right && line.height < row.height && line.top >= row.top && line.bottom <= row.bottom + 2f)
                }
                row.top
            }
            assertEquals("Owner order", tops.sorted(), tops)
            keep("models-$look", compose.onRoot().captureToImage().asAndroidBitmap())
            for (retired in listOf("Alibaba", "ChatGPT", "Adaptive", "BYOK", "Incoming")) compose.onAllNodesWithText(retired).assertCountEquals(0)
            for ((row, page, expected) in listOf(Triple("ILMU", "ILMU", "ILMU"), Triple("Aksara", "Aksara Free Fallback", "Nara Router"),
                Triple("Askesis", "Askesis", "135M Instruct"), Triple("E5-Small", "E5-Small", "E5-Small Retrieval"))) {
                compose.onNode(modelRow(row)).performClick(); compose.waitForIdle()
                compose.onNodeWithText(expected,substring=expected=="135M Instruct").assertExists()
                // The header holds the only control, and only where a live reading is shown.
                compose.onAllNodesWithContentDescription("Refresh").assertCountEquals(if (page in listOf("ILMU", "Aksara Free Fallback")) 1 else 0)
                compose.onAllNodesWithText("Refresh").assertCountEquals(0)
                keep("page-${page.lowercase().replace(' ', '-')}-$look", compose.onRoot().captureToImage().asAndroidBitmap())
                if (page == "Aksara Free Fallback") {
                    // The owner's own keys are one step behind Free Fallback, and Back returns there.
                    compose.onNodeWithText("BYOK").performScrollTo().performClick(); compose.waitForIdle()
                    compose.onNodeWithText("OpenRouter").assertExists()
                    keep("byok-$look", compose.onRoot().captureToImage().asAndroidBitmap())
                    compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
                    compose.onNodeWithText("Nara Router").assertExists()
                }
                compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
                compose.onNodeWithText("Free Fallback", useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithText("Thinking Mode").assertDoesNotExist()
            }
        }
    }

    @Test fun editorialJournalStatusFollowsTheNameInEveryThemeEvenInNarrowCards() {
        // Read before the scene: effects of this rule go on in the thread that read the file, not in the main thread as in the
        // app, and a list that is written there while the grid is laid out never reaches it.
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val inventory=kotlinx.coroutines.runBlocking { OpenSourceInventory.load(context) }
        lateinit var shown:OpenSourceJournalState
        scene("default") {
            val journal=rememberOpenSourceJournal();shown=journal
            LazyVerticalGrid(GridCells.Fixed(1),Modifier.width(280.dp).testTag("journal")) { openSourceJournal(journal,{}) {} }
        }
        assertTrue("the build wrote every list",OpenSourceList.entries.all{(inventory.counts[it]?:0)>0})
        // The Journal asks for the same lists by itself, and its cards exist only after that.
        compose.waitUntil(30_000) { shown.inventory!=null }; compose.waitForIdle()
        val entries=inventory.apps.map{it.name to ("Integrated" to "Diintegrasi")}+
            listOf("CoinGecko" to ("Reference" to "Rujukan"),"Securities Commission Malaysia" to ("Reference" to "Rujukan"))
        for(look in listOf("light","dark","default")) {
            compose.runOnUiThread { AksaraThemeState.set(look) }; compose.waitForIdle()
            for((name,status) in entries) {
                compose.onNodeWithTag("journal").performScrollToNode(hasAnyDescendant(hasText(name)) or hasText(name))
                val primary=compose.onNodeWithText(name,useUnmergedTree=true)
                    .assertIsDisplayed().fetchSemanticsNode().placed()
                val bounds=compose.onNodeWithTag("journal").fetchSemanticsNode().placed()
                val labels=compose.onAllNodes(hasText(status.first) or hasText(status.second),useUnmergedTree=true).fetchSemanticsNodes().map{it.placed()}
                assertTrue("$look $name: primary and status share a row within the card",
                    labels.any{it.left>=primary.right-1f && it.right<=bounds.right+1f &&
                        it.top>=primary.top-2f && it.top<primary.bottom && it.height<=primary.height})
            }
            compose.onNodeWithTag("journal").performScrollToNode(hasAnyDescendant(hasText("Mochy")) or hasText("Mochy"))
            keep("journal-inline-$look",compose.onNodeWithTag("journal").captureToImage().asAndroidBitmap())
        }
    }

    @Test fun composerShowsOnlyThinkingStrategiesInEveryTheme(){
        var mode by mutableStateOf("adaptive")
        var dismissed by mutableIntStateOf(0)
        scene("dark"){Column(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth().padding(bottom=60.dp)){
            ComposerThinkingPopover(ChatState(loaded=true,mode=mode),onDismiss={dismissed++},onMode={mode=it})
        }}
        for(look in listOf("light","dark","default")){
            compose.runOnUiThread { AksaraThemeState.set(look) };compose.waitForIdle()
            compose.onNodeWithTag("thinking-mode-panel").assertIsDisplayed()
            for(label in listOf("Quick Thinking","Autonomous","Deep Reasoning"))
                compose.onNodeWithText(label).assertIsDisplayed()
            for(label in listOf("AI Models","ILMU","Aksara","Askesis","E5-Small","BYOK"))
                compose.onNodeWithText(label).assertDoesNotExist()
            keep("composer-mode-$look",compose.onRoot().captureToImage().asAndroidBitmap())
        }
        compose.onNodeWithText("Deep Reasoning").performClick()
        compose.runOnIdle{assertEquals("gelap",mode);assertEquals(1,dismissed)}
    }

}
