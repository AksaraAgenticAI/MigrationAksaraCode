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
            "Ordinary Puzzles" to "Games & Logic"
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
        val logos=DashboardModules.all.map{it.artwork}
        assertTrue(logos.none{it==null})
        assertEquals(logos.size,logos.toSet().size)
        assertTrue(DashboardModules.all.none{it.id in setOf("video","office","learning","world")})
    }
    /** Each game is a row in the one Games card. */
    @Test fun gamesShareOneCard() {
        val games=DashboardModules.all.filter{it.category=="Games"}
        assertEquals(listOf("puzzles"),games.map{it.id})
        assertEquals("Games",DashboardModules.all.distinctBy{it.category}.last().category)
    }
    @Test fun noModuleHasTwoTargets() {
        assertTrue(DashboardModules.all.none{it.activity!=null&&it.route!=null})
    }
}
