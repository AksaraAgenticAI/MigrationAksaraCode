package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.core.linux.CortexDoctorHealth.Mode
import my.aksara.nativeapp.core.linux.CortexDoctorHealth.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CortexDoctorHealthTest {
    /** Lines as the guest writes them: every section closed by its "@end". */
    private fun closed(lines:List<String>):List<String> {
        val out=mutableListOf<String>(); var open:String?=null
        for(line in lines) {
            if(line.startsWith("@section ")){open?.let{out+="@end $it"};open=line.removePrefix("@section ")}
            out+=line
        }
        open?.let{out+="@end $it"}
        return out
    }
    private fun report(vararg lines:String,mode:Mode=Mode.FULL) = CortexDoctorHealth.parse(mode,closed(lines.toList()),0)
    private val allSections=CortexDoctorHealth.CATEGORIES.flatMap{listOf("@section $it","[PASS] $it probe (required): ok")}
    private fun CortexDoctorHealth.Report.status(name:String) = categories.first{it.name==name}.status

    @Test fun networkWithDnsAndHttpsEvidenceIsPassedNotLimited() {
        // The device report that read "Limited / observed": DNS passed and github.com answered HTTP 200.
        val health=report("@section Network",
            "[PASS] DNS (required): github.com resolves",
            "[PASS] HTTPS (required): github.com answered HTTP 200 over TLS")
        assertEquals(Status.PASSED,health.status("Network"))
    }

    @Test fun agentsWhoseLauncherRanAndDependenciesPassAreVerified() {
        val health=report("@section Agent Dependencies",
            "[PASS] OpenCode (optional): launcher runs (version check); inference needs a provider and is not run by Doctor",
            "[PASS] Hermes (optional): launcher runs (version check); inference needs a provider and is not run by Doctor",
            "[PASS] OpenCode -> curl -> curl (ii  8.18.0-1)",
            "[PASS] Hermes -> rg -> ripgrep (ii  14.1.1-1)")
        assertEquals(Status.PASSED,health.status("Agent Dependencies"))
    }

    @Test fun installedButUntestedIsNeverPassed() {
        val health=report("@section Agent Dependencies",
            "[PASS] OpenCode -> curl -> curl (ii  8.18.0-1)",
            "[NOT TESTED] Hermes (optional): installed; the launcher runs in Full mode")
        val category=health.categories.first{it.name=="Agent Dependencies"}
        assertEquals(Status.NOT_TESTED,category.status)
        assertEquals("Hermes: installed; the launcher runs in Full mode",category.reason)
        // The older presence-only tag of the same scripts means the same thing.
        assertEquals(Status.NOT_TESTED,CortexDoctorHealth.evidence("[FOUND] git present (not execution tested)")!!.status)
    }

    @Test fun failureWinsAndCarriesItsConciseReason() {
        val health=report("@section Runtime",
            "[PASS] Runtime filesystem (required): write, append, rename, symlink, chmod +x, execute, remove",
            "[FAIL] Runtime PTY (optional): termios (stty size): stty printed no size",
            "[LIMITED] Guest/host path translation (required): CORTEX_ROOT unset")
        val runtime=health.categories.first{it.name=="Runtime"}
        assertEquals(Status.FAILED,runtime.status)
        assertEquals("Runtime PTY: termios (stty size): stty printed no size",runtime.reason)
        assertEquals(3,runtime.evidence.size)
    }

    @Test fun limitedAndDegradedAreLimitedWithTheirReason() {
        val health=report("@section Python Environment",
            "[DEGRADED] Python 3 (required): runs (files, hashlib, subprocess, sqlite3) but venv failed: timed out")
        assertEquals(Status.LIMITED,health.status("Python Environment"))
        assertTrue(health.categories.first{it.name=="Python Environment"}.reason.contains("venv failed"))
    }

    @Test fun optionalNotInstalledDoesNotLowerPassingCategoryButRequiredDoes() {
        val tools=report("@section Developer Tools",
            "[PASS] Git (required): init, commit, object read",
            "[NOT INSTALLED] SQLite CLI (optional)")
        assertEquals(Status.PASSED,tools.status("Developer Tools"))
        val python=report("@section Python Environment","[NOT INSTALLED] Python 3 (required)")
        assertEquals(Status.NOT_INSTALLED,python.status("Python Environment"))
        val agents=report("@section Agent Dependencies","[NOT INSTALLED] OpenCode (optional)","[NOT INSTALLED] Hermes (optional)")
        assertEquals(Status.NOT_INSTALLED,agents.status("Agent Dependencies"))
    }

    @Test fun quickModeNetworkAndMissingSectionsAreNotTested() {
        val health=report("@section Network","[NOT TESTED] Network (optional): uses the internet; runs in Full mode",mode=Mode.QUICK)
        assertEquals(Status.NOT_TESTED,health.status("Network"))
        assertEquals(Status.NOT_TESTED,health.status("Runtime"))
        assertEquals(CortexDoctorHealth.CATEGORIES,health.categories.map{it.name})
    }

    @Test fun categoriesComeOnlyFromSectionHeadersNeverFromLabelWords() {
        // A "Python" probe inside the Runtime section stays in Runtime; lines before any section and unknown sections
        // are ignored rather than guessed into a category.
        val health=report("[PASS] stray line before sections",
            "@section Runtime","[PASS] Python subprocess -> Bash (required): ok",
            "@section Unknown","[FAIL] Something (required): nope")
        assertEquals(1,health.categories.first{it.name=="Runtime"}.evidence.size)
        assertTrue(health.categories.filter{it.name!="Runtime"}.all{it.evidence.isEmpty()})
    }

    @Test fun evidenceParsesNeedDetailExitCodesAndLegacyTags() {
        val c=CortexDoctorHealth.evidence("[PASS] C (GCC) (optional): compile, link, execute")!!
        assertEquals("C (GCC)",c.label); assertEquals(false,c.required); assertEquals("compile, link, execute",c.detail)
        val old=CortexDoctorHealth.evidence("[FAIL 2] C link")!!
        assertEquals(Status.FAILED,old.status); assertEquals("C link",old.label); assertNull(old.required)
        val dependency=CortexDoctorHealth.evidence("[MISSING/DEGRADED] Hermes -> rg -> ripgrep (not registered): binary missing")!!
        assertEquals(Status.FAILED,dependency.status); assertEquals("binary missing",dependency.detail)
        assertEquals(Status.NOT_INSTALLED,CortexDoctorHealth.evidence("[MISSING] GCC")!!.status)
        assertNull(CortexDoctorHealth.evidence("Summary: PASS 3 · FAIL 0"))
        assertNull(CortexDoctorHealth.evidence("[RECOVERY] opencode: unchanged"))
    }

    @Test fun inventoryOfTenPassingDependenciesCountsTen() {
        val lines=(1..10).map{"[PASS] Capability$it -> cmd$it -> pkg$it (ii  1.0)"}+"Doctor completed."
        val inventory=CortexDoctorHealth.inventory(lines)
        assertEquals(10,inventory.size)
        assertTrue(inventory.all{it.status==Status.PASSED})
    }

    @Test fun aCompleteRunNeedsEverySectionClosedAndANormalExit() {
        val passing=CortexDoctorHealth.parse(Mode.FULL,closed(allSections),0)
        assertTrue(passing.complete); assertNull(passing.problem)
        assertTrue(passing.categories.all{it.status==Status.PASSED&&it.finished})
        // Exit 1 is a finished run that reported a failure.
        assertTrue(CortexDoctorHealth.parse(Mode.FULL,closed(allSections),1).complete)
        // The same lines without the closing markers are not a verification.
        val unclosed=CortexDoctorHealth.parse(Mode.FULL,allSections,0)
        assertFalse(unclosed.complete)
        assertTrue(unclosed.categories.none{it.status==Status.PASSED})
        assertEquals("Doctor output ended before every category finished",unclosed.problem)
    }

    @Test fun aTimeoutNeverTurnsPartialEvidenceIntoPassed() {
        // Runtime finished; Developer Tools had two passing checks when the time limit stopped the run.
        val lines=closed(listOf("@section Runtime","[PASS] Runtime filesystem (required): ok"))+
            listOf("@section Developer Tools","[PASS] Git (required): ok","[PASS] GitHub CLI (required): ok")
        val health=CortexDoctorHealth.parse(Mode.FULL,lines,124,stopped="Timed out after 1200 s; the run was stopped")
        assertFalse(health.complete)
        assertEquals("Timed out after 1200 s; the run was stopped",health.problem)
        assertEquals(Status.PASSED,health.status("Runtime"))
        val tools=health.categories.first{it.name=="Developer Tools"}
        assertEquals(Status.NOT_TESTED,tools.status); assertFalse(tools.finished)
        assertEquals("Stopped before this category finished; 2 of the checks it reached passed",tools.reason)
        assertEquals(2,tools.evidence.size)
        assertEquals("Not reached before the run stopped",health.categories.first{it.name=="Network"}.reason)
    }

    @Test fun aFailureSeenBeforeTheRunStoppedStaysFailed() {
        val health=CortexDoctorHealth.parse(Mode.FULL,listOf("@section Runtime","[FAIL] Package extraction (required): dpkg -i: exit 1: error setting ownership of '/usr.dpkg-new': Invalid argument"),-1,stopped="Cancelled")
        val runtime=health.categories.first{it.name=="Runtime"}
        assertEquals(Status.FAILED,runtime.status)
        assertTrue(runtime.reason.endsWith("Invalid argument"))
        assertEquals("Cancelled",health.problem)
    }

    @Test fun anAbnormalExitWithoutEvidenceExplainsItselfAndPassesNothing() {
        val health=CortexDoctorHealth.parse(Mode.QUICK,listOf("Ubuntu Not Installed"),69)
        assertFalse(health.complete)
        assertEquals("Doctor exited with code 69: Ubuntu Not Installed",health.problem)
        assertTrue(health.categories.all{it.status==Status.NOT_TESTED})
    }

    @Test fun whileRunningUnfinishedCategoriesAreNotFinishedAndCarryNoVerdict() {
        val live=CortexDoctorHealth.parse(Mode.QUICK,listOf("@section Runtime","[PASS] Runtime filesystem (required): ok"),0,running=true)
        assertFalse(live.complete); assertNull(live.problem)
        val runtime=live.categories.first{it.name=="Runtime"}
        assertFalse(runtime.finished); assertEquals(Status.NOT_TESTED,runtime.status); assertEquals("",runtime.reason)
    }
}
