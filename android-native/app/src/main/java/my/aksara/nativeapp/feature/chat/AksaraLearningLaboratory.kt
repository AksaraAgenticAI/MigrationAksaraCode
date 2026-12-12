package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.NativeMemoryDefaults

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable internal fun AksaraLearningLaboratory(state:ChatState){
    val m=state.learning
    AksaraText(uiLabel("Skill lifecycle · local observations","Skill lifecycle · pemerhatian setempat"),size=11f,color=AksaraSemanticColour.secondary)
    AksaraText("Memori: "+if(state.memoryEnabled)"ON" else "OFF",size=11f,color=AksaraColors.muted)
    if(!state.memoryEnabled){
        AksaraText(uiLabel("Memory is off. Learning collection and display are paused.","Memori OFF. Pengumpulan dan paparan pembelajaran dihentikan."),size=11f,color=AksaraColors.muted)
        return
    }
    CognitivePulse(m)
    val runtime by NativeRuntimeBus.state.collectAsState()
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            AksaraText(uiLabel("Tool activity","Aktiviti alat"),size=13f,weight=650)
            runtime.metrics.entries.sortedByDescending{it.value.calls}.take(12).forEach{(id,metric)->
                LearningBar(id,metric.success,metric.calls)
                AksaraText("${metric.success}/${metric.calls} hasil OK · terakhir ${metric.lastMs} ms",size=10f,color=AksaraColors.muted)
            }
            AksaraText(uiLabel("Successful-result rate, not factual accuracy or an IQ score.","Kadar hasil OK, bukan ketepatan fakta atau skor IQ."),size=10f,color=AksaraColors.muted)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText("Learning activity",size=13f,weight=650)
            val values=listOf("Refleksi" to m.reviews,"Cubaan semakan model" to m.attempts,"Draf model diterima" to m.proposals,
                "Penggunaan kemahiran" to m.uses,"Evolusi versi" to m.evolutions,"Kegagalan request" to m.failures)
            val max=values.maxOf{it.second}.coerceAtLeast(1)
            values.forEach{(label,value)->LearningBar(label,value,max)}
            AksaraText(uiLabel("Scale relative to the highest count. Not an intelligence score.","Skala relatif kepada bilangan tertinggi. Bukan skor kecerdasan."),size=10f,line=15f,color=AksaraColors.muted)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText("Memory & skill library",size=13f,weight=650)
            LearningBar("Memori aksara",m.memoryChars,NativeMemoryDefaults.MAX_NOTE_CHARS)
            LearningBar("Draf menunggu kelulusan",m.drafts,12)
            AksaraText("Aktif: ${m.skills} · Semak usia: ${m.stale} · Rollback: ${m.rollbacks}",size=11f)
            val votes=m.positive+m.negative
            if(votes>0){
                LearningBar("Maklum balas baik",m.positive,votes)
                LearningBar("Maklum balas buruk",m.negative,votes)
            }
        }
    }
    AksaraText(uiLabel("Skills, tests & audit","Kemahiran, ujian & audit"),size=13f,weight=650,color=AksaraSemanticColour.primary)
    m.detail.forEach{s->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                AksaraText(s.topic+" · v"+s.revision,size=12f,weight=600)
                AksaraText("Digunakan: ${s.uses} · Baik: ${s.positive} · Buruk: ${s.negative}"+if(s.retired)" · Tidak aktif" else if(s.stale)" · Perlu semakan usia" else "",size=10f,line=14f,color=AksaraColors.muted)
            }
        }
    }
    val checks=remember { NativeLearningQuality.benchmark() }
    checks.forEach{(label,ok)->AksaraText((if(ok)uiLabel("PASS · ","LULUS · ") else uiLabel("FAIL · ","GAGAL · "))+label,size=10.5f,color=if(ok)AksaraSemanticColour.success else AksaraSemanticColour.error)}
    AksaraText(uiLabel("Learning audit · last 8 events","Learning audit · 8 peristiwa terakhir"),size=12f,weight=650,color=AksaraSemanticColour.primary)
    m.events.forEach{AksaraText(it,size=10f,line=15f,color=AksaraColors.muted)}
}
@Composable private fun LearningBar(label:String,value:Int,max:Int){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        AksaraText(label,size=10.5f,color=AksaraColors.muted)
        AksaraText(value.toString(),size=11f,weight=650)
    }
    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(8.dp)).background(AksaraColors.border)){
        Box(Modifier.fillMaxWidth((value.toFloat()/max.coerceAtLeast(1)).coerceIn(0f,1f)).fillMaxHeight().background(AksaraColors.foregroundInk))
    }
}

@Composable private fun CognitivePulse(m:LearningSnapshot){
    val samples=m.samples
    val good=samples.filter{!it.failed&&it.latencyMs>0}
    val foregroundInk=AksaraColors.foregroundInk
    val muted=AksaraColors.muted
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText(uiLabel("Cognitive Observatory V3 · 24 hours","Cognitive Observatory V3 · 24 jam"),size=13f,weight=650)
            if(good.isNotEmpty()){
                val recent=good.takeLast(24)
                val max=recent.maxOf{it.latencyMs}.coerceAtLeast(1L)
                Canvas(Modifier.fillMaxWidth().height(64.dp)){
                    val step=size.width/(recent.size.coerceAtLeast(1))
                    recent.forEachIndexed{i,s->
                        val height=(s.latencyMs.toFloat()/max)*size.height
                        drawLine(foregroundInk,Offset((i+0.5f)*step,size.height),Offset((i+0.5f)*step,size.height-height),strokeWidth=(step*0.65f).coerceAtLeast(1f))
                    }
                }
                AksaraText("Purata "+(good.map{it.latencyMs}.average()/1000.0).let{String.format(java.util.Locale.ROOT,"%.1f s",it)}+" · "+good.size+" sampel · puncak "+max+" ms",size=10f,color=muted)
            }
            if(good.size>=3){
                val sorted=good.map{it.latencyMs}.sorted()
                val p90=sorted[(kotlin.math.ceil(sorted.size*0.9).toInt()-1).coerceIn(0,sorted.lastIndex)]
                AksaraText("P90 masa respons: "+p90+" ms · "+good.size+" sampel",size=10f,color=muted)
            }
            if(samples.isNotEmpty()){
                LearningBar("Respons dengan retrieval",samples.count{it.retrieved>0},samples.size)
                LearningBar("Respons tanpa kegagalan",samples.count{!it.failed},samples.size)
                LearningBar("Jurang bukti",samples.count{it.gap},samples.size)
                LearningBar("Kegagalan",samples.count{it.failed},samples.size)
                LearningBar("Semakan model dilaporkan",samples.count{it.reviewed},samples.size)
                LearningBar("Konteks sejarah terakhir (aksara)",samples.last().contextChars,28000)
            }
            LearningBar("Kuota refleksi hari ini",m.dailyReviews,12)
            if(m.skillChecks>0) LearningBar("Ujian kontrak lulus",m.skillPasses,m.skillChecks)
            AksaraText(uiLabel("Local metrics; up to 96 samples. Not model accuracy.","Metrik setempat; maksimum 96 sampel. Bukan ketepatan model."),size=10f,color=muted)
        }
    }
}
