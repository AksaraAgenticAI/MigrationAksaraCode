package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

/**
 * Drives [CortexInstaller] through real marker-file transactions with a simulated rootfs. Regression for the
 * physical-device failure "Verifying runtime: Failed — Ubuntu belum dipasang.": verification and Doctor must run
 * against the extracted rootfs while public readiness stays false until the installation is finished.
 */
class CortexInstallerLifecycleTest {
    private val dir = Files.createTempDirectory("cortex-installer").toFile().also { it.deleteOnExit() }
    private fun tx() = CortexInstallTransaction(File(dir, "cortex-install-pending"), File(dir, "cortex-install-incomplete"))

    /** A simulated rootfs and guest. Public guest use (sessions) requires READY, like CortexPreviewRuntime.shell(). */
    private inner class FakeRootfs(var bootstrap: Boolean = false, var workstation: Boolean = false) : CortexInstallSteps {
        var extractions = 0
        var verifications = mutableListOf<CortexInstallTransaction.Access>()
        var failVerification = false
        var cancelAt: CortexInstallStage? = null
        var extractedCompletely = true
        private var stage: CortexInstallStage? = null
        override fun bootstrapInstalled() = bootstrap
        override fun hasWorkstation() = workstation
        override fun checkCleanTarget() { check(!bootstrap) { "An incomplete Ubuntu environment already exists." } }
        override fun preflight() {}
        override fun extract(report: (CortexInstallUpdate) -> Unit): Boolean {
            extractions++
            stage = CortexInstallStage.EXTRACT
            report(CortexInstallUpdate(CortexInstallStage.EXTRACT, 0f))
            // Sorted archive order: the bootstrap files can exist before extraction finished.
            bootstrap = true
            workstation = extractedCompletely
            report(CortexInstallUpdate(CortexInstallStage.EXTRACT, 1f))
            return extractedCompletely
        }
        override fun extractionMustIncludeWorkstation() = true
        override fun configure() { stage = CortexInstallStage.CONFIGURE }
        override fun verify(access: CortexInstallTransaction.Access): Boolean {
            stage = CortexInstallStage.VERIFY
            verifications += access
            // The real probe refuses NONE; READY and VERIFICATION may run the guest.
            check(access != CortexInstallTransaction.Access.NONE) { CortexPreviewRuntime.NOT_INSTALLED }
            check(!failVerification) { "Cortex doctor: exit 1" }
            return true
        }
        override fun cancelled() = cancelAt != null && cancelAt == stage
        /** The public gate used by shell()/sessions. */
        fun publicSessionAllowed() = tx().access(bootstrap, workstation) == CortexInstallTransaction.Access.READY
        /** The installer's Doctor gate (CortexPreviewRuntime.canVerify). */
        fun doctorAllowed() = tx().access(bootstrap, workstation) != CortexInstallTransaction.Access.NONE
    }

    private fun stages(): Pair<MutableList<CortexInstallStage>, (CortexInstallUpdate) -> Unit> {
        val seen = mutableListOf<CortexInstallStage>()
        return seen to { u: CortexInstallUpdate -> if (seen.lastOrNull() != u.stage) seen += u.stage }
    }

    @Test fun freshInstallVerifiesRunsDoctorBeforeFinalizationThenBecomesReady() {
        val rootfs = FakeRootfs()
        val (seen, report) = stages()
        val installer = CortexInstaller(tx(), rootfs)
        assertTrue(installer.run(report))
        assertEquals(listOf(CortexInstallStage.EXTRACT, CortexInstallStage.CONFIGURE, CortexInstallStage.VERIFY), seen)
        // Verification ran with installer-only access, not as a ready runtime.
        assertEquals(listOf(CortexInstallTransaction.Access.VERIFICATION), rootfs.verifications)
        assertFalse("never exposed as ready before the Doctor check", rootfs.publicSessionAllowed())
        assertTrue("Doctor can execute before finalization", rootfs.doctorAllowed())
        installer.finish()
        assertTrue(rootfs.publicSessionAllowed())
        assertEquals(CortexInstallTransaction.Phase.NONE, tx().phase)
    }

    @Test fun failedVerificationKeepsExtractionAndRetrySucceedsWithoutExtractingAgain() {
        val rootfs = FakeRootfs().apply { failVerification = true }
        assertThrows(IllegalStateException::class.java) { CortexInstaller(tx(), rootfs).run {} }
        assertEquals(CortexInstallTransaction.Phase.FINALIZE, tx().phase)
        assertFalse(rootfs.publicSessionAllowed())
        rootfs.failVerification = false
        // Retry after the process was recreated: a fresh transaction object reads only the markers.
        val (seen, report) = stages()
        val retry = CortexInstaller(tx(), rootfs)
        retry.run(report)
        assertEquals("retry reuses the verified extraction", 1, rootfs.extractions)
        assertEquals(listOf(CortexInstallStage.CONFIGURE, CortexInstallStage.VERIFY), seen)
        retry.finish()
        assertTrue(rootfs.publicSessionAllowed())
    }

    @Test fun cancellationDuringEachStageIsNeverInstalledAndRetryResumesCorrectly() {
        for (stage in listOf(CortexInstallStage.EXTRACT, CortexInstallStage.CONFIGURE, CortexInstallStage.VERIFY)) {
            dir.listFiles()?.forEach { it.delete() }
            val rootfs = FakeRootfs().apply { cancelAt = stage }
            assertThrows(InterruptedException::class.java) { CortexInstaller(tx(), rootfs).run {} }
            assertFalse("$stage cancel is not installed", rootfs.publicSessionAllowed())
            rootfs.cancelAt = null
            val installer = CortexInstaller(tx(), rootfs)
            installer.run {}
            assertEquals("$stage: extraction count", if (stage == CortexInstallStage.EXTRACT) 2 else 1, rootfs.extractions)
            installer.finish()
            assertTrue(rootfs.publicSessionAllowed())
        }
    }

    @Test fun cancellationDuringDoctorOrPrepareLeavesTheInstallationIncomplete() {
        val rootfs = FakeRootfs()
        CortexInstaller(tx(), rootfs).run {}
        // The Doctor or workspace preparation was cancelled: finish() never ran.
        assertFalse(rootfs.publicSessionAllowed())
        assertEquals(CortexInstallTransaction.Phase.FINALIZE, tx().phase)
        val retry = CortexInstaller(tx(), rootfs)
        retry.run {}
        retry.finish()
        assertEquals(1, rootfs.extractions)
        assertTrue(rootfs.publicSessionAllowed())
    }

    @Test fun processDeathMidExtractionExtractsAgainAndIsNotVerifiable() {
        tx().begin() // process died during extraction; partial bootstrap files exist
        val rootfs = FakeRootfs(bootstrap = true, workstation = true)
        assertEquals(CortexInstallTransaction.Access.NONE, tx().access(true, true))
        assertFalse(rootfs.doctorAllowed())
        val installer = CortexInstaller(tx(), rootfs)
        installer.run {}
        assertEquals(1, rootfs.extractions)
        installer.finish()
        assertTrue(rootfs.publicSessionAllowed())
    }

    @Test fun existingInstallationFromAnOlderApkIsVerifiedAsReadyWithoutExtraction() {
        val rootfs = FakeRootfs(bootstrap = true, workstation = true)
        assertTrue(rootfs.publicSessionAllowed())
        val installer = CortexInstaller(tx(), rootfs)
        installer.run {}
        assertEquals(0, rootfs.extractions)
        assertEquals(listOf(CortexInstallTransaction.Access.READY), rootfs.verifications)
        assertEquals(CortexInstallTransaction.Phase.NONE, tx().phase)
        assertTrue(rootfs.publicSessionAllowed())
    }

    @Test fun incompleteRootfsIsRejectedAndNeverVerified() {
        val rootfs = FakeRootfs().apply { extractedCompletely = false }
        assertThrows(IllegalStateException::class.java) { CortexInstaller(tx(), rootfs).run {} }
        assertTrue(rootfs.verifications.isEmpty())
        assertEquals(CortexInstallTransaction.Phase.EXTRACT, tx().phase)
        assertFalse(rootfs.doctorAllowed())
        assertFalse(rootfs.publicSessionAllowed())
    }

    @Test fun rootfsDamagedAfterExtractionIsExtractedAgainNotVerified() {
        val rootfs = FakeRootfs()
        CortexInstaller(tx(), rootfs).run {}
        rootfs.bootstrap = false; rootfs.workstation = false // files removed outside the installer
        assertEquals(CortexInstallTransaction.Access.NONE, tx().access(false, false))
        CortexInstaller(tx(), rootfs).run {}
        assertEquals(2, rootfs.extractions)
    }

    @Test fun aCrashBetweenTheTwoMarkersStillExtracts() {
        val rootfs = FakeRootfs(bootstrap = false)
        File(dir, "cortex-install-incomplete").createNewFile()
        assertEquals(CortexInstallTransaction.Access.NONE, tx().access(false, false))
        CortexInstaller(tx(), rootfs).run {}
        assertEquals(1, rootfs.extractions)
    }

    @Test fun accessLevelsAcrossEveryTransactionPhase() {
        val t = tx()
        assertEquals(CortexInstallTransaction.Access.NONE, t.access(false, false))
        t.begin()
        assertEquals(CortexInstallTransaction.Access.NONE, t.access(true, false))
        t.extracted()
        assertEquals(CortexInstallTransaction.Access.VERIFICATION, t.access(true, true))
        assertEquals(CortexInstallTransaction.Access.NONE, t.access(false, true))
        t.complete()
        assertEquals(CortexInstallTransaction.Access.READY, t.access(true, true))
    }
}
