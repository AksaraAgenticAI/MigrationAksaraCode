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
import okhttp3.OkHttpClient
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
        HttpRequestUtil.setOkHttpClient(client)
        MapLibre.getInstance(context.applicationContext)
        configured=true
    }

    fun downloadSmallArea(
        context:Context,route:TodayRoute,
        report:(String)->Unit
    ) {
        require(route.points.isNotEmpty()) { "Laluan belum tersedia" }
        if(!hasTodayLocationPermission(context)){report("Izin lokasi diperlukan.");return}
        if(preparing||currentRegion!=null){report("Satu pek peta sedang dimuat turun.");return}
        val lowLat=route.points.minOf {it.latitude}
        val highLat=route.points.maxOf {it.latitude}
        val lowLon=route.points.minOf {it.longitude}
        val highLon=route.points.maxOf {it.longitude}
        if(highLat-lowLat>0.025 || highLon-lowLon>0.025) {
            report("Laluan terlalu luas untuk pek kecil. Simpan laluan; pilih perjalanan lebih pendek untuk peta offline.")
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
        fun valid()=request==generation&&hasTodayLocationPermission(context)
        fun fail(message:String){if(request==generation){preparing=false;currentRegion=null;report(message)}}
        val fingerprint=java.security.MessageDigest.getInstance("SHA-256")
            .digest(listOf(TodayMapConfig.style,south,west,north,east,9.0,14.0).joinToString("|").toByteArray())
            .joinToString(""){"%02x".format(it)}
        fun activate(region:OfflineRegion) {
            // A stale callback must not stop a region now owned by a newer request.
            if(!valid()){fail("Izin lokasi tidak tersedia.");return}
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
                    if(!valid()){finish("Muat turun peta dihentikan.");return}
                    if(status.completedTileCount>MAX_TILES||status.completedResourceSize>MAX_BYTES){
                        finish("Had pek peta dicapai. Muat turun dihentikan.");return
                    }
                    if(status.isComplete){finish("Peta kawasan kecil selesai disimpan offline.");return}
                    report("Peta: "+status.completedTileCount+" jubin, "+status.completedResourceSize/1_048_576L+" MB")
                }
                override fun onError(error:OfflineRegionError){finish("Peta offline gagal: "+error.message)}
                override fun mapboxTileCountLimitExceeded(limit:Long){finish("Had "+limit+" jubin dicapai. Pilih kawasan lebih kecil.")}
            })
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }
        runCatching {
            configure(context)
            val manager=OfflineManager.getInstance(context.applicationContext)
            manager.setOfflineMapboxTileCountLimit(MAX_TILES)
            val definition=OfflineTilePyramidRegionDefinition(TodayMapConfig.style,bounds,9.0,14.0,1f)
            val metadata=JSONObject().put("name","AKSARA Route Offline").put("fingerprint",fingerprint)
                .put("createdAt",System.currentTimeMillis()).toString().toByteArray()
            report("Menyediakan pek peta kecil…")
            manager.listOfflineRegions(object:OfflineManager.ListOfflineRegionsCallback{
                override fun onList(offlineRegions:Array<OfflineRegion>?){
                    if(!valid()){fail("Muat turun peta dihentikan.");return}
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
                        override fun onError(error:String){fail("Gagal cipta peta offline: "+error)}
                    })
                }
                override fun onError(error:String){fail("Peta offline tidak tersedia: "+error)}
            })
        }.onFailure { fail("Peta offline tidak tersedia: "+(it.message ?: "ralat")) }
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
