package my.aksara.nativeapp.feature.chat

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
    AksaraText("Skill lifecycle · pemerhatian setempat",size=11f,color=AksaraColors.gold)
    AksaraText("Memori: "+if(state.memoryEnabled)"ON" else "OFF",size=11f,color=AksaraColors.muted)
    if(!state.memoryEnabled){
        AksaraText("Memori OFF. Pengumpulan dan paparan pembelajaran dihentikan.",size=11f,color=AksaraColors.muted)
        return
    }
    CognitivePulse(m)
    val runtime by NativeRuntimeBus.state.collectAsState()
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            AksaraText("Aktiviti alat · proses semasa",size=13f,weight=650)
            if(runtime.metrics.isEmpty())AksaraText("Belum ada sampel alat.",size=10f,color=AksaraColors.muted)
            runtime.metrics.entries.sortedByDescending{it.value.calls}.take(12).forEach{(id,metric)->
                LearningBar(id,metric.success,metric.calls)
                AksaraText("${metric.success}/${metric.calls} hasil OK · terakhir ${metric.lastMs} ms",size=10f,color=AksaraColors.muted)
            }
            AksaraText("Kadar hasil OK, bukan ketepatan fakta atau skor IQ.",size=10f,color=AksaraColors.muted)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText("Learning activity",size=13f,weight=650)
            val values=listOf("Refleksi" to m.reviews,"Cubaan semakan model" to m.attempts,"Draf model diterima" to m.proposals,
                "Penggunaan kemahiran" to m.uses,"Evolusi versi" to m.evolutions,"Kegagalan request" to m.failures)
            val max=values.maxOf{it.second}.coerceAtLeast(1)
            values.forEach{(label,value)->LearningBar(label,value,max)}
            AksaraText("Skala relatif kepada bilangan tertinggi. Bukan skor kecerdasan.",size=10f,line=15f,color=AksaraColors.muted)
        }
    }
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText("Memory & skill library",size=13f,weight=650)
            LearningBar("Memori aksara",m.memoryChars,8000)
            LearningBar("Draf menunggu kelulusan",m.drafts,12)
            AksaraText("Aktif: ${m.skills} · Semak usia: ${m.stale} · Rollback: ${m.rollbacks}",size=11f)
            val votes=m.positive+m.negative
            if(votes>0){
                LearningBar("Maklum balas baik",m.positive,votes)
                LearningBar("Maklum balas buruk",m.negative,votes)
            }else AksaraText("Belum ada maklum balas untuk versi aktif.",size=10f,color=AksaraColors.muted)
        }
    }
    AksaraText("Kemahiran, ujian & audit",size=13f,weight=650,color=AksaraColors.gold)
    if(m.detail.isEmpty()) AksaraText("Belum ada kemahiran berdaftar.",size=10f,color=AksaraColors.muted)
    m.detail.forEach{s->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                AksaraText(s.topic+" · v"+s.revision,size=12f,weight=600)
                AksaraText("Digunakan: ${s.uses} · Baik: ${s.positive} · Buruk: ${s.negative}"+if(s.retired)" · Tidak aktif" else if(s.stale)" · Perlu semakan usia" else "",size=10f,line=14f,color=AksaraColors.muted)
            }
        }
    }
    val checks=remember { NativeLearningQuality.benchmark() }
    checks.forEach{(label,ok)->AksaraText((if(ok)"LULUS · " else "GAGAL · ")+label,size=10.5f,color=if(ok)AksaraColors.gold else AksaraColors.muted)}
    AksaraText("Learning audit · 8 peristiwa terakhir",size=12f,weight=650,color=AksaraColors.gold)
    if(m.events.isEmpty())AksaraText("Belum ada peristiwa.",size=10f,color=AksaraColors.muted)
    m.events.forEach{AksaraText(it,size=10f,line=15f,color=AksaraColors.muted)}
    AksaraText("Arahan Chat: uji kemahiran: topik · banding versi: topik · pilihan kekal: bahasa => Melayu · graf bukti · masa fakta · kurikulum pembelajaran · pindah kemahiran: asal => sasaran · semantik on/off · ulang pengalaman terakhir · benchmark model · analitik pembelajaran",size=10f,line=16f,color=AksaraColors.muted)
}
@Composable private fun LearningBar(label:String,value:Int,max:Int){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        AksaraText(label,size=10.5f,color=AksaraColors.muted)
        AksaraText(value.toString(),size=11f,weight=650)
    }
    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(8.dp)).background(AksaraColors.border)){
        Box(Modifier.fillMaxWidth((value.toFloat()/max.coerceAtLeast(1)).coerceIn(0f,1f)).fillMaxHeight().background(AksaraColors.gold))
    }
}

@Composable private fun CognitivePulse(m:LearningSnapshot){
    val samples=m.samples
    val good=samples.filter{!it.failed&&it.latencyMs>0}
    val gold=AksaraColors.gold
    val muted=AksaraColors.muted
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=AksaraModalStyle.border){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText("Cognitive Observatory V3 · 24 jam",size=13f,weight=650)
            if(good.isEmpty()) AksaraText("Belum ada sampel masa respons.",size=10f,color=muted)
            else{
                val recent=good.takeLast(24)
                val max=recent.maxOf{it.latencyMs}.coerceAtLeast(1L)
                Canvas(Modifier.fillMaxWidth().height(64.dp)){
                    val step=size.width/(recent.size.coerceAtLeast(1))
                    recent.forEachIndexed{i,s->
                        val height=(s.latencyMs.toFloat()/max)*size.height
                        drawLine(gold,Offset((i+0.5f)*step,size.height),Offset((i+0.5f)*step,size.height-height),strokeWidth=(step*0.65f).coerceAtLeast(1f))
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
            AksaraText("Metrik setempat; maksimum 96 sampel. Bukan ketepatan model.",size=10f,color=muted)
        }
    }
}
