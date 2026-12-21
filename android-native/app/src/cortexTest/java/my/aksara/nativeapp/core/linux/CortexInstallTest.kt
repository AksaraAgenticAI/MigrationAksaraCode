package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class CortexInstallTrackerTest {
    private fun statuses(view: CortexInstallTracker.View) = view.stages.map { it.status }

    @Test fun bundledInstallAdvancesThroughStagesWithoutPrematureCompletion() {
        var now = 0L
        val t = CortexInstallTracker({ now }, downloadRequired = false)
        assertEquals(CortexInstallTracker.Status.BUNDLED, t.view().stages[0].status)
        t.update(CortexInstallUpdate(CortexInstallStage.EXTRACT, .99f))
        // Extraction at 99% leaves every later stage pending: nothing is shown complete early.
        assertEquals(listOf(CortexInstallTracker.Status.BUNDLED, CortexInstallTracker.Status.RUNNING, CortexInstallTracker.Status.PENDING,
            CortexInstallTracker.Status.PENDING, CortexInstallTracker.Status.PENDING), statuses(t.view()))
        now += 1000; t.update(CortexInstallUpdate(CortexInstallStage.CONFIGURE))
        val configuring = t.view()
        assertNull("an unmeasurable stage has no number", configuring.fraction)
        assertNull(configuring.etaMs)
        assertEquals(CortexInstallTracker.Status.COMPLETED, configuring.stages[1].status)
        assertEquals(CortexInstallTracker.Status.RUNNING, configuring.stages[2].status)
        now += 500; t.update(CortexInstallUpdate(CortexInstallStage.VERIFY))
        now += 500; t.update(CortexInstallUpdate(CortexInstallStage.PREPARE))
        now += 100; t.finish()
        val done = t.view()
        assertTrue(done.finished)
        assertTrue(done.stages.drop(1).all { it.status == CortexInstallTracker.Status.COMPLETED })
    }

    @Test fun progressNeverMovesBackwardsAndLateReportsFromEarlierStagesAreIgnored() {
        var now = 0L
        val t = CortexInstallTracker({ now }, downloadRequired = true)
        t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, .5f, 50, 100))
        t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, .2f, 20, 100))
        assertEquals(.5f, t.view().fraction!!, 0f)
        assertEquals(50L, t.view().bytesDone)
        t.update(CortexInstallUpdate(CortexInstallStage.EXTRACT, .1f))
        t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, 1f))
        assertEquals(CortexInstallStage.EXTRACT, t.view().current)
        assertEquals(.1f, t.view().fraction!!, 0f)
    }

    @Test fun rateAndEstimateComeOnlyFromMeasuredProgressOfTheCurrentStage() {
        var now = 0L
        val t = CortexInstallTracker({ now }, downloadRequired = true)
        t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, 0f, 0, 400_000_000))
        now += 1500; t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, .01f, 4_000_000, 400_000_000))
        assertNull("too little observed for an estimate", t.view().etaMs)
        now += 8500; t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, .25f, 100_000_000, 400_000_000))
        val view = t.view()
        assertEquals(10_000_000L, view.bytesPerSecond)
        assertEquals(30_000L, view.etaMs)
    }

    @Test fun aFailureMarksTheRunningStageAndFreezesTheLifecycle() {
        var now = 0L
        val t = CortexInstallTracker({ now }, downloadRequired = false)
        t.update(CortexInstallUpdate(CortexInstallStage.EXTRACT, .4f))
        now += 2000; t.fail()
        t.update(CortexInstallUpdate(CortexInstallStage.CONFIGURE))
        t.finish()
        val view = t.view()
        assertTrue(view.failed); assertFalse(view.finished)
        assertEquals(CortexInstallTracker.Status.FAILED, view.stages[1].status)
        assertEquals(CortexInstallTracker.Status.PENDING, view.stages[2].status)
        assertNull(view.etaMs)
        assertTrue(t.summary().startsWith("install timing result=failed total=2000ms download=bundled extract=2000ms,failed configure=not_reached"))
    }

    @Test fun summaryRecordsMeasuredBytesAndThroughput() {
        var now = 0L
        val t = CortexInstallTracker({ now }, downloadRequired = true)
        t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, 0f, 0, 2_000))
        now += 2000; t.update(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, 1f, 2_000, 2_000))
        t.update(CortexInstallUpdate(CortexInstallStage.EXTRACT, 0f))
        now += 1000; t.finish()
        assertEquals("install timing result=completed total=3000ms download=2000ms,bytes=2000,bps=1000 extract=1000ms configure=not_reached verify=not_reached prepare=not_reached", t.summary())
    }
}

class CortexDoctorReportTest {
    private val healthy = """
=== Aksara Cortex Doctor 3.0 · quick functional verification ===
[PASS] Runtime filesystem (required): write, append
[LIMITED] Native ELF Loader (required): not running under the Cortex loader
[PASS] GitHub CLI (optional): setup-git, helper /usr/local/bin/gh
[NOT INSTALLED] SQLite CLI (optional)
Summary: PASS 2 · FAIL 0 · DEGRADED 0 · LIMITED 1 · NOT INSTALLED 1
""".trimIndent()

    @Test fun optionalGapsAndLimitationsDoNotFailAnInstall() {
        val report = CortexDoctorReport.parse(healthy, 0)
        assertEquals(4, report.entries.size)
        assertTrue(report.healthy)
        assertEquals("setup-git, helper /usr/local/bin/gh", report.entries[2].detail)
    }

    @Test fun failuresMissingRequiredToolsAndUnparsableOutputAreNeverHealthy() {
        assertFalse(CortexDoctorReport.parse(healthy.replace("[PASS] GitHub CLI", "[FAIL] GitHub CLI"), 1).healthy)
        val missing = CortexDoctorReport.parse("[NOT INSTALLED] Node.js (required)\n", 1)
        assertEquals(listOf("Node.js"), missing.problems.map { it.label })
        assertFalse(CortexDoctorReport.parse("", 0).healthy)
        assertFalse(CortexDoctorReport.parse("cannot execute: Permission denied", 0).healthy)
        assertFalse("a timeout is not a pass", CortexDoctorReport.parse(healthy, 124).healthy)
    }
}

class CortexInstallMaintenanceTest {
    @Test fun deletingTheRootfsRemovesLinksWithoutFollowingThem() {
        val base = Files.createTempDirectory("cortex-uninstall").toFile()
        val shared = File(base, "shared").apply { mkdirs() }
        File(shared, "photo.jpg").writeText("user data")
        val root = File(base, "rootfs")
        File(root, "home/cortex/project").mkdirs()
        File(root, "home/cortex/project/main.c").writeText("int main(){}")
        Files.createSymbolicLink(File(root, "home/cortex/storage").toPath(), shared.toPath())
        Files.createSymbolicLink(File(root, "home/cortex/photo-link").toPath(), File(shared, "photo.jpg").toPath())
        Files.createSymbolicLink(File(root, "dangling").toPath(), File(base, "missing").toPath())
        assertTrue(CortexInstallMaintenance.deleteTree(root))
        assertFalse(root.exists())
        assertEquals("user data", File(shared, "photo.jpg").readText())
    }

    @Test fun aRootThatIsItselfALinkIsRemovedAsALink() {
        val base = Files.createTempDirectory("cortex-uninstall").toFile()
        val real = File(base, "real").apply { mkdirs() }
        File(real, "keep").writeText("x")
        val link = File(base, "link")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        assertTrue(CortexInstallMaintenance.deleteTree(link))
        assertTrue(File(real, "keep").isFile)
        assertTrue(CortexInstallMaintenance.deleteTree(File(base, "absent")))
    }

    @Test fun storageRequirementScalesWithThePayloadAndKeepsAReserve() {
        val reserve = 512L * 1024 * 1024
        assertEquals(reserve, CortexInstallMaintenance.requiredBytes(0, false))
        assertEquals(4_000L + reserve, CortexInstallMaintenance.requiredBytes(1_000, false))
        assertEquals(5_000L + reserve, CortexInstallMaintenance.requiredBytes(1_000, true))
    }
}

/**
 * The install transaction across every stage: a cancellation or process death at any point is never reported as
 * installed, and a retry extracts only while extraction itself has not finished.
 */
class CortexInstallTransactionTest {
    private val dir = Files.createTempDirectory("cortex-tx").toFile().also { it.deleteOnExit() }
    private val pending = File(dir, "cortex-install-pending")
    private val incomplete = File(dir, "cortex-install-incomplete")
    private fun tx() = CortexInstallTransaction(pending, incomplete)

    @Test fun cancelledDuringExtractionIsNotInstalledAndExtractsAgain() {
        tx().begin()
        // Simulated restart: a fresh object reads only the markers.
        val after = tx()
        assertEquals(CortexInstallTransaction.Phase.EXTRACT, after.phase)
        // A partial rootfs can already contain the bootstrap files and the workstation revision (sorted archive order).
        assertFalse(after.installed(bootstrapInstalled = true, hasWorkstation = true))
        assertTrue(after.needsExtraction(bootstrapInstalled = true))
        assertTrue(after.extractionStarted)
        // The legacy stale-marker repair never applies to this version's unfinished transaction.
        after.clearLegacyMarker(bootstrapInstalled = true, hasWorkstation = true)
        assertTrue(pending.exists())
    }

    @Test fun cancelledDuringConfigurationVerificationOrDoctorIsNotInstalledAndDoesNotExtractAgain() {
        tx().apply { begin(); extracted() }
        // Configuration, shell verification and Doctor all run after this point; a cancel anywhere leaves this state.
        val after = tx()
        assertEquals(CortexInstallTransaction.Phase.FINALIZE, after.phase)
        assertFalse("extracted but unverified is never ready", after.installed(bootstrapInstalled = true, hasWorkstation = true))
        assertFalse("retry resumes from configuration", after.needsExtraction(bootstrapInstalled = true))
        after.resume()
        assertEquals(CortexInstallTransaction.Phase.FINALIZE, tx().phase)
    }

    @Test fun onlyACompletedDoctorCheckFinishesTheInstallation() {
        tx().apply { begin(); extracted(); complete() }
        val after = tx()
        assertEquals(CortexInstallTransaction.Phase.NONE, after.phase)
        assertTrue(after.installed(bootstrapInstalled = true, hasWorkstation = true))
        assertFalse(after.needsExtraction(bootstrapInstalled = true))
    }

    @Test fun completionBeforeExtractionFinishedIsRefused() {
        tx().begin()
        assertThrows(IllegalStateException::class.java) { tx().complete() }
        assertTrue(incomplete.exists())
    }

    @Test fun aCrashBetweenTheTwoMarkersNeverLooksLikeAFinishedExtraction() {
        // begin() writes the incomplete marker first; with an empty rootfs extraction is still required.
        incomplete.createNewFile()
        val after = tx()
        assertFalse(after.installed(bootstrapInstalled = false, hasWorkstation = false))
        assertTrue(after.needsExtraction(bootstrapInstalled = false))
        assertFalse(after.extractionStarted)
    }

    @Test fun aDamagedRootfsAfterExtractionNeedsExtraction() {
        tx().apply { begin(); extracted() }
        assertTrue(tx().needsExtraction(bootstrapInstalled = false))
        assertFalse(tx().installed(bootstrapInstalled = false, hasWorkstation = true))
    }

    @Test fun installationsFromOlderVersionsKeepTheirMeaning() {
        // No markers: a complete installation from an older APK is never reinstalled.
        assertTrue(tx().installed(bootstrapInstalled = true, hasWorkstation = false))
        assertFalse(tx().needsExtraction(bootstrapInstalled = true))
        // An older version's extraction marker without a workstation is still an unfinished extraction.
        pending.createNewFile()
        assertFalse(tx().installed(bootstrapInstalled = true, hasWorkstation = false))
        assertTrue(tx().needsExtraction(bootstrapInstalled = true))
        // An older version's stale marker on a complete workstation is cleared, as before.
        assertTrue(tx().installed(bootstrapInstalled = true, hasWorkstation = true))
        tx().clearLegacyMarker(bootstrapInstalled = true, hasWorkstation = true)
        assertFalse(pending.exists())
        assertEquals(CortexInstallTransaction.Phase.NONE, tx().phase)
    }

    @Test fun uninstallClearsTheTransaction() {
        tx().begin()
        tx().clear()
        assertFalse(pending.exists() || incomplete.exists())
    }

    @Test fun aMarkerThatIsALinkIsRefused() {
        val elsewhere = File(dir, "elsewhere").apply { writeText("x") }
        Files.createSymbolicLink(incomplete.toPath(), elsewhere.toPath())
        assertThrows(IllegalStateException::class.java) { tx() }
    }

    @Test fun doctorReportsThatDidNotRunToTheirEndDoNotCompleteTheInstallation() {
        val line = "[PASS] bash (required)"
        assertTrue(CortexDoctorReport.parse(line, 0).completed)
        assertTrue("an unhealthy check still completed", CortexDoctorReport.parse("[FAIL] git (required): x", 1).completed)
        assertFalse("timeout", CortexDoctorReport.parse(line, 124).completed)
        assertFalse("killed", CortexDoctorReport.parse(line, 137).completed)
        assertFalse("no report", CortexDoctorReport.parse("", 0).completed)
        assertFalse("process could not start", CortexDoctorReport(-1, emptyList()).completed)
    }
}
