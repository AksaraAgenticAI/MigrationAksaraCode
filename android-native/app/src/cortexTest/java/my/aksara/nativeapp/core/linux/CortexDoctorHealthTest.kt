package my.aksara.nativeapp.core.linux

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
    private fun report(vararg lines:String) = CortexDoctorHealth.parse(closed(lines.toList()),0)
    private val allSections=CortexDoctorHealth.CATEGORIES.flatMap{listOf("@section $it","[PASS] $it check (required): ok")}
    private fun CortexDoctorHealth.Report.status(name:String) = categories.first{it.name==name}.status

    @Test fun exactlyTheFourDoctorCategoriesInScreenOrder() {
        assertEquals(listOf("Runtime","Development","Package Management","Network"),CortexDoctorHealth.CATEGORIES)
        assertEquals(listOf("bash","/usr/local/bin/aksara-doctor","--health"),CortexDoctorHealth.COMMAND)
        assertEquals(listOf("Passed","Failed","Limited","Not Tested"),Status.entries.map{it.label})
    }

    @Test fun networkWithDnsAndHttpsEvidenceIsPassed() {
        val health=report("@section Network",
            "[PASS] DNS (required): github.com resolves",
            "[PASS] HTTPS (required): github.com answered HTTP 200 over TLS")
        assertEquals(Status.PASSED,health.status("Network"))
    }

    @Test fun dnsFailureFailsNetworkAndHttpsIsNotTested() {
        val health=report("@section Network",
            "[FAIL] DNS (required): github.com does not resolve",
            "[NOT TESTED] HTTPS (required): needs DNS")
        val network=health.categories.first{it.name=="Network"}
        assertEquals(Status.FAILED,network.status)
        assertEquals("DNS: github.com does not resolve",network.reason)
        assertEquals(Status.NOT_TESTED,network.evidence[1].status)
    }

    @Test fun theDeviceDpkgFixtureFailureIsAPackageManagementFailureWithItsReason() {
        val health=report("@section Package Management",
            "[PASS] APT (required): dependency state consistent (apt-get check)",
            "[FAIL] dpkg (required): dpkg-deb --build (-Zzstd): exit 2: dpkg-deb: error: control directory has bad permissions 700 (must be >=0755 and <=0775)",
            "[PASS] npm (required): offline install of a local dependency, require from node_modules")
        val packages=health.categories.first{it.name=="Package Management"}
        assertEquals(Status.FAILED,packages.status)
        assertTrue(packages.reason.startsWith("dpkg: dpkg-deb --build"))
        // One failed check does not hide the others: APT and npm keep their own evidence.
        assertEquals(listOf(Status.PASSED,Status.FAILED,Status.PASSED),packages.evidence.map{it.status})
        assertEquals(Status.NOT_TESTED,health.status("Runtime"))
    }

    @Test fun limitedAndDegradedAreLimitedWithTheirReason() {
        val health=report("@section Development",
            "[DEGRADED] Python (required): runs (files, hashlib, subprocess, sqlite3) but venv failed: timed out")
        assertEquals(Status.LIMITED,health.status("Development"))
        assertTrue(health.categories.first{it.name=="Development"}.reason.contains("venv failed"))
    }

    @Test fun notInstalledIsAFailureWhenRequiredAndUntestedWhenOptional() {
        val python=CortexDoctorHealth.evidence("[NOT INSTALLED] Python (required)")!!
        assertEquals(Status.FAILED,python.status); assertEquals("Not installed",python.detail)
        val gcc=CortexDoctorHealth.evidence("[NOT INSTALLED] GCC (optional)")!!
        assertEquals(Status.NOT_TESTED,gcc.status)
        // Other checks passed, one optional component is absent: Limited, never Passed.
        val development=report("@section Development","[NOT INSTALLED] GCC (optional)",
            "[PASS] Python (required): files","[PASS] Node.js (required): fs")
        assertEquals(Status.LIMITED,development.status("Development"))
        assertEquals("GCC: Not installed",development.categories.first{it.name=="Development"}.reason)
        assertEquals(Status.FAILED,report("@section Development","[NOT INSTALLED] Python (required)").status("Development"))
    }

    @Test fun categoriesComeOnlyFromSectionHeadersNeverFromLabelWords() {
        // A "Python" check inside the Runtime section stays in Runtime; lines before any section and unknown or
        // retired sections are ignored rather than guessed into a category.
        val health=report("[PASS] stray line before sections",
            "@section Runtime","[PASS] Python subprocess -> Bash (required): ok",
            "@section Agent Dependencies","[FAIL] Something (required): nope")
        assertEquals(1,health.categories.first{it.name=="Runtime"}.evidence.size)
        assertTrue(health.categories.filter{it.name!="Runtime"}.all{it.evidence.isEmpty()})
    }

    @Test fun evidenceParsesNeedDetailExitCodesAndLegacyTags() {
        val c=CortexDoctorHealth.evidence("[PASS] GCC (optional): compile, link, execute")!!
        assertEquals("GCC",c.label); assertEquals(false,c.required); assertEquals("compile, link, execute",c.detail)
        val old=CortexDoctorHealth.evidence("[FAIL 2] C link")!!
        assertEquals(Status.FAILED,old.status); assertEquals("C link",old.label); assertNull(old.required)
        val dependency=CortexDoctorHealth.evidence("[MISSING/DEGRADED] OpenCode -> rg -> ripgrep (not registered): binary missing")!!
        assertEquals(Status.FAILED,dependency.status); assertEquals("binary missing",dependency.detail)
        assertEquals(Status.FAILED,CortexDoctorHealth.evidence("[MISSING] GCC")!!.status)
        assertEquals(Status.NOT_TESTED,CortexDoctorHealth.evidence("[FOUND] git present (not execution tested)")!!.status)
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
        val passing=CortexDoctorHealth.parse(closed(allSections),0)
        assertTrue(passing.complete); assertNull(passing.problem)
        assertTrue(passing.categories.all{it.status==Status.PASSED&&it.finished})
        // Exit 1 is a finished run that reported a failure.
        assertTrue(CortexDoctorHealth.parse(closed(allSections),1).complete)
        // The same lines without the closing markers are not a verification.
        val unclosed=CortexDoctorHealth.parse(allSections,0)
        assertFalse(unclosed.complete)
        assertTrue(unclosed.categories.none{it.status==Status.PASSED})
        assertEquals("Doctor output ended before every category finished",unclosed.problem)
    }

    @Test fun aTimeoutNeverTurnsPartialEvidenceIntoPassed() {
        val lines=closed(listOf("@section Runtime","[PASS] Shell (required): ok"))+
            listOf("@section Development","[PASS] GCC (optional): ok","[PASS] Python (required): ok")
        val health=CortexDoctorHealth.parse(lines,124,stopped="Timed out after 1200 s; the run was stopped")
        assertFalse(health.complete); assertFalse(health.cancelled)
        assertEquals("Timed out after 1200 s; the run was stopped",health.problem)
        assertEquals(Status.PASSED,health.status("Runtime"))
        val development=health.categories.first{it.name=="Development"}
        assertEquals(Status.NOT_TESTED,development.status); assertFalse(development.finished)
        assertEquals("Stopped before this category finished",development.reason)
        assertEquals(2,development.evidence.size)
        assertEquals("Not reached before the run stopped",health.categories.first{it.name=="Network"}.reason)
    }

    @Test fun cancelIsReportedAsCancelledNotAsAFailure() {
        val lines=closed(listOf("@section Runtime","[PASS] Shell (required): ok"))+listOf("@section Development","[PASS] GCC (optional): ok")
        val health=CortexDoctorHealth.parse(lines,-1,cancelled=true)
        assertTrue(health.cancelled); assertFalse(health.complete)
        assertEquals("Cancelled",health.problem)
        assertEquals(Status.PASSED,health.status("Runtime"))
        assertEquals("Cancelled before this category finished",health.categories.first{it.name=="Development"}.reason)
        assertEquals("Cancelled before this category started",health.categories.first{it.name=="Network"}.reason)
        assertTrue(health.categories.none{it.status==Status.FAILED})
    }

    @Test fun aFailureSeenBeforeTheRunStoppedStaysFailed() {
        val health=CortexDoctorHealth.parse(listOf("@section Package Management","[FAIL] dpkg (required): dpkg -i: exit 1: error setting ownership of '/usr.dpkg-new': Invalid argument"),-1,cancelled=true)
        val packages=health.categories.first{it.name=="Package Management"}
        assertEquals(Status.FAILED,packages.status)
        assertTrue(packages.reason.endsWith("Invalid argument"))
        assertEquals("Cancelled",health.problem)
    }

    @Test fun anAbnormalExitWithoutEvidenceExplainsItselfAndPassesNothing() {
        val health=CortexDoctorHealth.parse(listOf("=== Aksara Cortex Doctor 3.0 ===","Ubuntu Not Installed"),69)
        assertFalse(health.complete)
        assertEquals("Doctor exited with code 69: Ubuntu Not Installed",health.problem)
        assertTrue(health.categories.all{it.status==Status.NOT_TESTED})
    }

    @Test fun whileRunningUnfinishedCategoriesAreNotFinishedAndCarryNoVerdict() {
        val live=CortexDoctorHealth.parse(listOf("@section Runtime","[PASS] Shell (required): ok"),0,running=true)
        assertFalse(live.complete); assertNull(live.problem)
        val runtime=live.categories.first{it.name=="Runtime"}
        assertFalse(runtime.finished); assertEquals(Status.NOT_TESTED,runtime.status); assertEquals("",runtime.reason)
    }
}
