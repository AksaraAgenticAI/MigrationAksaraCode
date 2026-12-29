package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.Message

/** Section names are the same in both app languages. */
internal enum class InspectorSection(val label:String){INSPECTOR("Inspector"),EVALUATION("Evaluation"),BENCHMARK("Benchmark")}

/**
 * The single Intelligence Inspector, opened from a message's Details. Inspector describes [answer];
 * Evaluation and Benchmark describe the whole app. It only reads recorded values: opening it or changing section never
 * starts an evaluation, a benchmark or a request.
 */
@Composable internal fun ColumnScope.AksaraIntelligenceInspector(state:ChatState,answer:Message?) {
    var section by rememberSaveable{mutableStateOf(InspectorSection.INSPECTOR)}
    // Every section keeps its own position across section changes and rotation.
    val scroll=InspectorSection.entries.associateWith{rememberScrollState()}
    AksaraGlobalSelector(InspectorSection.entries.map{it.label},section.label){label->section=InspectorSection.entries.first{it.label==label}}
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll.getValue(section)).padding(top=8.dp)) {
        AksaraText(if(section!=InspectorSection.INSPECTOR)uiLabel("Whole app","Seluruh aplikasi")
            else if(answer!=null)uiLabel("This message","Mesej ini") else uiLabel("No message selected. Long press a message in Chat, then choose Details.","Tiada mesej dipilih. Tekan lama satu mesej dalam Chat, kemudian pilih Details."),
            size=11f,line=16f,color=AksaraColors.muted)
        Spacer(Modifier.height(8.dp))
        when(section){
            InspectorSection.INSPECTOR->if(answer!=null){MemoryUsed(state,answer);InspectedMessage(answer)}
            InspectorSection.EVALUATION->EvaluationContent(state)
            InspectorSection.BENCHMARK->BenchmarkContent(state)
        }
    }
}

/** How many saved notes went with the question; a tap shows which. A note with another value since is named without that
 * value, because the answer never saw it, and a forgotten one is only counted. */
@Composable private fun MemoryUsed(state:ChatState,answer:Message) {
    val asked=state.messages.getOrNull(state.messages.indexOfFirst{it.id==answer.id}-1)
    if(asked?.role=="user"&&asked.id in state.learning.pendingMemory)
        AksaraSettingsAlignedRow(uiLabel("Memory Change","Perubahan Memori"),{},
            trailing={AksaraText(uiLabel("Pending, nothing changed","Menunggu, belum diubah"),size=12f,color=AksaraUnifiedGlass.secondary)}){AksaraIcon("memory",Modifier.size(21.dp),AksaraColors.foregroundInk)}
    val refs=answer.memoryUsed?:return
    var open by rememberSaveable(answer.id){mutableStateOf(false)}
    val notes=remember(open,refs,state.memoryNotes,state.learning.factStamps){if(open)MemoryBook.find(MemoryBook.entries(state.memoryNotes,state.learning.factStamps),refs,answer.at) else null}
    AksaraSettingsAlignedRow(uiLabel("Memory Used","Memori Digunakan"),{if(refs.isNotEmpty())open=!open},
        trailing={AksaraText(refs.size.toString(),size=14f,weight=600)}){AksaraIcon("memory",Modifier.size(21.dp),AksaraColors.foregroundInk)}
    if(notes!=null)Column(Modifier.fillMaxWidth().padding(start=34.dp,bottom=8.dp).aksaraMotionEntrance("memory-used"),verticalArrangement=Arrangement.spacedBy(7.dp)){
        notes.same.forEach{AksaraText(it.text,size=13f,line=19f)}
        notes.changed.forEach{AksaraText((it.person?.name?:it.topic)+uiLabel(" · changed since this answer"," · berubah selepas jawapan ini"),size=12f,line=17f,color=AksaraColors.muted)}
        if(notes.gone>0)AksaraText(uiLabel("${notes.gone} rewritten or forgotten since","${notes.gone} telah ditulis semula atau dilupakan"),size=12f,line=17f,color=AksaraColors.muted)
    }
    Spacer(Modifier.height(9.dp))
}

@Composable private fun InspectedMessage(answer:Message) {
    val notReported=uiLabel("Not Reported","Tidak dilaporkan")
    val entries=listOfNotNull(
        uiLabel("Role","Peranan") to if(answer.role=="user")uiLabel("Sent","Dihantar") else uiLabel("Received","Diterima"),
        uiLabel("Timestamp","Masa") to java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm",java.util.Locale.ENGLISH).withZone(java.time.ZoneId.of("Asia/Kuala_Lumpur")).format(java.time.Instant.ofEpochMilli(answer.at)),
        uiLabel("Provider","Penyedia") to (answer.provider?.let{ProviderIdentity.displayName(it) ?: it.takeIf{raw->raw.isNotBlank()}} ?: notReported),
        uiLabel("Model","Model") to (LocalChatRoute.modelDisplayName(answer) ?: notReported),
        uiLabel("Research Status","Status kajian") to (answer.researchStatus?.takeIf { it.isNotBlank() }?.let{if(it=="not_requested")uiLabel("Not Requested","Tidak diminta") else it.replace('_',' ')} ?: notReported),
        uiLabel("Source Level","Tahap sumber") to when(answer.evidenceLevel) {
            "page_text" -> uiLabel("Page Text","Teks halaman dirujuk")
            "search_excerpt" -> uiLabel("Search Excerpts","Petikan carian sahaja")
            "grounded_search" -> uiLabel("Grounded Search","Carian berasaskan sumber")
            "links_only" -> uiLabel("Unverified Links","Pautan tanpa pengesahan kandungan")
            "no_external_evidence" -> uiLabel("No External Evidence","Tiada bukti luaran")
            else -> uiLabel("Unverified","Belum disahkan")
        },
        uiLabel("Tools Used","Alat digunakan") to answer.toolsUsed.joinToString(", ").ifBlank { notReported },
        uiLabel("Routing Mode","Mod laluan") to (answer.routingMode?.takeIf{it.isNotBlank()}?.let{if(it in thinkingModeIds)thinkingModeLabel(it) else it} ?: notReported),
        uiLabel("Thinking Target","Sasaran pemikiran") to (answer.thinkingTarget ?: notReported),
        uiLabel("First Token","Token pertama") to (LocalChatRoute.inspectorFirstTokenMs(answer)?.let{"$it ms"} ?: notReported),
        uiLabel("Duration","Tempoh") to (answer.durationMs?.let{"$it ms"} ?: notReported),
        uiLabel("Fallback","Laluan alternatif") to (answer.fallbackUsed?.let{if(it)uiLabel("Yes","Ya") else uiLabel("No","Tidak")} ?: notReported),
        answer.takeIf{it.incomplete}?.let{uiLabel("Response state","Keadaan respons") to uiLabel("Partial","Separa")},
        answer.takeIf{it.role=="assistant"}?.let{row->UnifiedContextEngine.echoedContextMarkers(row.text).takeIf{it.isNotEmpty()}?.let{markers->uiLabel("Echoed context markers (not external evidence)","Penanda konteks diulang (bukan bukti luaran)") to markers.joinToString("\n")}},
        answer.routingAdmission?.let{admission->uiLabel("Routing eligibility","Kelayakan laluan") to when(admission){
            "protected_context"->uiLabel("Protected context · authorized route only","Konteks terlindung · laluan dibenarkan sahaja")
            "consented_context"->uiLabel("Context sharing authorized","Perkongsian konteks dibenarkan")
            "standalone"->uiLabel("Standalone request","Permintaan tersendiri")
            else->admission.replace('_',' ')
        }},
        answer.intentPreflightMs?.let{uiLabel("Intent preflight","Semakan niat") to "$it ms"},
        answer.gatewayRoutingMs?.let{uiLabel("Gateway routing","Laluan Gateway") to "$it ms"},
        answer.providerUsage?.input?.let{uiLabel("Input tokens","Token input") to it.toString()},
        answer.providerUsage?.output?.let{uiLabel("Output tokens","Token output") to it.toString()},
        answer.providerUsage?.total?.let{uiLabel("Total tokens","Jumlah token") to it.toString()},
        answer.providerUsage?.reasoning?.let{uiLabel("Reasoning tokens","Token penaakulan") to it.toString()},
        answer.providerUsage?.cachedInput?.let{uiLabel("Cached input tokens","Token input cache") to it.toString()}
    )
    (if(answer.role=="user")entries.take(2) else entries).forEach { (label,value) ->
        AksaraText(label,size=10f,color=AksaraColors.muted)
        AksaraText(value,size=12f,weight=600)
        Spacer(Modifier.height(9.dp))
    }
}

@Composable private fun notMeasured()=uiLabel("Not measured","Belum diukur")
@Composable private fun measured(value:Any?,unit:String="")=value?.let{"$it$unit"}?:notMeasured()

/** Recorded behaviour of recent requests, retrieval and the owner's ratings. */
@Composable private fun EvaluationContent(state:ChatState) {
    val context=LocalContext.current
    val feedbackRows=remember(context,state.completedRequests){NativeQualityFeedback(context).rows()}
    val notReported=uiLabel("Not reported","Belum dilaporkan")
    SettingsLabel(uiLabel("Latest request","Permintaan terkini"))
    SettingsFact(uiLabel("Provider","Penyedia"),state.lastProvider.ifBlank { notReported })
    SettingsFact("Model",state.lastModel.ifBlank { notReported })
    SettingsFact(uiLabel("Evidence","Bukti"),state.lastEvidenceLevel.ifBlank { notReported })
    SettingsFact("Health RTT",measured(state.healthRoundTripMs," ms"))
    SettingsFact(uiLabel("Request duration","Tempoh permintaan"),measured(state.lastRequestMs," ms"))
    SettingsFact(uiLabel("First token","Token pertama"),measured(state.lastFirstTokenMs," ms"))
    SettingsFact(uiLabel("Requests","Permintaan"),uiLabel("${state.completedRequests} completed, ${state.failedRequests} failed","${state.completedRequests} selesai, ${state.failedRequests} gagal"))
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Latest native request","Permintaan native terkini"))
    state.nativeTrace?.rows(uiLabel("en","ms")=="en")?.forEach{(label,value)->SettingsFact(label,value)}
        ?:AksaraText(uiLabel("No native request in this session yet.","Belum ada permintaan native dalam sesi ini."),size=10f,color=AksaraColors.muted)
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Memory retrieval","Carian memori"))
    SettingsFact(uiLabel("Memory","Memori"),if(state.memoryEnabled)"ON" else "OFF")
    SettingsFact(uiLabel("E5-Small retrieval","Carian E5-Small"),when(state.lastRetrievalStatus){
        "empty"->uiLabel("No eligible memory","Tiada memori layak")
        "not_admitted"->uiLabel("Not requested","Tidak diminta")
        "not_ready"->uiLabel("Index not ready","Indeks belum sedia")
        "timed_out"->uiLabel("Timed out","Had masa")+ " · "+measured(state.lastRetrievalMs," ms")
        "unavailable"->uiLabel("Unavailable","Tidak tersedia")
        else->measured(state.lastRetrievalMs," ms")
    })
    SettingsFact(uiLabel("Semantic matches","Padanan semantik"),state.lastSemanticMatches.toString())
    SettingsFact(uiLabel("Graph matches","Padanan graf"),state.lastGraphMatches.toString())
    SettingsFact(uiLabel("Stored notes","Nota tersimpan"),state.memoryNotes.length.toString()+uiLabel(" characters"," aksara"))
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Document intelligence","Kecerdasan dokumen"))
    SettingsFact(uiLabel("Indexed chunks","Bahagian diindeks"),state.lastDocumentChunks.toString())
    SettingsFact(uiLabel("Selected chunks","Bahagian dipilih"),state.lastDocumentSelectedChunks.toString())
    SettingsFact(uiLabel("Local retrieval","Carian setempat"),measured(state.lastDocumentRetrievalMs," ms"))
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Owner feedback","Maklum balas pemilik"))
    SettingsFact(uiLabel("Recorded ratings","Penilaian direkodkan"),feedbackRows.size.toString())
    SettingsFact(uiLabel("Positive","Positif"),feedbackRows.count{it.good}.toString())
}

/** Saved benchmark history plus on-device performance. A new benchmark starts only from an explicit command in Chat. */
@Composable private fun BenchmarkContent(state:ChatState) {
    val context=LocalContext.current
    val rows=remember(context,state.completedRequests){NativeThinkingBenchmark(context).rows()}
    val latencies=rows.map{it.ms}
    SettingsLabel(uiLabel("Benchmark history","Sejarah benchmark"))
    SettingsFact(uiLabel("Samples","Sampel"),rows.size.toString())
    SettingsFact(uiLabel("Pass rate","Kadar lulus"),if(rows.isEmpty())notMeasured() else rows.count{it.status=="LULUS"}.toString()+" / "+rows.size)
    SettingsFact(uiLabel("P50 latency","Latensi P50"),measured(latencyPercentile(latencies,.50)," ms"))
    SettingsFact(uiLabel("P95 latency","Latensi P95"),measured(latencyPercentile(latencies,.95)," ms"))
    rows.takeLast(4).asReversed().forEach { row ->
        AksaraText(row.mode+" · "+row.fixture+" · "+row.status+" · "+row.ms+" ms",size=10f,color=AksaraUnifiedGlass.secondary)
    }
    Spacer(Modifier.height(8.dp))
    SettingsLabel("On-Device LLM")
    val local by LocalChatTelemetry.state.collectAsState()
    SettingsFact("Model",measured(local.modelName))
    SettingsFact("Runtime","llama.cpp")
    SettingsFact(uiLabel("Execution","Pelaksanaan"),uiStatusLabel(local.status))
    SettingsFact(uiLabel("Available RAM at load","RAM tersedia semasa dimuat"),measured(local.availableRamMiB," MiB"))
    SettingsFact(uiLabel("Model-load PSS delta","Perubahan PSS semasa model dimuat"),measured(local.modelLoadPssDeltaMiB," MiB"))
    SettingsFact(uiLabel("Peak sampled app PSS","Puncak sampel PSS aplikasi"),measured(local.peakSampledPssMiB," MiB"))
    SettingsFact(uiLabel("Model loading time","Masa memuat model"),measured(local.loadingMs," ms"))
    SettingsFact(uiLabel("Prompt prefill","Prefill prompt"),measured(local.prefillMs," ms"))
    SettingsFact(uiLabel("First-token latency (runtime)","Latensi token pertama (runtime)"),measured(local.firstTokenMs," ms"))
    val rate=local.generationMs?.takeIf{it>0}?.let{ms->local.outputTokens?.let{tokens->tokens*1000.0/ms}}
    SettingsFact(uiLabel("Output tokens/s (end-to-end)","Token output/s (hujung ke hujung)"),measured(rate?.let{String.format(java.util.Locale.ROOT,"%.2f",it)}))
    SettingsFact(uiLabel("Context window","Tetingkap konteks"),measured(local.contextTokens," tokens"))
    SettingsFact(uiLabel("Input tokens","Token input"),measured(local.promptTokens))
    SettingsFact(uiLabel("Output tokens","Token output"),measured(local.outputTokens))
    SettingsFact(uiLabel("Thermal status at load","Status haba semasa dimuat"),measured(local.thermal))
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Device","Peranti"))
    SettingsFact(uiLabel("App memory","Memori aplikasi"),(android.os.Debug.getPss().coerceAtLeast(0)/1024).toString()+" MB PSS")
    SettingsFact(uiLabel("Resource governor","Pengawal sumber"),uiStatusLabel(if(NativeResourceGovernor.allowExtraWork(context))"Normal" else "Restricted"))
}

/** Nearest lower rank of the recorded samples; null while nothing has been measured. */
internal fun latencyPercentile(samples:List<Long>,fraction:Double):Long? =
    samples.sorted().let{it.getOrNull(((it.size-1)*fraction).toInt())}
