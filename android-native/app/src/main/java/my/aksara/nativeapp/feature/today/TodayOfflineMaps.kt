package my.aksara.nativeapp.feature.today

import android.content.Context
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.module.http.HttpRequestUtil
import okhttp3.Dispatcher
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** OpenFreeMap permits only small explicit user-triggered offline areas, not city-sized scraping. */
internal object TodayOfflineMaps {
    private const val MAX_BYTES=45L*1024L*1024L
    private const val MAX_TILES=2_700L
    private var configured=false
    private var currentRegion:OfflineRegion?=null
    private var preparing=false
    private var generation=0L

    fun configure(context:Context) {
        if(configured)return
        // HTTP parallelism and UA meet provider fair-use requirements.
        val dispatcher=Dispatcher().apply { maxRequests=4;maxRequestsPerHost=4 }
        val client=my.aksara.nativeapp.core.network.SharedHttp.builder().dispatcher(dispatcher)
            .callTimeout(35,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original=chain.request()
                chain.proceed(original.newBuilder().header("User-Agent",
                    "AksaraAndroid/0.2 (+https://github.com/AksaraAgenticAI/MigrationAksaraCode)").build())
            }.build()
        // MapLibre first: its HTTP classes read the application from it as they load, and fail for good without it.
        MapLibre.getInstance(context.applicationContext)
        HttpRequestUtil.setOkHttpClient(client)
        configured=true
    }

    fun downloadSmallArea(
        context:Context,route:TodayRoute,
        report:(String)->Unit
    ) {
        require(route.points.isNotEmpty()) { "Route is not available yet" }
        if(!hasTodayLocationPermission(context)){report("Location permission is needed.");return}
        download(context,route.points,TodayMapConfig.style,0.025,report)
    }

    /** One area around [points], no wider than [widest] degrees, only on the user's own tap. */
    fun download(context:Context,points:List<RouteCoordinate>,style:String,widest:Double,report:(String)->Unit) {
        require(points.isNotEmpty()) { "Route is not available yet" }
        if(preparing||currentRegion!=null){report("A map pack is already downloading.");return}
        val lowLat=points.minOf {it.latitude}
        val highLat=points.maxOf {it.latitude}
        val lowLon=points.minOf {it.longitude}
        val highLon=points.maxOf {it.longitude}
        if(highLat-lowLat>widest || highLon-lowLon>widest) {
            report("The route is too wide for a small pack. Save the route; choose a shorter trip for offline maps.")
            return
        }
        val west=(lowLon-0.002).coerceAtLeast(-180.0)
        val east=(highLon+0.002).coerceAtMost(180.0)
        val south=(lowLat-0.002).coerceAtLeast(-90.0)
        val north=(highLat+0.002).coerceAtMost(90.0)
        val bounds=LatLngBounds.Builder()
            .include(LatLng(south,west)).include(LatLng(north,east)).build()
        val request=++generation
        preparing=true
        fun valid()=request==generation
        fun fail(message:String){if(request==generation){preparing=false;currentRegion=null;report(message)}}
        val fingerprint=java.security.MessageDigest.getInstance("SHA-256")
            .digest(listOf(style,south,west,north,east,9.0,14.0).joinToString("|").toByteArray())
            .joinToString(""){"%02x".format(it)}
        fun activate(region:OfflineRegion) {
            // A stale callback must not stop a region now owned by a newer request.
            if(!valid()){fail("Map download stopped.");return}
            preparing=false
            currentRegion=region
            fun finish(message:String){
                if(request!=generation||currentRegion!==region)return
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                region.setObserver(null)
                currentRegion=null
                report(message)
            }
            region.setObserver(object:OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status:OfflineRegionStatus) {
                    if(request!=generation||currentRegion!==region)return
                    if(!valid()){finish("Map download stopped.");return}
                    if(status.completedTileCount>MAX_TILES||status.completedResourceSize>MAX_BYTES){
                        finish("Map pack limit reached. Download stopped.");return
                    }
                    if(status.isComplete){finish("The small-area map is saved for offline use.");return}
                    report("Peta: "+status.completedTileCount+" jubin, "+status.completedResourceSize/1_048_576L+" MB")
                }
                override fun onError(error:OfflineRegionError){finish("Offline map failed: "+error.message)}
                override fun mapboxTileCountLimitExceeded(limit:Long){finish("Had "+limit+" tiles reached. Choose a smaller area.")}
            })
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }
        runCatching {
            configure(context)
            val manager=OfflineManager.getInstance(context.applicationContext)
            manager.setOfflineMapboxTileCountLimit(MAX_TILES)
            val definition=OfflineTilePyramidRegionDefinition(style,bounds,9.0,14.0,1f)
            val metadata=JSONObject().put("name","AKSARA Route Offline").put("fingerprint",fingerprint)
                .put("createdAt",System.currentTimeMillis()).toString().toByteArray()
            report("Menyediakan pek peta kecil…")
            manager.listOfflineRegions(object:OfflineManager.ListOfflineRegionsCallback{
                override fun onList(offlineRegions:Array<OfflineRegion>?){
                    if(!valid()){fail("Map download stopped.");return}
                    val owned=offlineRegions.orEmpty().mapNotNull{region->
                        val info=runCatching{JSONObject(String(region.metadata,Charsets.UTF_8))}.getOrNull()
                        if(info!=null&&info.optString("name")=="AKSARA Route Offline")region to info else null
                    }
                    val match=owned.firstOrNull{it.second.optString("fingerprint")==fingerprint}
                    if(match!=null){activate(match.first);return}
                    // Do not evict an existing user-saved offline area silently.
                    if(owned.size>=5){fail("Had lima pek peta offline dicapai.");return}
                    manager.createOfflineRegion(definition,metadata,object:OfflineManager.CreateOfflineRegionCallback{
                        override fun onCreate(region:OfflineRegion){activate(region)}
                        override fun onError(error:String){fail("Offline map could not be created: "+error)}
                    })
                }
                override fun onError(error:String){fail("Offline map is unavailable: "+error)}
            })
        }.onFailure { fail("Offline map is unavailable: "+(it.message ?: "error")) }
    }

    fun pause() {
        generation++
        preparing=false
        currentRegion?.let{region->
            region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            region.setObserver(null)
        }
        currentRegion=null
    }
}
