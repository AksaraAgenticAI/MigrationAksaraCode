package my.aksara.nativeapp.feature.explore

import org.json.JSONObject

/** Natural Earth 1:110m land polygons (public domain). One immutable, lazily
 * loaded map layer; no tiles, external network, or WebView. */
internal object WorldLand{
    data class Point(val lat:Double,val lon:Double)
    fun rings(raw:String):List<List<Point>>{
        require(raw.length<=500_000)
        val features=JSONObject(raw).getJSONArray("features")
        require(features.length()<=2000)
        return buildList{
            for(i in 0 until features.length()){
                val geometry=features.getJSONObject(i).getJSONObject("geometry")
                val coordinates=geometry.getJSONArray("coordinates")
                require(geometry.getString("type")=="Polygon")
                for(j in 0 until coordinates.length()){
                    val ring=coordinates.getJSONArray(j)
                    require(ring.length() in 3..20_000)
                    add(List(ring.length()){k->
                        val point=ring.getJSONArray(k)
                        Point(point.getDouble(1),point.getDouble(0)).also{require(it.lat in -90.0..90.0&&it.lon in -180.0..180.0)}
                    })
                }
            }
        }
    }
}
