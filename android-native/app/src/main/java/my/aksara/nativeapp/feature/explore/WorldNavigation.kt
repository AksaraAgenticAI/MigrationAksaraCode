package my.aksara.nativeapp.feature.explore

import java.util.Locale
import kotlin.math.*
import org.json.JSONObject

internal data class WorldCoordinate(val lat:Double,val lon:Double){
    init{require(lat.isFinite()&&lon.isFinite()&&lat in -90.0..90.0&&lon in -180.0..180.0)}
    fun label()=String.format(Locale.ROOT,"%.3f° %s, %.3f° %s",abs(lat),if(lat>=0)"N" else "S",abs(lon),if(lon>=0)"E" else "W")
}

/** Strict decimal/DMS and 2D geo URI subset of God's Eye coordinateParser.js (28debdaf).
 * Decline conflicting sign/hemisphere, duplicate axes, altitude or partial coordinates. */
internal object WorldCoordinates {
    private val decimal=Regex("""^([NSEW])?\s*([+-]?(?:\d+(?:\.\d+)?|\.\d+))\s*°?\s*([NSEW])?$""",RegexOption.IGNORE_CASE)
    private val dms=Regex("""^([NSEW])?\s*([+-])?(\d{1,3})\s*[°º]\s*(\d{1,2}(?:\.\d+)?)\s*['′’]\s*(?:(\d{1,2}(?:\.\d+)?)\s*(?:"|″|”|''|′′))?\s*([NSEW])?$""",RegexOption.IGNORE_CASE)
    private val geo=Regex("""^geo:(-?\d{1,2}(?:\.\d+)?),(-?\d{1,3}(?:\.\d+)?)(?:;crs=wgs84)?$""",RegexOption.IGNORE_CASE)
    private data class Component(val number:Double,val axis:String?)
    private fun directed(number:Double,before:String,after:String,signed:Boolean):Component?{
        if(!number.isFinite()||before.isNotEmpty()&&after.isNotEmpty())return null
        val letter=before.ifEmpty{after}.uppercase(Locale.ROOT)
        if(letter.isEmpty())return Component(number,null)
        if(signed)return null
        return Component(if(letter in setOf("S","W"))-abs(number) else abs(number),if(letter in setOf("N","S"))"lat" else "lon")
    }
    private fun component(text:String):Component?{
        decimal.matchEntire(text.trim())?.let{
            val (_,before,digits,after)=it.groupValues
            return directed(digits.toDoubleOrNull()?:return null,before,after,digits.startsWith('+')||digits.startsWith('-'))
        }
        val match=dms.matchEntire(text.trim())?:return null
        val values=match.groupValues
        val before=values[1];val sign=values[2];val degree=values[3];val minutes=values[4];val seconds=values[5];val after=values[6]
        val min=minutes.toDouble();val sec=seconds.toDoubleOrNull()?:0.0
        if(min>=60||sec>=60||seconds.isNotEmpty()&&'.' in minutes)return null
        val value=degree.toDouble()+min/60+sec/3600
        return directed(if(sign=="-")-value else value,before,after,sign.isNotEmpty())
    }
    fun parse(text:String):WorldCoordinate?{
        val query=text.trim()
        if(query.isEmpty()||query.length>180)return null
        val parts=if(query.startsWith("geo:",true)){
            geo.matchEntire(query)?.groupValues?.drop(1)?:return null
        }else if(query.any{it==','||it==';'}){
            query.split(',', ';').map{it.trim()}.takeIf{it.size==2&&it.all(String::isNotBlank)}?:return null
        }else{
            val words=query.split(Regex("\\s+"))
            if(words.size !in 2..14)return null
            (1 until words.size).map{listOf(words.take(it).joinToString(" "),words.drop(it).joinToString(" "))}
                .singleOrNull{it.all{part->component(part)!=null}}?:return null
        }
        val a=component(parts[0])?:return null;val b=component(parts[1])?:return null
        if(a.axis!=null&&a.axis==b.axis)return null
        val (lat,lon)=if(a.axis=="lon"||b.axis=="lat")b.number to a.number else a.number to b.number
        return if(lat in -90.0..90.0&&lon in -180.0..180.0)WorldCoordinate(lat,lon) else null
    }
}

internal object WorldPlaces {
    data class Place(val name:String,val point:WorldCoordinate,val scaleRank:Int,val rankMax:Int)
    fun parse(raw:String):List<Place>{
        require(raw.length<=500_000)
        val rows=JSONObject(raw).getJSONArray("places")
        require(rows.length() in 1..10_000)
        return List(rows.length()){i->
            val row=rows.getJSONArray(i)
            require(row.length()==5)
            Place(row.getString(0).also{require(it.isNotBlank()&&it.length<=100)},
                WorldCoordinate(row.getDouble(1),row.getDouble(2)),row.getInt(3).also{require(it in 0..10)},row.getInt(4).also{require(it in 0..14)})
        }
    }
    fun search(places:List<Place>,query:String):List<Place>{
        val term=query.trim()
        if(term.isEmpty()||term.length>180)return emptyList()
        return places.asSequence().filter{it.name.contains(term,true)}
            .sortedWith(compareBy<Place>{if(it.name.equals(term,true))0 else if(it.name.startsWith(term,true))1 else 2}
                .thenBy{it.scaleRank}.thenByDescending{it.rankMax}.thenBy{it.name}).take(8).toList()
    }
    // God's Eye placeBelow.js nearPlace: latitude band, wrapped longitude, exact great-circle distance,
    // then lower scalerank, higher population rank, and nearest among otherwise equal cities.
    fun near(places:List<Place>,point:WorldCoordinate,radiusKm:Double):Place?{
        if(!radiusKm.isFinite()||radiusKm<=0)return null
        val latSpan=radiusKm/111
        val cosine=cos(Math.toRadians(point.lat))
        val lonSpan=if(cosine>.01)latSpan/cosine else 360.0
        var best:Place?=null;var bestKm=Double.POSITIVE_INFINITY
        for(place in places){
            if(abs(place.point.lat-point.lat)>latSpan||abs(WorldCamera.wrap(place.point.lon-point.lon))>lonSpan)continue
            val km=WorldSnapshot.distanceKm(point.lat,point.lon,place.point.lat,place.point.lon)
            if(km>radiusKm)continue
            val previous=best
            if(previous==null||place.scaleRank<previous.scaleRank||
                place.scaleRank==previous.scaleRank&&(place.rankMax>previous.rankMax||place.rankMax==previous.rankMax&&km<bestKm)){
                best=place;bestKm=km
            }
        }
        return best
    }
}

/** Renderer-independent camera model. North-up orthographic globe (existing native projection)
 * and a wrapped equirectangular map. Gesture updates are bounded and no location service is queried. */
internal data class WorldCamera(val center:WorldCoordinate=WorldCoordinate(3.139,101.687),val zoom:Double=1.0,val globe:Boolean=true){
    init{require(zoom.isFinite()&&zoom in 1.0..8.0)}
    companion object{
        fun wrap(lon:Double):Double=((lon+180)%360+360)%360-180
    }
    fun moved(dx:Float,dy:Float,width:Float,height:Float):WorldCamera{
        if(width<=0||height<=0||!dx.isFinite()||!dy.isFinite())return this
        val scale=if(globe) min(width,height)*.46*zoom*PI/180 else width*zoom/360
        val lon=wrap(center.lon-dx/scale)
        val lat=(center.lat+dy/scale).coerceIn(-90.0,90.0)
        return copy(center=WorldCoordinate(lat,lon))
    }
    fun magnified(factor:Float):WorldCamera=if(factor.isFinite()&&factor>0)copy(zoom=(zoom*factor).coerceIn(1.0,8.0))else this
    fun reset():WorldCamera=copy(zoom=1.0)
    data class Pixel(val x:Float,val y:Float)
    fun project(point:WorldCoordinate,width:Float,height:Float):Pixel?{
        if(width<=0||height<=0)return null
        val (x,y)=if(globe){
            val p=ExploreEngines.globe(point.lat,point.lon,center.lon,center.lat)?:return null
            val radius=min(width,height)*.46*zoom
            p.first*radius to p.second*radius
        }else{
            val scale=width*zoom/360
            wrap(point.lon-center.lon)*scale to (center.lat-point.lat)*scale
        }
        return Pixel((width/2+x).toFloat(),(height/2+y).toFloat())
    }
    fun unproject(pixel:Pixel,width:Float,height:Float):WorldCoordinate?{
        if(width<=0||height<=0||!pixel.x.isFinite()||!pixel.y.isFinite())return null
        if(!globe){
            val scale=width*zoom/360
            val lat=center.lat-(pixel.y-height/2)/scale
            return if(lat in -90.0..90.0)WorldCoordinate(lat,wrap(center.lon+(pixel.x-width/2)/scale))else null
        }
        val radius=min(width,height)*.46*zoom
        val x=(pixel.x-width/2)/radius
        val y=-(pixel.y-height/2)/radius
        val rho=hypot(x,y)
        if(rho>1)return null
        if(rho<1e-9)return center
        val c=asin(rho.coerceAtMost(1.0));val phi=Math.toRadians(center.lat)
        val lat=asin((cos(c)*sin(phi)+y*sin(c)*cos(phi)/rho).coerceIn(-1.0,1.0))
        val lon=Math.toRadians(center.lon)+atan2(x*sin(c),rho*cos(phi)*cos(c)-y*sin(phi)*sin(c))
        return WorldCoordinate(Math.toDegrees(lat),wrap(Math.toDegrees(lon)))
    }
    fun nearestEvent(events:List<ExploreEngines.Event>,pixel:Pixel,width:Float,height:Float,tolerance:Float):ExploreEngines.Event?{
        var found:ExploreEngines.Event?=null;var distance=tolerance
        for(event in events){
            val p=project(WorldCoordinate(event.lat,event.lon),width,height)?:continue
            val d=hypot(p.x-pixel.x,p.y-pixel.y)
            if(d<=distance){found=event;distance=d}
        }
        return found
    }
}
