package my.aksara.nativeapp.feature.chat

import java.time.LocalDate
import my.aksara.nativeapp.feature.today.TodayCommit
import org.junit.Assert.*
import org.junit.Test

class OpenSourceJournalTest {
    private fun app(name:String,source:String,license:String)=OpenSourceComponent(name,"Somebody",license,source,"apps","What it does.","Apa yang dibuat.")

    @Test fun repositoryIdentityComesFromPinnedSourceUrl() {
        assertEquals("TeamNewPipe" to "NewPipe",
            journalRepository("https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f"))
        assertNull(journalRepository("https://www.coingecko.com/"))
    }
    @Test fun refreshVerifiesLicenceAndUrlOnly() {
        val stream=app("Stream","https://github.com/TeamNewPipe/NewPipe/tree/da0f329abcd316aa57122bc96034376ab0a8926f","GPL-3.0-or-later")
        assertTrue(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe","GPL-3.0"))
        assertTrue(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe/","GPL-3.0-or-later"))
        assertFalse(journalVerified(stream,"https://github.com/TeamNewPipe/Renamed","GPL-3.0"))
        assertFalse(journalVerified(stream,"https://github.com/TeamNewPipe/NewPipe","MIT"))
        assertFalse(journalVerified(stream,null,null))
        assertTrue(journalVerified(app("Browser","https://github.com/anthonycr/Lightning-Browser","MPL-2.0"),"https://github.com/anthonycr/Lightning-Browser","MPL-2.0"))
    }
    @Test fun theInventoryOfTheBuildIsReadAsItIsWritten() {
        val read=OpenSourceInventory.parse("""{"components":[
            {"name":"Stream","version":null,"licence":"GPL-3.0-or-later","source":"https://github.com/a/b","group":"apps","by":"A","en":"Video.","ms":"Video."},
            {"name":"uv","version":"0.13.5","licence":"MIT","source":"https://github.com/astral-sh/uv","group":"workstation","by":"Astral","en":"Installs.","ms":"Memasang."}],
            "references":[{"name":"X","by":"API","source":"https://x.my/","en":"Data.","ms":"Data."}],
            "examined":{"date":"2026-12-25"},"counts":{"libraries":3,"ubuntu":700}}""")
        assertEquals(listOf("Stream"),read.apps.map{it.name});assertEquals("",read.apps.single().version)
        assertEquals("0.13.5",read.group("workstation").single().version);assertEquals("API",read.references.single().origin)
        assertEquals(700,read.counts[OpenSourceList.UBUNTU]);assertEquals("a list the build did not write is empty",0,read.counts[OpenSourceList.PARTS])
        assertEquals(LocalDate.of(2026,12,25),read.examined)
    }
    @Test fun aLongListKeepsEveryRowAndLeavesOutEmptyCells() {
        val rows=OpenSourceInventory.entries("okio\t3.9\tApache-2.0\t\nserde\t1.0\tMIT OR Apache-2.0\tWarden\n\nplain\n")
        assertEquals(listOf("okio","serde","plain"),rows.map{it.name})
        assertEquals("3.9 · Apache-2.0",rows[0].detail);assertEquals("1.0 · MIT OR Apache-2.0 · Warden",rows[1].detail);assertEquals("",rows[2].detail)
    }
    private fun commit(release:String)=TodayCommit("abc123","Fix the beat\n\nMore words","","","",null,null,null,null,null,releaseApk=release)
    @Test fun theLatestChangeSaysWhetherThisAppHasIt() {
        val commit=commit(release="Lulus")
        assertEquals("Installed",latestChange(commit,"ABC123").status.first)
        assertEquals("Released",latestChange(commit,"other").status.first)
        assertEquals("Not released yet",latestChange(commit(release="Tiada"),"other").status.first)
        assertEquals("Fix the beat",latestChange(commit,"x").text);assertTrue(latestChange(commit,"x").url.startsWith("https://github.com/"))
    }
}
