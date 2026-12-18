package my.aksara.nativeapp.feature.today

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** NWS active alerts only. Zone-only, malformed and boundary-uncertain areas fail closed. */
internal data class OfficialWeatherWarning(
    val id:String,val flood:Boolean,val until:Instant,val instructions:String
){
    companion object {
        private val floods=setOf("Flash Flood Warning","Flood Warning","Coastal Flood Warning","Lakeshore Flood Warning")
        fun parse(text:String,lat:Double,lon:Double,radius:Double,now:Instant):List<OfficialWeatherWarning>{
            require(lat in -90.0..90.0&&lon in -180.0..180.0&&radius in 1.0..5000.0)
            val root=JSONObject(text)
            require(root.getString("type")=="FeatureCollection")
            val features=root.getJSONArray("features")
            require(features.length()<=256)
            return (0 until features.length()).mapNotNull{index->
                runCatching{
                    val feature=features.getJSONObject(index)
                    val p=feature.getJSONObject("properties")
                    require(p.getString("status")=="Actual"&&p.getString("messageType") in setOf("Alert","Update"))
                    require(p.getString("category")=="Met"&&p.getString("severity") in setOf("Severe","Extreme"))
                    require(p.getString("certainty") in setOf("Observed","Likely")&&p.getString("urgency") in setOf("Immediate","Expected"))
                    val event=p.getString("event")
                    require(event.endsWith(" Warning")&&p.getString("senderName").startsWith("NWS "))
                    fun time(key:String)=Instant.parse(p.getString(key))
                    val start=maxOf(time("sent"),time("effective"),time("onset"))
                    val end=if(p.isNull("ends"))time("expires") else minOf(time("expires"),time("ends"))
                    require(start<=now&&now<end)
                    val geometry=feature.getJSONObject("geometry")
                    require(geometry.getString("type")=="Polygon")
                    val rings=geometry.getJSONArray("coordinates")
                    require(rings.length() in 1..32)
                    for(i in 0 until rings.length())require(inside(rings.getJSONArray(i),lat,lon,radius)==(i==0))
                    val id=p.getString("id")
                    require(id.startsWith("urn:oid:")&&id.length<=256)
                    val instruction=p.optString("instruction").takeUnless{it.isBlank()||it=="null"}?:p.getString("description")
                    require(instruction.isNotBlank()&&instruction!="null")
                    OfficialWeatherWarning(id,event in floods,end,event+" · "+p.getString("senderName")+"\n"+instruction)
                }.getOrNull()
            }.distinctBy{it.id}
        }

        // Project the local ring to metres. Reject fixes whose uncertainty disk touches an edge.
        private fun inside(ring:JSONArray,lat:Double,lon:Double,radius:Double):Boolean{
            require(ring.length() in 4..5000)
            fun point(i:Int):Pair<Double,Double>{
                val xy=ring.getJSONArray(i)
                val x=xy.getDouble(0);val y=xy.getDouble(1)
                require(x in -180.0..180.0&&y in -90.0..90.0&&abs(x-lon)<180)
                return (x-lon)*110000*cos(Math.toRadians(lat)) to (y-lat)*110000
            }
            val first=point(0)
            var a=first
            var hit=false
            for(i in 1 until ring.length()){
                val b=point(i)
                val dx=b.first-a.first;val dy=b.second-a.second
                if(dx!=0.0||dy!=0.0){
                    val t=(-(a.first*dx+a.second*dy)/(dx*dx+dy*dy)).coerceIn(0.0,1.0)
                    require(hypot(a.first+t*dx,a.second+t*dy)>radius)
                    if((a.second>0)!=(b.second>0)&&a.first-a.second*dx/dy>0)hit=!hit
                }
                a=b
            }
            require(first==a)
            return hit
        }
    }
}
