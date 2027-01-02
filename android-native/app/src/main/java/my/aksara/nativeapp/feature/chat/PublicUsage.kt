package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** How much everybody together used Aksara this week and last week. */
internal data class PublicUsage(val start:LocalDate,val rows:List<Row>){
    internal enum class Kind(val key:String){PHONES("phones"),ANSWERS("answers"),SPEECH("speech"),PICTURES("pictures")}
    /** [total] is null for phones, which are never added up over weeks. */
    data class Row(val kind:Kind,val week:Long,val total:Long?,val previous:Long?=null)

    /** "28 Dec – 3 Jan" */
    fun days(language:String):String=
        DateTimeFormatter.ofPattern("d MMM",Locale.forLanguageTag(language)).let{it.format(start)+" – "+it.format(start.plusDays(6))}

    companion object{
        fun count(value:Long):String=NumberFormat.getIntegerInstance(Locale.ENGLISH).format(value)
        fun name(kind:Kind,text:(String,String)->String=::appText):String=when(kind){
            Kind.PHONES->text("Phones","Telefon")
            Kind.ANSWERS->text("Answers","Jawapan")
            Kind.SPEECH->text("Speech","Pertuturan")
            Kind.PICTURES->text("Pictures","Gambar")
        }
        /** Null while there is nothing to show; the page then has no such part. */
        fun parse(value:JSONObject?):PublicUsage?{
            val summary=value?.takeIf{it.optInt("version")==1}?.optJSONObject("summary")?:return null
            val week=summary.optJSONObject("week")?:return null
            val start=runCatching{LocalDate.parse(week.optString("start"))}.getOrNull()?:return null
            fun count(row:JSONObject?,kind:Kind)=row?.optLong(kind.key,-1)?.takeIf{it>=0}
            val previous=summary.optJSONObject("previous")?.takeIf{it.optString("start")==start.minusWeeks(1).toString()}
            val rows=Kind.entries.mapNotNull{kind->count(week,kind)?.let{
                Row(kind,it,if(kind==Kind.PHONES)null else count(summary.optJSONObject("total"),kind),count(previous,kind))}}
            return rows.takeIf{it.isNotEmpty()}?.let{PublicUsage(start,it)}
        }
        /** A plain read that carries nothing of this phone: not its registration, no question, no count. Null when it could not be read. */
        suspend fun read(origin:String=BackendRoutes.configuredOrigin,client:OkHttpClient=SharedHttp.base):PublicUsage?=try{
            runInterruptible(Dispatchers.IO){
                client.newCall(Request.Builder().url(origin.trimEnd('/')+BackendRoutes.PUBLIC_USAGE).build()).execute().use{response->
                    val source=response.body?.source()
                    if(!response.isSuccessful||source==null||source.request(8_193))null else parse(JSONObject(source.readUtf8()))
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
}

@Composable internal fun PublicUsageCounts(usage:PublicUsage){
    AksaraSettingsCluster(readable=true){
        Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            UsagePair(uiLabel("All Aksara Users","Semua Pengguna Aksara"),usage.days(uiLabel("en","ms")),weight=650)
            usage.rows.forEach{row->
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){}){
                    val estimate=if(row.kind==PublicUsage.Kind.PHONES&&row.week>0)"≈ " else ""
                    UsagePair(PublicUsage.name(row.kind),estimate+PublicUsage.count(row.week))
                    row.previous?.let{prior->
                        val last=(if(row.kind==PublicUsage.Kind.PHONES&&prior>0)"≈ " else "")+PublicUsage.count(prior)
                        AksaraText(uiLabel("Last week · $last","Minggu lepas · $last"),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
                    }
                    row.total?.let{val all=PublicUsage.count(it);AksaraText(uiLabel("$all in all","$all keseluruhan"),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)}
                }
            }
        }
    }
}
@Composable private fun UsagePair(name:String,value:String,weight:Int=550)=
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
        AksaraText(name,Modifier.weight(1f),size=15f,line=20f,weight=weight)
        AksaraText(value,tabularNums=true,size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
    }
