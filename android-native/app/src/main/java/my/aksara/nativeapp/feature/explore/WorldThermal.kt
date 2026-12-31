package my.aksara.nativeapp.feature.explore

import org.json.JSONObject
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.Instant
import java.util.Locale
import kotlin.math.floor

/** Adapted FIRMS header and UTC acquisition rules from God's Eye firmsCsv.js.
 * Only user-selected CSV. Publish coarse 5-degree cells, not individual detections,
 * with explicit date range and rejected row count. No key, network or live tracking. */
internal data class WorldThermal(val importedAt:Long,val earliest:Long?,val latest:Long?,val rejected:Int,val bins:List<Bin>){
    data class Bin(val lat:Int,val lon:Int,val count:Int)
    init{
        require(importedAt>0&&rejected>=0&&bins.size<=2592)
        require(bins.all{it.lat in -90..85&&it.lon in -180..175&&it.lat%5==0&&it.lon%5==0&&it.count>0})
        require(bins.map{it.lat to it.lon}.distinct().size==bins.size)
        require((earliest==null)==(latest==null)&&((bins.isEmpty())==(earliest==null)))
        require(earliest==null||earliest<=requireNotNull(latest))
    }
    fun status()="NASA FIRMS user-imported thermal anomalies, not confirmed fires. Imported ${Instant.ofEpochMilli(importedAt)}; observations "+(earliest?.let{Instant.ofEpochMilli(it).toString()}?:"none")+" to "+(latest?.let{Instant.ofEpochMilli(it).toString()}?:"none")+"; ${bins.sumOf{it.count.toLong()}} detections; $rejected rejected rows. Aggregated 5° cells."
    fun table(limit:Int=bins.size):String{
        val source=status()
        return ExploreEngines.table(listOf(listOf("Latitude band","Longitude band","Detections","Source"))+
            bins.take(limit).map{listOf("${it.lat} to ${it.lat+5}","${it.lon} to ${it.lon+5}",it.count.toString(),source)})
    }
    fun save()=JSONObject().put("version",1).put("importedAt",importedAt).put("earliest",earliest?:JSONObject.NULL)
        .put("latest",latest?:JSONObject.NULL).put("rejected",rejected).put("bins",JSONArray(bins.map{JSONArray(listOf(it.lat,it.lon,it.count))})).toString()
    companion object{
        fun restore(raw:String)=JSONObject(raw).let{j->
            require(j.getInt("version")==1)
            val bins=j.getJSONArray("bins")
            require(bins.length()<=2592)
            WorldThermal(j.getLong("importedAt"),if(j.isNull("earliest"))null else j.getLong("earliest"),
                if(j.isNull("latest"))null else j.getLong("latest"),j.getInt("rejected"),
                List(bins.length()){i->bins.getJSONArray(i).let{Bin(it.getInt(0),it.getInt(1),it.getInt(2))}})
        }
        fun parse(text:String,now:Long,check:()->Unit={}):WorldThermal{
            require(text.length<=8_000_000)
            val lines=text.removePrefix("\uFEFF").lineSequence().filter{it.isNotBlank()}.iterator()
            require(lines.hasNext())
            val header=lines.next().split(',').map{it.trim().lowercase(Locale.ROOT)}
            val required=listOf("latitude","longitude","acq_date","acq_time","confidence","frp")
            require(header.distinct().size==header.size&&header.containsAll(required))
            val index=required.associateWith{header.indexOf(it)}
            val counts=hashMapOf<Pair<Int,Int>,Int>()
            var first:Long?=null;var last:Long?=null
            var rejected=0;var rows=0
            while(lines.hasNext()){
                require(++rows<=150_000)
                if(rows%256==0)check()
                val fields=lines.next().split(',')
                fun value(key:String)=fields.getOrNull(index.getValue(key))?.trim().orEmpty()
                val lat=value("latitude").toDoubleOrNull();val lon=value("longitude").toDoubleOrNull()
                val time=runCatching{
                    val rawTime=value("acq_time")
                    require(rawTime.matches(Regex("[0-9]{1,4}")))
                    val padded=rawTime.padStart(4,'0')
                    LocalDate.parse(value("acq_date")).atTime(padded.take(2).toInt(),padded.takeLast(2).toInt()).toInstant(ZoneOffset.UTC).toEpochMilli()
                }.getOrNull()
                val frp=value("frp").toDoubleOrNull()
                if(fields.size!=header.size||lat==null||lon==null||lat !in -90.0..90.0||lon !in -180.0..180.0||time==null||time>now+7_200_000||frp==null||!frp.isFinite()||frp<0){rejected++;continue}
                val cell=(floor(lat/5).toInt()*5).coerceIn(-90,85) to (floor(lon/5).toInt()*5).coerceIn(-180,175)
                counts[cell]=(counts[cell]?:0)+1
                first=minOf(first?:time,time);last=maxOf(last?:time,time)
            }
            check()
            require(rows==0||counts.isNotEmpty()){"No valid FIRMS rows"}
            return WorldThermal(now,first,last,rejected,counts.map{(cell,n)->Bin(cell.first,cell.second,n)}.sortedByDescending{it.count})
        }
    }
}
