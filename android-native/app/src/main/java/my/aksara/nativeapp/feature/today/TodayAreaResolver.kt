package my.aksara.nativeapp.feature.today

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** One shared, local-lifecycle area name. No extra network provider or coordinate persistence. */
internal object TodayAreaPolicy {
    private const val RETRY_MS=5L*60_000L
    fun label(vararg fields:String?):String?=fields.firstNotNullOfOrNull{value->
        value?.trim()?.takeIf{it.isNotEmpty()}
    }
    fun shouldResolve(city:String?,last:Long,now:Long,locationRefresh:Boolean,forced:Boolean):Boolean =
        forced || last<=0L || now<last ||
            (city==null && now-last>=RETRY_MS) ||
            (locationRefresh && now-last>=RETRY_MS)
}

private fun List<Address>.areaLabel():String? =
    firstNotNullOfOrNull{TodayAreaPolicy.label(it.locality,it.subLocality,it.subAdminArea,it.adminArea)}

@Suppress("DEPRECATION")
internal suspend fun resolveTodayArea(context:Context,location:Location):String? {
    if(!Geocoder.isPresent())return null
    val geocoder=Geocoder(context.applicationContext,Locale("ms","MY"))
    return if(Build.VERSION.SDK_INT>=33) {
        withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine { continuation ->
                try {
                    geocoder.getFromLocation(location.latitude,location.longitude,3,object:Geocoder.GeocodeListener {
                        override fun onGeocode(addresses:MutableList<Address>) {
                            if(continuation.isActive)continuation.resume(addresses.areaLabel())
                        }
                        override fun onError(errorMessage:String?) {
                            if(continuation.isActive)continuation.resume(null)
                        }
                    })
                }catch(_:Exception){if(continuation.isActive)continuation.resume(null)}
            }
        }
    }else withContext(Dispatchers.IO) {
        runCatching{geocoder.getFromLocation(location.latitude,location.longitude,3)?.areaLabel()}.getOrNull()
    }
}
