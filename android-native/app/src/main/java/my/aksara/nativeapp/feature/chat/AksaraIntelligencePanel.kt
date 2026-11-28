package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.NativeSkillRegistryV9

internal object IntelligenceCatalogue{
    data class Entry(val title:String,val subtitle:String,val icon:String)
    val entries=listOf(
        Entry("Skill Intelligence","150 playbook · aktiviti sebenar","grid"),
        Entry("Cognitive Engine","Strategi dan profil respons","brain"),
        Entry("Memory Architecture","Ingatan, retrieval dan pemilihan konteks","book"),
        Entry("Continuous Learning","Draf, revisi dan kemahiran","research"),
        Entry("Knowledge Intelligence","Hubungan topik dan fakta","network"),
        Entry("Identity & Personality","Identiti Native dan konsistensi bahasa","home"),
        Entry("Evidence Intelligence","Bukti, sumber dan had semakan","shield"),
        Entry("Intelligence Benchmark","Kontrak setempat dan ujian model","code"),
        Entry("Evolution Analytics","Maklum balas, sejarah versi dan kegagalan","activity")
    )
}
@Composable internal fun AksaraIntelligencePanel(state:ChatState,onBack:()->Unit,onDetail:(Boolean)->Unit,onAsk:(String)->Unit){
    var page by rememberSaveable{mutableStateOf("")}
    LaunchedEffect(page){onDetail(page.isNotBlank())}
    BackHandler{if(page.isNotBlank())page="" else onBack()}
    val context=LocalContext.current
    val m=state.learning
    fun ask(q:String){if(!state.busy&&q.isNotBlank())onAsk(q)}
    if(page.isBlank()){
        AksaraText("Native Cognitive Architecture · V9",size=10.5f,color=AksaraColors.gold)
        IntelligenceCatalogue.entries.forEach{entry->
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp,border=AksaraModalStyle.border){
                Row(Modifier.fillMaxWidth().clickable{page=entry.title}.padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    AksaraIcon(entry.icon,Modifier.size(20.dp))
                    Column(Modifier.weight(1f)){
                        AksaraText(entry.title,size=12f,weight=650)
                        AksaraText(entry.subtitle,size=9.5f,line=12f,color=AksaraColors.muted)
                    }
                    AksaraText("›",size=18f,color=AksaraColors.gold)
                }
            }
        }
        return
    }
    AksaraButton("‹ Kembali",{page=""},Modifier.fillMaxWidth(),height=33.dp)
    AksaraText(page,size=16f,weight=700,family=AksaraTypography.heading)
    AksaraText(IntelligenceCatalogue.entries.first{it.title==page}.subtitle,size=11f,color=AksaraColors.gold)
    when(page){
        "Skill Intelligence"->{
            AksaraSkillContent(state)
        }
        "Cognitive Engine"->{
            val trace=state.nativeTrace
            if(trace==null)IntelligenceNote("Belum ada permintaan Native dalam sesi ini.")
            else trace.rows().filter{it.first in setOf("Mod permintaan","Bajet output (sasaran)","Task","Effort","Domain","Format","Strategi","Kedalaman","Playbook","Outcome","Format audit")}.forEach{(k,v)->IntelligenceFact(k,v)}
            IntelligenceFact("Native System Bridge",NativeToolRouter.Tool.entries.size.toString()+" alat berdaftar")
            IntelligenceFact("Alat terakhir",state.lastToolsUsed.joinToString().ifBlank{"Belum digunakan"})
            IntelligenceFact("Status data",state.lastResearchStatus.ifBlank{"Belum disemak"})
            val bridge by NativeRuntimeBus.state.collectAsState()
            bridge.metrics.toList().take(14).forEach{(id,m)->IntelligenceFact(id,m.success.toString()+"/"+m.calls+" · "+m.lastMs+" ms")}
            bridge.latest.toList().takeLast(12).forEach{(id,event)->IntelligenceFact(id,event.status)}
            IntelligenceNote("Event bus setempat; alat berdaftar bukan jaminan tersedia. Diagnostik Linux hanya arahan versi yang dibenarkan. Strategi berbilang alat menjadi berjujukan apabila rekod memori menunjukkan kegagalan berulang.")
            IntelligenceFact("Respons selesai",state.completedRequests.toString())
            IntelligenceFact("Kegagalan",state.failedRequests.toString())
            IntelligenceNote("Profil berdasarkan strategi sebenar dan sampel, bukan skor IQ atau jaminan ketepatan.")
            NativeEvolution.recommendations(m).forEach{IntelligenceNote(it)}
        }
        "Memory Architecture"->{
            IntelligenceFact("Memori",if(state.memoryEnabled)"ON" else "OFF")
            if(state.memoryEnabled){
                IntelligenceFact("Nota tersimpan",m.memoryChars.toString()+" aksara")
                IntelligenceFact("Sesi arkib",groupSessions(state.archive,state.sessionStarts).size.toString())
                state.nativeTrace?.let{t->
                    IntelligenceFact("Nota dipilih pada request terakhir",t.selectedNotes.toString()+" baris / "+t.noteChars+" aksara")
                    IntelligenceFact("Ringkasan",t.summaryChars.toString()+" aksara")
                    IntelligenceFact("Episodik",t.episodicChars.toString()+" aksara")
                }
                IntelligenceNote("Retrieval biasa berjalan automatik mengikut konteks. Untuk arkib setempat, tanya dalam Bilik Antara: ingat semula tentang projek Linux.")
                IntelligenceNote("Rujukan cloud kekal eksplisit: rujuk sesi lama: topik. Memori OFF dihormati.")
            }
        }
        "Continuous Learning"->{
            AksaraLearningLaboratory(state)
            if(state.memoryEnabled){
                IntelligenceNote("Kitaran evolusi: pengalaman berulang → calon prosedur → ujian kontrak → draf → kelulusan → retrieval. Model tidak melatih semula beratnya.")
                IntelligenceNote("Pembelajaran berjalan dalam chat. Taip draf kemahiran, uji draf: nombor, atau kurikulum pembelajaran. Kelulusan dan rollback kekal arahan eksplisit; tiada promosi autonomi.")
                IntelligenceNote("Untuk pembetulan: pembetulan pengalaman: topik => prosedur. Kemahiran asal tidak ditukar tanpa arahan pengguna.")
            }
        }
        "Knowledge Intelligence"->{
            if(!state.memoryEnabled)IntelligenceNote("Memori OFF.") else{
                val links=remember(state.archive,state.messages){P3Intelligence.topicLinks((state.archive+state.messages).distinctBy{it.id}.takeLast(300))}
                links.take(12).forEach{IntelligenceFact(it.first+" + "+it.second,it.mentions.toString()+" sebutan")}
                if(links.isEmpty())IntelligenceNote("Belum ada hubungan topik yang dikesan.")
                val nodes=remember(state.memoryNotes,m.detail){MaturityKnowledgeGraph.nodes(state.memoryNotes,m.detail)}
                val edges=remember(nodes){MaturityKnowledgeGraph.edges(nodes)}
                IntelligenceFact("Node kemahiran / fakta pengguna",nodes.size.toString())
                edges.forEach{edge->IntelligenceFact(edge.first.topic+" ↔ "+edge.second.topic,edge.first.kind+" / "+edge.second.kind+" · "+edge.overlap+" istilah berkaitan")}
                if(edges.isEmpty())IntelligenceNote("Belum ada hubungan memori berstruktur.")
                IntelligenceFact("Rekod sumber dilaporkan",m.evidenceLinks.size.toString())
                m.evidenceLinks.groupBy{it.batch}.values.toList().takeLast(4).forEach{batch->
                    IntelligenceFact("Kumpulan sumber",batch.first().level+" · "+batch.size+" pautan")
                    batch.forEach{source->IntelligenceNote(source.title+" · "+source.url)}
                }
                m.factStamps.takeLast(8).forEach{stamp->IntelligenceFact(stamp.topic,"Revisi "+stamp.revision+" · "+java.text.DateFormat.getDateInstance().format(java.util.Date(stamp.at)))}
                IntelligenceNote("Sumber dalam respons yang sama bukan bukti bebas atau pengesahan hubungan fakta.")
                IntelligenceNote("Hubungan co-occurrence dan padanan istilah, bukan fakta disahkan. Fakta pengguna ialah kenyataan pengguna, bukan sumber bebas. Tanya graf bukti atau masa fakta untuk rekod sumber dan revisi.")
            }
        }
        "Identity & Personality"->{
            IntelligenceNote(NativeIdentity.answer("Siapa kau?").orEmpty())
            IntelligenceFact("Provider respons terakhir",state.lastProvider.ifBlank{"Belum dilaporkan"})
            IntelligenceFact("Model sebenar",state.lastModel.ifBlank{"Belum dilaporkan"})
            listOf("Siapa kau?","Sape ko?","Siapa aku?","Model apa kau guna sekarang?").forEach{q->
                val expected=q in listOf("Siapa kau?","Sape ko?")
                IntelligenceFact(q,if((NativeIdentity.answer(q)!=null)==expected)"LULUS" else "GAGAL")
            }
            IntelligenceNote("Kontrak identiti setempat tidak membuktikan persona semua provider cloud. Ujian respons merentas provider masih diperlukan.")
        }
        "Evidence Intelligence"->{
            IntelligenceFact("Tahap bukti terakhir",state.lastEvidenceLevel)
            IntelligenceFact("Carian terakhir",state.lastResearchStatus.ifBlank{"Belum dilaporkan"})
            IntelligenceFact("Semakan model",state.lastReviewApplied?.toString()?:"Belum dilaporkan")
            state.nativeTrace?.audit?.filterKeys{it.contains("Claim",true)||it.contains("Evidence",true)||it.contains("Quote",true)||it.contains("Conflict",true)}?.forEach{(k,v)->IntelligenceFact(k,v)}
            IntelligenceNote("Padanan petikan dan konflik calon bukan pengesahan fakta bebas.")
        }
        "Intelligence Benchmark"->{
            val checks=remember{NativeEvolution.benchmark()+MaturityContracts.evaluate()}
            checks.forEach{(k,v)->IntelligenceFact(k,if(v)"LULUS" else "GAGAL")}
            if(checks.isNotEmpty())IntelligenceFact("Kontrak",checks.count{it.second}.toString()+"/"+checks.size)
            IntelligenceNote("Taip benchmark thinking dalam chat untuk menguji Cahaya dan Gelap dengan fixture yang sama. Benchmark model kekal sebagai ujian Gemini asal. Tiada inferens tambahan apabila halaman dibuka.")
            if(state.memoryEnabled){
                val rows=remember(context,state.messages){NativeThinkingBenchmark(context).rows()}
                rows.takeLast(16).reversed().forEach{r->IntelligenceFact(r.build+" · "+r.mode+" · "+r.fixture,r.status+" · "+r.provider+" / "+r.model+" · "+r.ms+" ms")}
                if(rows.isEmpty())IntelligenceNote("Belum ada sejarah benchmark thinking.")
            }
            IntelligenceNote("Perbandingan sah memerlukan fixture, model dan keadaan ujian setara. Bukan skor IQ.")
        }
        "Evolution Analytics"->{
            val feedback=remember(context){NativeQualityFeedback(context)}
            var rows by remember{mutableStateOf(feedback.rows())}
            IntelligenceNote("Maklum balas respons tersedia terus dalam Bilik Antara.")
            rows.groupBy{it.version}.entries.toList().takeLast(10).forEach{(v,samples)->IntelligenceFact("Build "+v,samples.count{it.good}.toString()+"/"+samples.size+" baik")}
            rows.groupBy{it.provider+" · "+it.model+" · "+it.task}.entries.toList().takeLast(12).forEach{(k,samples)->IntelligenceFact(k,samples.count{it.good}.toString()+"/"+samples.size+" baik")}
            if(rows.isEmpty())IntelligenceNote("Belum ada undian pengguna.")
            if(state.memoryEnabled){
                IntelligenceFact("Refleksi",m.reviews.toString());IntelligenceFact("Evolusi / rollback",m.evolutions.toString()+" / "+m.rollbacks)
                IntelligenceFact("Gagal / jurang bukti (24 jam)",m.samples.count{it.failed}.toString()+" / "+m.samples.count{it.gap})
                m.events.forEach{IntelligenceNote(it)}
                NativeEvolution.recommendations(m).forEach{IntelligenceNote(it)}
            }
            IntelligenceNote("Undian pemilik, bukan skor kebenaran. Versi lama tanpa metadata dilabel unknown. Tiada routing automatik berdasarkan sampel kecil.")
            var confirm by remember{mutableStateOf(false)}
            AksaraButton(if(confirm)"Sahkan padam penilaian" else "Padam penilaian",{if(confirm){feedback.clear();rows=emptyList();confirm=false}else confirm=true},Modifier.fillMaxWidth(),height=34.dp,enabled=rows.isNotEmpty())
        }
    }
}
@Composable private fun IntelligenceNote(value:String)=AksaraText(value,size=11f,line=16f,color=AksaraColors.muted)
@Composable private fun IntelligenceFact(k:String,v:String){
    Column(Modifier.fillMaxWidth().padding(vertical=3.dp)){
        AksaraText(k,size=10f,color=AksaraColors.muted)
        AksaraText(v,size=12f,line=17f)
    }
}
@Composable private fun IntelligenceInput(value:String,onChange:(String)->Unit,hint:String){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=10.dp){
        Column(Modifier.padding(9.dp)){
            AksaraText(hint,size=10f,color=AksaraColors.muted)
            BasicTextField(value,onChange,Modifier.fillMaxWidth(),textStyle=AksaraTypography.style(12f,17f),cursorBrush=androidx.compose.ui.graphics.SolidColor(AksaraColors.gold),singleLine=true)
        }
    }
}

@Composable internal fun AksaraSkillContent(state:ChatState){
            val registry=NativeSkillRegistryV9.catalogue
            val bus by NativeRuntimeBus.state.collectAsState()
            val selected=state.nativeTrace?.coreSkills.orEmpty()
            IntelligenceFact("Skill berdaftar",registry.size.toString()+" · 100 asli + 40 NVIDIA + 10 Hermes")
            IntelligenceFact("Domain",registry.map{it.domain}.distinct().size.toString())
            IntelligenceFact("Dipilih Android · permintaan terakhir",registry.filter{it.id in selected}.joinToString{it.title}.ifBlank{"Belum ada pemilihan cloud"})
            IntelligenceFact("Diterima Gateway · permintaan terakhir",state.nativeTrace?.acceptedCoreSkills?.let{ids->registry.filter{it.id in ids}.joinToString{it.title}.ifBlank{"Tiada"}}?:"Belum dilaporkan")
            IntelligenceFact("Outcome request",state.nativeTrace?.outcome?:"Belum dilaporkan")
            val metrics=if(state.memoryEnabled)bus.metrics.filterKeys{it.startsWith("skill.v9.")}else emptyMap()
            IntelligenceFact("Skill pernah dipilih (sesi proses)",metrics.size.toString()+" / "+registry.size)
            registry.groupBy{it.domain}.forEach{(domain,skills)->
                val observed=skills.count{metrics.containsKey("skill.v9."+it.id)}
                IntelligenceFact(domain,observed.toString()+" / "+skills.size+" pernah dipilih · "+skills.joinToString{it.title})
            }
            if(state.memoryEnabled)AksaraLearningLaboratory(state)
            else IntelligenceNote("Memori OFF: pembelajaran dihormati.")
            IntelligenceNote("Adaptasi luar ialah panduan teks, bukan runtime NVIDIA/Hermes. Pemilihan dan penerimaan gateway bukan bukti hasil kemahiran berjaya. Pengukuran setempat ialah aktiviti proses; draf, kelulusan dan rollback guna ledger sedia ada.")
}
