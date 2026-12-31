package my.aksara.nativeapp.feature.explore

import java.time.Instant
import kotlin.math.*
import org.json.JSONObject

/** Single validated publication used by the UI, Office/Learning and approved Brain read.
 * Adapted God's Eye source.js / records.js / model.js and geoDistance.js at 28debdaf. */
internal data class WorldSnapshot(val fetchedAt:Long,val days:Int,val raw:String){
    init{
        require(fetchedAt>0&&days in 1..30&&raw.length<=8_000_000)
    }
    val events:List<ExploreEngines.Event> by lazy(LazyThreadSafetyMode.NONE){
        val since=fetchedAt-days*DAY
        ExploreEngines.earthquakes(raw).filter{it.time!=null&&it.time>=since&&it.time<=fetchedAt+5*60_000}
    }
    fun save()=JSONObject().put("version",1).put("fetchedAt",fetchedAt).put("days",days).put("raw",raw).toString()
    fun age(now:Long)=((now-fetchedAt).coerceAtLeast(0)/60_000)
    fun status(now:Long)="USGS M2.5+ · ${days}d · fetched ${Instant.ofEpochMilli(fetchedAt)} · "+if(age(now)>=60)"stale (${age(now)} min old)" else "cached (${age(now)} min old)"
    fun table(rows:List<ExploreEngines.Event>,now:Long)=ExploreEngines.table(
        listOf(listOf("UTC","Place","Magnitude","Latitude","Longitude","Depth km","Depth band","Source / coverage"))+
            rows.map{it.row()+status(now)})
    fun summary(now:Long) = status(now)+"\n"+events.size+" events\n"+table(events.take(150),now)+
        if(events.size>150)"\nShowing first 150 of ${events.size} records." else ""
    companion object{
        private const val DAY=86_400_000L
        fun feed(days:Int):String{
            require(days in 1..30)
            return when{days<=1->"all_day.geojson";days<=7->"2.5_week.geojson";else->"2.5_month.geojson"}
        }
        fun restore(saved:String):WorldSnapshot{
            require(saved.isNotBlank())
            return if(saved.startsWith("{"))JSONObject(saved).let{
                require(it.getInt("version")==1)
                WorldSnapshot(it.getLong("fetchedAt"),it.getInt("days"),it.getString("raw"))
            } else WorldSnapshot(Instant.parse(saved.substringBefore('\n')).toEpochMilli(),1,saved.substringAfter('\n'))
        }
        fun depthBand(depth:Double?)=when{
            depth==null||!depth.isFinite()->"Unknown"
            depth<70->"Shallow"
            depth<300->"Intermediate"
            else->"Deep"
        }
        fun distanceKm(a:Double,b:Double,c:Double,d:Double):Double{
            if(a !in -90.0..90.0||c !in -90.0..90.0||b !in -180.0..180.0||d !in -180.0..180.0)return Double.POSITIVE_INFINITY
            val lat1=Math.toRadians(a);val lat2=Math.toRadians(c)
            val deltaLat=lat2-lat1;val deltaLon=Math.toRadians(d-b)
            val h=(sin(deltaLat/2).pow(2)+cos(lat1)*cos(lat2)*sin(deltaLon/2).pow(2)).coerceIn(0.0,1.0)
            return 2*6371.0088*atan2(sqrt(h),sqrt(1-h))
        }
        fun select(rows:List<ExploreEngines.Event>,place:String,minimum:Double,depth:String,lat:Double?,lon:Double?,radius:Double?):List<ExploreEngines.Event>{
            require(minimum in 2.5..10.0)
            require(depth in setOf("All","Shallow","Intermediate","Deep","Unknown"))
            require(radius==null||radius in 1.0..20_050.0)
            return rows.filter{
                it.place.contains(place.trim(),true)&&it.mag>=minimum&&(depth=="All"||depthBand(it.depth)==depth)&&
                    (radius==null||(lat!=null&&lon!=null&&distanceKm(lat,lon,it.lat,it.lon)<=radius))
            }
        }
    }
}
