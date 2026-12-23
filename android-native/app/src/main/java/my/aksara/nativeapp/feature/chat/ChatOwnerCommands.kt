package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exact owner commands for learning, review and benchmarks. Nothing here learns from documents, provider answers or a
 * partial response, and every change is stored before it is acknowledged.
 */
internal class ChatOwnerCommands(private val host: ChatTurnHost) {
    class Reply(val text: String, val model: String)

    private val state get() = host.state
    private var savedContext
        get() = host.savedContext
        set(value) { host.savedContext = value }

    /** The answer to an owner command, or null when the question is not one. */
    suspend fun answer(turn: ChatTurn, api: ChatApi): Reply? {
        if (turn.attachment != null) return null
        val question = turn.question.trim()
        return when {
            question.startsWith("pindah kemahiran:", true) -> Reply(transferSkill(question, api), "native-skill-transfer")
            question.equals("ulang pengalaman terakhir", true) -> Reply(replayLastExperience(turn.previous, api), "native-experience-replay")
            question.equals("benchmark thinking", true) -> Reply(benchmarkThinking(turn, api), "native-benchmark-report")
            question.equals("benchmark model", true) -> Reply(benchmarkModel(api), "native-benchmark-report")
            else -> reviewSkills(turn.question)?.let { Reply(it, "adaptive-reflection-v2") }
                ?: changeSkills(turn.question)?.let { Reply(it, "adaptive-learning-v1") }
        }
    }

    private suspend fun transferSkill(question: String, api: ChatApi): String {
        val transfer = NativeLearningQuality.transfer(question, savedContext)
        if (!savedContext.memoryEnabled) return "Memori OFF."
        if (transfer == null) return "Format: pindah kemahiran: topik aktif => topik sasaran. Kemahiran sensitif atau kuarantin tidak layak."
        if (!AksaraContinuousLearning.canReview(savedContext) || !NativeResourceGovernor.allowExtraWork(host.app))
            return "Kuota refleksi atau sumber peranti belum mengizinkan."
        return try {
            val old = savedContext
            val attempted = AksaraContinuousLearning.attempted(old)
            store(attempted, fallback = old)
            val result = withTimeout(12_000L) { api.post(BackendRoutes.CHAT, NativeLearningQuality.transferPayload(transfer)) }
            val draft = AksaraReflection.parseProposal(result.optString("reply"))?.takeIf { it.substringBefore(" => ").equals(transfer.target, true) }
            val updated = if (draft == null) attempted else AksaraReflection.record(attempted, AksaraReflection.Audit("Cadangan pemindahan kemahiran", draft))
            store(updated, fallback = attempted)
            state.update { it.copy(learning = AksaraContinuousLearning.snapshot(savedContext)) }
            if (updated.adaptiveDrafts != old.adaptiveDrafts) "Draf pemindahan disimpan untuk semakan. Taip draf kemahiran, uji draf: nombor, kemudian lulus kemahiran: nombor."
            else "Tiada draf baharu yang memenuhi penapis."
        } catch (e: TimeoutCancellationException) { "Pemindahan tamat masa." }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Pemindahan tidak berjaya; kemahiran asal dikekalkan." }
    }

    private suspend fun replayLastExperience(previous: List<Message>, api: ChatApi): String {
        val history = NativeEpisodicMemory.cloudHistory(previous)
        val answer = history.lastOrNull { it.role == "assistant" && !it.incomplete && it.text.isNotBlank() }
        val question = answer?.let { a -> history.takeWhile { it.id != a.id }.lastOrNull { it.role == "user" } }
        return when {
            !savedContext.memoryEnabled -> "Memori OFF."
            answer == null || question == null -> "Tiada pengalaman lengkap untuk diuji semula."
            question.text.length > 1200 || answer.text.length > 4000 || NativeSemanticRetrieval.isPrivate(question.text) || NativeSemanticRetrieval.isPrivate(answer.text) ->
                "Pengalaman ini tidak layak dihantar untuk semakan model kerana had panjang atau privasi."
            else -> try {
                val report = withTimeout(12_000L) { api.post(BackendRoutes.CHAT, NativeLearningQuality.replayPayload(question.text, answer.text)) }
                val raw = report.optString("reply").trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                val lesson = JSONObject(raw).optString("lesson").take(300)
                if (lesson.isBlank()) "Semakan model tidak memberikan penilaian."
                else "Penilaian semula model: $lesson\nTidak mengubah jawapan asal atau mengaktifkan kemahiran."
            } catch (e: TimeoutCancellationException) { "Semakan pengalaman tamat masa." }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { "Semakan pengalaman tidak tersedia." }
        }
    }

    private suspend fun benchmarkThinking(turn: ChatTurn, api: ChatApi): String {
        state.update { it.copy(responsePhase = "native_tool") }
        return if (!NativeResourceGovernor.allowExtraWork(host.app)) "Sumber peranti tidak mengizinkan benchmark."
        else NativeThinkingBenchmark(host.app).run(api, host.toolProgress(turn), savedContext.memoryEnabled)
    }

    private suspend fun benchmarkModel(api: ChatApi): String = try {
        val report = withTimeout(24_000L) { api.post(BackendRoutes.CHAT, JSONObject().put("nativeBenchmark", true)) }
        val rows = report.optJSONArray("checks") ?: JSONArray()
        (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .joinToString("\n") { (if (it.optBoolean("pass")) "LULUS · " else "GAGAL · ") + it.optString("name") } +
            "\nModel: " + report.optString("model") + " · " + report.optInt("passed") + "/" + report.optInt("total") + " ujian. Bukan skor IQ."
    } catch (e: TimeoutCancellationException) { "Benchmark tamat masa." }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { "Benchmark model tidak tersedia." }

    private suspend fun reviewSkills(question: String): String? {
        val command = AksaraContinuousLearning.command(question, savedContext) ?: AksaraReflection.command(question, savedContext) ?: return null
        val updated = command.updated ?: return command.reply
        check(host.contextReadable) { UNREADABLE }
        val old = savedContext
        return try {
            store(AksaraContinuousLearning.sync(updated, "approved"), fallback = old)
            if (old.memoryNotes != savedContext.memoryNotes) host.derivedContext.scheduleClear()
            state.update { it.copy(memoryNotes = savedContext.memoryNotes, learning = AksaraContinuousLearning.snapshot(savedContext),
                summaryStatus = if (old.summary.isNotBlank() && savedContext.summary.isBlank()) "not_requested" else it.summaryStatus) }
            command.reply
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Perubahan kemahiran gagal disimpan." }
    }

    private suspend fun changeSkills(question: String): String? {
        val command = AksaraAdaptiveLearning.command(question, savedContext.memoryEnabled, savedContext.memoryNotes) ?: return null
        val notes = command.notes ?: return command.reply
        check(host.contextReadable) { UNREADABLE }
        return try {
            store(AksaraContinuousLearning.sync(savedContext.copy(memoryNotes = notes)), fallback = savedContext)
            state.update { it.copy(memoryNotes = savedContext.memoryNotes, learning = AksaraContinuousLearning.snapshot(savedContext)) }
            command.reply
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Perubahan kemahiran gagal disimpan. Memori asal dikekalkan." }
    }

    /** Replaces the memory only if it reaches storage; otherwise [fallback] stays in use. */
    private suspend fun store(next: my.aksara.nativeapp.core.storage.SavedConversationContext, fallback: my.aksara.nativeapp.core.storage.SavedConversationContext) {
        savedContext = next
        try { host.persistContext() } catch (e: Exception) { savedContext = fallback; throw e }
    }

    private companion object { const val UNREADABLE = "The original encrypted memory could not be read yet." }
}
