package my.aksara.nativeapp.feature.dashboard

import org.junit.Assert.*
import org.junit.Test

class DashboardModulesTest {
    @Test fun ownerOrderAndLabels() {
        assertEquals(listOf(
            "Mochy" to "Music Player","Stream" to "Videos & Channels",
            "Editor" to "Video Projects","Studio" to "Generative Media",
            "Today" to "Weather & Prayer","Crypto" to "Bitcoin & News","Browser" to "Explore the Web",
            "Warden" to "Network Protection","Gutenberg" to "Classic Books",
            "Philosophy" to "Words of Wisdom","Typewriter" to "Drafts & Pages",
            "Literature" to "Puisi Gaya Bebas",
            "Video" to "Timeline & Rendering","Office" to "Documents & Tables","Learning" to "Notes & Quizzes","World" to "Earthquakes"
        ),DashboardModules.all.map{it.primary to it.secondary})
    }
    @Test fun aModuleWithoutATargetHasNoCard() {
        val empty=DashboardModule("a","A","B","B","film")
        val missing=empty.copy(id="b",activity="x.Missing")
        val present=empty.copy(id="c",activity="x.Present")
        val route=empty.copy(id="d",route="studio")
        assertEquals(listOf("c","d"),availableModules(listOf(empty,missing,present,route)){it=="x.Present"}.map{it.id})
    }
    @Test fun everyCardHasItsOwnAksaraLogo() {
        val previous=DashboardModules.all.filterNot{it.route in DashboardModules.nativeWorkspaceRoutes}
        val logos=previous.map{it.artwork}
        assertTrue(logos.none{it==null})
        assertEquals(logos.size,logos.toSet().size)
        val workspaces=DashboardModules.all.filter{it.route in DashboardModules.nativeWorkspaceRoutes}
        assertEquals(listOf("video","office","learning","world"),workspaces.map{it.id})
        assertTrue(workspaces.all{it.artwork==null&&it.activity==null&&my.aksara.nativeapp.core.design.isKnownAksaraIcon(it.icon)})
        assertEquals(4,workspaces.map{it.icon}.toSet().size)
    }
    @Test fun noModuleHasTwoTargets() {
        assertTrue(DashboardModules.all.none{it.activity!=null&&it.route!=null})
    }
}
