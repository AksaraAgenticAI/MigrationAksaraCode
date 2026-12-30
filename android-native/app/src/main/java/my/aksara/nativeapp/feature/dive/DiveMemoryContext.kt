package my.aksara.nativeapp.feature.dive

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.storage.SessionContextStore
import my.aksara.nativeapp.feature.chat.AdaptiveContextSharing
import my.aksara.nativeapp.feature.chat.AksaraContinuousLearning
import my.aksara.nativeapp.feature.chat.ContextPolicy
import my.aksara.nativeapp.feature.chat.NativeMemoryIntegrity
import my.aksara.nativeapp.feature.chat.NativeSemanticRetrieval
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reuse the canonical encrypted, owner-editable memory. Device tasks have their own
 * disclosure; the ordinary Chat sharing switch is also necessary, never sufficient
 * on its own. This read-only adaptor does not learn from or save device observations.
 */
internal class DiveMemoryContext(
    private val sharingAllowed: () -> Boolean,
    private val read: suspend () -> SavedConversationContext,
) {
    constructor(context: Context) : this(
        sharingAllowed = { AdaptiveContextSharing.allowed(context.applicationContext) },
        read = storeReader(context.applicationContext)
    )

    suspend fun recall(ownerGoal: String): String {
        if (!sharingAllowed() || ownerGoal.isBlank() || NativeSensitiveInput.detected(ownerGoal)) return ""
        return try {
            val saved = read()
            if (!saved.memoryEnabled || !sharingAllowed()) return ""
            val selected = withContext(Dispatchers.Default) {
                select(AksaraContinuousLearning.restore(saved), ownerGoal)
            }
            // A revoked sharing preference wins over the in-flight memory read.
            if (sharingAllowed()) selected else ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unreadable/invalid memory never blocks device execution, or causes a new store.
            ""
        }
    }

    companion object {
        private const val PREFERENCE = "[Pilihan pengguna] "
        private const val MAX_CONTEXT_CHARS = 1000

        private fun storeReader(context: Context): suspend () -> SavedConversationContext {
            val store = SessionContextStore(context)
            return { store.load() }
        }

        /** A device task only needs relevant owner preferences. Exclude chat history, facts
         * about other people, archived provider answers, procedural lessons and raw editor
         * notes. Chat's normal safe selector operates on this reduced canonical corpus. */
        fun select(saved: SavedConversationContext, goal: String): String {
            if (!saved.memoryEnabled || goal.isBlank() || NativeSensitiveInput.detected(goal)) return ""
            val goalTerms = ContextPolicy.conceptTokens(goal)
            val preferences = saved.memoryNotes.lineSequence().map(String::trim).filter { line ->
                line.startsWith(PREFERENCE) && " => " in line &&
                    NativeMemoryIntegrity.eligibleNote(line) && !NativeSemanticRetrieval.blocksMemory(line)
            }.filter { line ->
                val topic = NativeMemoryIntegrity.revisionTopic(line) ?: return@filter false
                // The generic chat preference/address defaults are not relevant to a device task.
                NativeMemoryIntegrity.topicMentioned(goal, topic) ||
                    ContextPolicy.conceptTokens(topic).any { it in goalTerms }
            }.joinToString("\n")
            if (preferences.isBlank()) return ""
            return ContextPolicy.selectMemory(preferences, goal, enabled = true,
                availableChars = MAX_CONTEXT_CHARS).lineSequence().filter { it.startsWith(PREFERENCE) }
                .take(3).joinToString("\n")
        }

        /**
         * Use the same existing Adaptive chat route with and without selected memory.
         * A bare memoryNotes field on synthesis forces the protected Gemini-only route,
         * while project-inference mode selects a different ILMU model. Avoid synthesis's
         * separate output budget; local typed validation, not model JSON mode or native
         * intent/web tools, owns action admission. Context sharing is scoped only to
         * nonblank memory already consented and selected by recall().
         */
        fun attach(payload: JSONObject, notes: String): JSONObject {
            if (notes.isNotBlank()) payload.put("memoryNotes", notes)
            return payload.put("nativeSynthesis", false)
                .put("equalProviderPool", true)
                .put("contextFallback", notes.isNotBlank())
                .put("nativeIntentRouting", false)
                .put("webSearchEnabled", false)
                .put("allowedNativeHandoffActions", JSONArray())
        }
    }
}
