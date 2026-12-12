package my.aksara.nativeapp.feature.chat

import java.util.Locale
import my.aksara.nativeapp.core.storage.Message

/** Only coarse, allowlisted topic categories leave this local classifier. Never echo private notes. */
internal data class AmbientProfile(val language:String="ms",val preferredCategories:Set<String> = emptySet()) {
    companion object {
        private val english=Regex("""\b(the|what|how|why|would|could|should|please|explain|about|this|that|want|with|from|tell|your|have|can|english)\b""",RegexOption.IGNORE_CASE)
        private val malay=Regex("""\b(aku|kau|saya|awak|anda|nak|boleh|macam|mana|apa|kenapa|sebab|dah|belum|yang|untuk|dengan|tolong|jangan|ni|tu|bahasa|melayu)\b""",RegexOption.IGNORE_CASE)
        private val categories=linkedMapOf(
            "science" to setOf("sains","science","fizik","physics","kuantum","quantum","astronomi","astronomy","teknologi","technology","coding","programming","kod","code"),
            "creative" to setOf("puisi","poetry","sastera","novel","writing","menulis","karya","cerpen","lukisan","drawing","design","art","reka"),
            "philosophy" to setOf("falsafah","philosophy","filosofi","eksistensial","existential","etika","ethics","logik","logic"),
            "humour" to setOf("humor","humour","joke","jokes","jenaka","lawak","komedi","comedy"),
            "reflection" to setOf("renungan","reflection","curiosity","perspektif","perspective")
        )
        fun activeUsers(messages:List<Message>):List<Message> =
            messages.asReversed().asSequence().filter{it.role=="user"&&!it.incomplete&&!McpChatTools.privateHistoryRow(it)}.take(3).toList()

        fun derive(state:ChatState,active:List<Message> = activeUsers(state.messages)):AmbientProfile {
            val prior=if(state.memoryEnabled)state.archive.asReversed().asSequence().filter{it.role=="user"&&!it.incomplete&&!McpChatTools.privateHistoryRow(it)}.take(6).toList()else emptyList()
            val safeActive=active.map{it.text.take(500)}.filter{!NativeSemanticRetrieval.isPrivate(it)}
            val safePrior=prior.map{it.text.take(500)}.filter{!NativeSemanticRetrieval.isPrivate(it)}
            val lang=language(safeActive.ifEmpty{safePrior})
            if(!state.memoryEnabled)return AmbientProfile(lang)
            val explicitNotes=state.memoryNotes.lineSequence().filter{it.startsWith("[Pilihan pengguna] ")}
                .take(12).map{it.removePrefix("[Pilihan pengguna] ").take(300)}
                .filter{!NativeSemanticRetrieval.isPrivate(it)}.toList()
            val words=ContextPolicy.conceptTokens((safeActive+safePrior+explicitNotes).joinToString(" ").take(4000))
            val preferred=categories.filterValues{aliases->aliases.any{it in words}}.keys.take(3).toSet()
            return AmbientProfile(lang,preferred)
        }

        internal fun language(texts:List<String>):String {
            for(text in texts.take(3)){
                val normalized=text.lowercase(Locale.ROOT)
                if(Regex("""\b(?:reply|respond|speak|answer|write)\s+(?:in\s+)?english\b""").containsMatchIn(normalized))return "en"
                if(Regex("""\b(?:jawab|balas|guna|cakap)\s+(?:dalam\s+)?(?:bahasa\s+)?melayu\b""").containsMatchIn(normalized))return "ms"
                val en=english.findAll(normalized).count()
                val ms=malay.findAll(normalized).count()
                if(en>=3&&en>=ms+2)return "en"
                if(ms>=2&&ms>=en)return "ms"
            }
            return "ms"
        }
    }
}
