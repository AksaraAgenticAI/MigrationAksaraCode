package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.*
import my.aksara.nativeapp.core.storage.*

data class ChatState(val messages: List<Message> = emptyList(), val archive: List<Message> = emptyList(), val busy: Boolean = false,
    val error: String? = null, val providers: List<Pair<String, String>> = emptyList(), val providerDetails: Map<String, String> = emptyMap(), val providerHealth: ProviderHealthSnapshot? = null, val sessionStarts: List<String> = emptyList(), val mode: String = "adaptive", val loaded: Boolean = false, val nextJourney: String? = null,
    val memoryEnabled: Boolean = true, val memoryNotes: String = "", val summaryStatus: String = "not_requested",
    val learning:LearningSnapshot=LearningSnapshot(),
    val resumedFromHistory: Boolean = false,
    val lastProvider: String = "", val lastModel: String = "", val lastResearchStatus: String = "", val lastToolsUsed: List<String> = emptyList(),
    val lastEvidenceLevel: String = "not_checked", val lastReviewApplied: Boolean? = null,
    val capabilities: List<P3Intelligence.Capability> = emptyList(),
    val modelRegistry: List<P3Intelligence.ModelInfo> = emptyList(),
    val pendingDrafts: List<PendingDraft> = emptyList(),
    val completedRequests: Int = 0, val failedRequests: Int = 0,
    val executionTools:Map<String,String> = emptyMap(), val nativeTrace:NativeRequestTrace?=null, val responsePhase: String = "idle", val lastRequestMs:Long?=null, val lastFirstTokenMs:Long?=null, val healthRoundTripMs:Long?=null, val providerRefreshing:Boolean=false,
    val restoredWorkspace:my.aksara.nativeapp.core.storage.WorkspaceCheckpoint?=null,
    val lastRetrievalMs:Long?=null, val lastSemanticMatches:Int=0, val lastGraphMatches:Int=0,
    val lastDocumentRetrievalMs:Long?=null, val lastDocumentChunks:Int=0, val lastDocumentSelectedChunks:Int=0,
    val operationStartedElapsedMs:Long?=null, val saraTurn:Boolean=false,
    val personalGoals:List<PersonalGoal> = emptyList(), val goalStatus:String="",
    val saraReceiptId:String?=null,val saraReceiptUntilElapsedMs:Long=0L,
    val dreamingExecutionStatus:String?=null, val executionToolNames:Map<String,Pair<String,String>> = emptyMap())

/** Real request stages only; no simulated provider connection or fake progress %. */
internal object ChatResponseLifecycle {
    fun label(phase:String,english:Boolean=false):String = if(english)when(phase){
        "saving" -> "Saving message"
        "context" -> "Preparing context"
        "recall" -> "Retrieving local session memory"
        "embedding_install" -> "Installing E5-Small semantic model"
        "native_tool" -> "Running native tools"
        "semantic_intent" -> "Resolving intent · Semantic Routing"
        "local_preparing" -> "Preparing local model"
        "local_loading" -> "Loading local model"
        "local_prefill" -> "Reading local context"
        "local_generating" -> "Generating locally"
        "connecting" -> "Connecting to backend"
        "provider_connecting" -> "Connecting to provider..."
        "researching" -> "Searching for information..."
        "streaming" -> "Generating response"
        "dreaming_memory" -> "Dreaming Memory is working..."
        "finalizing" -> "Saving conversation"
        "reflecting" -> "Evaluating experience"
        else -> ""
    }else when(phase) {
        "saving" -> "Menyimpan mesej"
        "context" -> "Menyediakan konteks"
        "recall" -> "Mencari ingatan sesi setempat"
        "embedding_install" -> "Memasang model semantik E5-Small"
        "native_tool" -> "Menyemak modul native"
        "semantic_intent" -> "Memahami niat · Semantic Routing"
        "local_preparing" -> "Menyediakan model tempatan"
        "local_loading" -> "Memuatkan model tempatan"
        "local_prefill" -> "Membaca konteks tempatan"
        "local_generating" -> "Menjana secara tempatan"
        "connecting" -> "Menghubungi backend"
        "provider_connecting" -> "Menghubungi provider..."
        "researching" -> "Mencari maklumat..."
        "streaming" -> "Menjana respons"
        "dreaming_memory" -> "Dreaming Memory sedang bekerja..."
        "finalizing" -> "Menyimpan perbualan"
        "reflecting" -> "Menilai pengalaman"
        else -> ""
    }
}

internal fun ChatState.visibleSaraReceipt(now: Long): String? {
    if (now >= saraReceiptUntilElapsedMs) return null
    return when (saraReceiptId) {
        "sara.di.retry.active", "sara.di.offline.local", "sara.di.cancellation.requested" ->
            saraReceiptId.takeIf { busy && saraTurn && responsePhase !in setOf("finalizing","dreaming_memory") }
        else -> saraReceiptId
    }
}
