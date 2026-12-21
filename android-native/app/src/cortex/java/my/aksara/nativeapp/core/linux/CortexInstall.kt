package my.aksara.nativeapp.core.linux

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** The five user-visible installation stages, in order. */
internal enum class CortexInstallStage { DOWNLOAD, EXTRACT, CONFIGURE, VERIFY, PREPARE }

/**
 * One measured report from the installer. [fraction] is null when the stage has no measurable progress; the UI
 * then shows an indeterminate indicator instead of a number. Bytes are reported only when actually counted.
 */
internal data class CortexInstallUpdate(val stage: CortexInstallStage, val fraction: Float? = null, val bytesDone: Long? = null, val bytesTotal: Long? = null)

/**
 * Installer lifecycle shared by the installer screen, the Dynamic Island and the diagnostic journal.
 *
 * Progress is per stage and comes only from the installer's own measurements: a stage is never shown complete
 * before the installer moves past it, progress never moves backwards, unmeasurable stages stay indeterminate, and
 * the remaining time is derived from the measured rate of the current stage only (and labelled an estimate).
 */
internal class CortexInstallTracker(private val clock: () -> Long, downloadRequired: Boolean) {
    enum class Status { PENDING, RUNNING, COMPLETED, FAILED, BUNDLED }
    data class StageView(val stage: CortexInstallStage, val status: Status, val durationMs: Long?)
    data class View(
        val stages: List<StageView>, val current: CortexInstallStage?, val fraction: Float?, val elapsedMs: Long,
        val bytesDone: Long?, val bytesTotal: Long?, val bytesPerSecond: Long?, val etaMs: Long?, val failed: Boolean, val finished: Boolean,
    )

    private val origin = clock()
    private val started = LinkedHashMap<CortexInstallStage, Long>()
    private val ended = LinkedHashMap<CortexInstallStage, Long>()
    private val skipped = if (downloadRequired) emptySet() else setOf(CortexInstallStage.DOWNLOAD)
    private val bytes = HashMap<CortexInstallStage, Pair<Long, Long?>>()
    private var current: CortexInstallStage? = null
    private var fraction: Float? = null
    private var failedAt: CortexInstallStage? = null
    private var finishedAt: Long? = null

    @Synchronized fun update(update: CortexInstallUpdate) {
        if (failedAt != null || finishedAt != null) return
        val now = clock()
        val previous = current
        // Stages only advance; a late report from an earlier stage is ignored.
        if (previous != null && update.stage.ordinal < previous.ordinal) return
        if (previous != update.stage) {
            previous?.let { ended.putIfAbsent(it, now) }
            CortexInstallStage.entries.filter { it.ordinal < update.stage.ordinal && it !in skipped }.forEach {
                started.putIfAbsent(it, now); ended.putIfAbsent(it, now)
            }
            started.putIfAbsent(update.stage, now)
            current = update.stage
            fraction = null
        }
        update.fraction?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f)?.let { next -> fraction = maxOf(fraction ?: 0f, next) }
        if (update.bytesDone != null) bytes[update.stage] = maxOf(bytes[update.stage]?.first ?: 0L, update.bytesDone) to (update.bytesTotal ?: bytes[update.stage]?.second)
    }

    @Synchronized fun fail() {
        if (finishedAt != null || failedAt != null) return
        val stage = current ?: CortexInstallStage.entries.first { it !in skipped }
        val now = clock()
        started.putIfAbsent(stage, now); ended.putIfAbsent(stage, now)
        failedAt = stage
    }

    @Synchronized fun finish() {
        if (failedAt != null) return
        val now = clock()
        current?.let { ended.putIfAbsent(it, now) }
        finishedAt = now
    }

    @Synchronized fun view(): View {
        val now = finishedAt ?: clock()
        val stages = CortexInstallStage.entries.map { stage ->
            val status = when {
                stage in skipped -> Status.BUNDLED
                stage == failedAt -> Status.FAILED
                ended.containsKey(stage) -> Status.COMPLETED
                stage == current && finishedAt == null && failedAt == null -> Status.RUNNING
                else -> Status.PENDING
            }
            StageView(stage, status, started[stage]?.let { s -> (ended[stage] ?: if (status == Status.RUNNING) now else null)?.minus(s) })
        }
        val stage = current
        val stageElapsed = stage?.let { started[it] }?.let { (now - it).coerceAtLeast(0L) } ?: 0L
        val counted = stage?.let { bytes[it] }
        val rate = counted?.first?.takeIf { stageElapsed >= 1000 && it > 0 }?.let { it * 1000 / stageElapsed }
        val measured = fraction
        // Estimate only from this stage's own measured rate, after enough of it has been observed.
        val eta = if (failedAt == null && finishedAt == null && measured != null && measured >= .02f && measured < 1f && stageElapsed >= 2000)
            (stageElapsed * (1f - measured) / measured).toLong() else null
        return View(stages, stage, measured, (now - origin).coerceAtLeast(0L), counted?.first, counted?.second, rate, eta, failedAt != null, finishedAt != null)
    }

    /** Diagnostic journal line: measured duration, bytes and throughput per stage. */
    @Synchronized fun summary(): String = buildString {
        val view = view()
        append("install timing result=").append(if (view.failed) "failed" else if (view.finished) "completed" else "incomplete")
        append(" total=").append(view.elapsedMs).append("ms")
        view.stages.forEach { s ->
            append(' ').append(s.stage.name.lowercase()).append('=')
            when (s.status) {
                Status.BUNDLED -> append("bundled")
                Status.PENDING -> append("not_reached")
                else -> append(s.durationMs ?: 0).append("ms")
            }
            bytes[s.stage]?.let { (done, _) ->
                append(",bytes=").append(done)
                s.durationMs?.takeIf { it > 0 }?.let { append(",bps=").append(done * 1000 / it) }
            }
            if (s.status == Status.FAILED) append(",failed")
        }
    }
}

/** Parsed `aksara-doctor --quick|--full` output. An empty or unparsable report is never healthy. */
internal data class CortexDoctorReport(val exit: Int, val entries: List<Entry>) {
    data class Entry(val status: String, val label: String, val required: Boolean, val detail: String)

    val problems: List<Entry> get() = entries.filter { it.status == "FAIL" || it.status == "NOT INSTALLED" && it.required }
    val healthy: Boolean get() = exit == 0 && entries.isNotEmpty() && problems.isEmpty()
    /** The check ran to its end (healthy or not); a timeout, kill or missing report is not a completed check. */
    val completed: Boolean get() = exit in 0..1 && entries.isNotEmpty()

    companion object {
        private val line = Regex("""^\[(PASS|FAIL|DEGRADED|LIMITED|NOT INSTALLED)] (.+?) \((required|optional)\)(?:: (.*))?$""")
        fun parse(output: String, exit: Int) = CortexDoctorReport(exit, output.lineSequence().mapNotNull { text ->
            line.matchEntire(text.trimEnd())?.destructured?.let { (status, label, need, detail) -> Entry(status, label, need == "required", detail) }
        }.toList())
    }
}

/**
 * The on-disk installation transaction, recorded by two markers in app-private storage.
 *
 * [incomplete] exists from the moment an installation starts until configuration, shell verification and the Doctor
 * check have all finished, so an installation cancelled or killed at any stage is never reported as installed.
 * [pending] exists only while the rootfs is being extracted, so a retry after extraction finished resumes from
 * configuration instead of extracting again. A [pending] marker without [incomplete] comes from an older version and
 * keeps that version's meaning; installations that have neither marker are complete and are never reinstalled.
 */
internal class CortexInstallTransaction(private val pending: File, private val incomplete: File) {
    enum class Phase { NONE, EXTRACT, FINALIZE }

    init { check(!Files.isSymbolicLink(pending.toPath()) && !Files.isSymbolicLink(incomplete.toPath())) { "Installer marker is a link." } }

    val phase: Phase get() = when { pending.exists() -> Phase.EXTRACT; incomplete.exists() -> Phase.FINALIZE; else -> Phase.NONE }

    /** Installed means a complete rootfs and no unfinished transaction of this version. */
    fun installed(bootstrapInstalled: Boolean, hasWorkstation: Boolean): Boolean =
        bootstrapInstalled && !incomplete.exists() && (!pending.exists() || hasWorkstation)

    /**
     * What the rootfs may be used for. [Access.READY] is the public runtime: sessions, agents and tools.
     * [Access.VERIFICATION] is only the installer's own configuration, shell probe and Doctor check against a rootfs
     * whose extraction finished and was validated but whose installation is not yet recorded complete. A rootfs that
     * is still being extracted (or was never extracted) gives [Access.NONE].
     */
    enum class Access { NONE, VERIFICATION, READY }

    fun access(bootstrapInstalled: Boolean, hasWorkstation: Boolean): Access = when {
        installed(bootstrapInstalled, hasWorkstation) -> Access.READY
        bootstrapInstalled && incomplete.exists() && !pending.exists() -> Access.VERIFICATION
        else -> Access.NONE
    }

    /** Extraction is needed while it has not finished, or when no complete rootfs exists. */
    fun needsExtraction(bootstrapInstalled: Boolean): Boolean = pending.exists() || !bootstrapInstalled

    /** Whether extraction was already started by an earlier attempt (its partial output may be overwritten). */
    val extractionStarted: Boolean get() = pending.exists()

    /** Record a new attempt. [incomplete] is written first, so a crash in between can never look like a finished extraction. */
    fun begin() {
        check(incomplete.exists() || incomplete.createNewFile()) { "Cannot record the installation state." }
        check(pending.exists() || pending.createNewFile()) { "Cannot record the installation state." }
    }

    /** Record an attempt that resumes after extraction (configuration, verification and Doctor still to run). */
    fun resume() { check(incomplete.exists() || incomplete.createNewFile()) { "Cannot record the installation state." } }

    /** Extraction finished and was validated. The installation stays incomplete. */
    fun extracted() { check(!pending.exists() || pending.delete()) { "Cannot update the installation state." } }

    /** Configuration, verification and the Doctor check finished. Only valid after extraction finished. */
    fun complete() {
        check(!pending.exists()) { "Extraction has not finished." }
        check(!incomplete.exists() || incomplete.delete()) { "Cannot update the installation state." }
    }

    /** An older version's stale extraction marker on a complete workstation rootfs. Never applies to this version's transactions. */
    fun clearLegacyMarker(bootstrapInstalled: Boolean, hasWorkstation: Boolean) {
        if (!incomplete.exists() && bootstrapInstalled && hasWorkstation) pending.delete()
    }

    /** Uninstall: the rootfs is gone, so no transaction remains. */
    fun clear() { pending.delete(); incomplete.delete() }
}

/** Installer maintenance on app-private storage. Symbolic links are removed as links, never followed. */
internal object CortexInstallMaintenance {
    /**
     * Delete [target] and everything under it without following any symbolic link, so a link inside the rootfs
     * (for example a shared-storage shortcut in the home directory) can never cause files outside it to be removed.
     * Returns false if anything could not be removed.
     */
    fun deleteTree(target: File): Boolean {
        val root = target.toPath()
        if (!Files.exists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return true
        if (Files.isSymbolicLink(root)) return runCatching { Files.delete(root) }.isSuccess
        var complete = true
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!runCatching { Files.delete(file) }.isSuccess) complete = false
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                if (!runCatching { Files.delete(file) }.isSuccess) complete = false
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (!runCatching { Files.delete(dir) }.isSuccess) complete = false
                return FileVisitResult.CONTINUE
            }
        })
        return complete && !Files.exists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)
    }

    /** Free space the installer needs for a payload; a payload of unknown size gives the fixed reserve only. */
    fun requiredBytes(payloadBytes: Long, download: Boolean): Long =
        payloadBytes.coerceAtLeast(0L) * (if (download) 5L else 4L) + 512L * 1024 * 1024

    fun gib(bytes: Long): String = String.format(java.util.Locale.US, "%.2f GiB", bytes / 1073741824.0)
}

/**
 * The platform operations of one installation, supplied by [CortexPreviewRuntime] and by fakes in tests.
 * Every operation that runs the guest receives the [CortexInstallTransaction.Access] it is allowed to use.
 */
internal interface CortexInstallSteps {
    fun bootstrapInstalled(): Boolean
    fun hasWorkstation(): Boolean
    /** Refuse to extract over an environment this transaction did not create. */
    fun checkCleanTarget()
    fun preflight()
    /** Download (when required) and extract the rootfs. Returns whether the extracted rootfs is complete. */
    fun extract(report: (CortexInstallUpdate) -> Unit): Boolean
    fun extractionMustIncludeWorkstation(): Boolean
    fun configure()
    /** Native shell probe; returns whether the developer overlay is complete. */
    fun verify(access: CortexInstallTransaction.Access): Boolean
    fun cancelled(): Boolean = Thread.currentThread().isInterrupted
}

/**
 * Installation lifecycle: extract (once), configure and verify. The installation stays recorded incomplete until
 * [finish] runs after a Doctor check, so the installer's own verification runs with [CortexInstallTransaction.Access.VERIFICATION]
 * while every public caller still sees the rootfs as not installed.
 */
internal class CortexInstaller(private val transaction: CortexInstallTransaction, private val steps: CortexInstallSteps) {
    fun access() = transaction.access(steps.bootstrapInstalled(), steps.hasWorkstation())

    fun run(report: (CortexInstallUpdate) -> Unit): Boolean {
        transaction.clearLegacyMarker(steps.bootstrapInstalled(), steps.hasWorkstation())
        val ready = access() == CortexInstallTransaction.Access.READY
        if (!ready && transaction.needsExtraction(steps.bootstrapInstalled())) {
            if (!transaction.extractionStarted) steps.checkCleanTarget()
            steps.preflight()
            transaction.begin()
            val ok = steps.extract(report)
            // A cancelled extraction is never recorded as finished, even if it returned normally: its completeness
            // cannot be proven, so the marker stays and a retry extracts again.
            if (steps.cancelled()) throw InterruptedException("Installation cancelled during extraction.")
            check(ok && steps.bootstrapInstalled()) { "Ubuntu extraction failed. Retry the installation." }
            if (steps.extractionMustIncludeWorkstation()) check(steps.hasWorkstation()) { "The Full Workstation payload is incomplete." }
            transaction.extracted()
        } else if (!ready) transaction.resume()
        report(CortexInstallUpdate(CortexInstallStage.CONFIGURE))
        steps.configure()
        if (steps.cancelled()) throw InterruptedException("Installation cancelled during configuration.")
        report(CortexInstallUpdate(CortexInstallStage.VERIFY))
        val access = access()
        check(access != CortexInstallTransaction.Access.NONE) { "The extracted Ubuntu environment is incomplete. Retry the installation." }
        val developerReady = steps.verify(access)
        if (steps.cancelled()) throw InterruptedException("Installation cancelled during verification.")
        return developerReady
    }

    /** Record the installation complete; only after a Doctor check that ran to its end. */
    fun finish() = transaction.complete()
}
