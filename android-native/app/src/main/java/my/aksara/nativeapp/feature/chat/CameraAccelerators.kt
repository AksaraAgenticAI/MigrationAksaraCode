package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.Keep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

@Keep internal object CameraAccelerators {
    private val lock=Mutex()
    private val loaded by lazy { runCatching { System.loadLibrary("aksara_camera_accelerator") }.isSuccess }
    @Keep private external fun vulkanDeviceCount():Int
    @Keep private external fun openVulkan(assets:AssetManager):Long
    @Keep private external fun closeVulkan(handle:Long)
    @Keep private external fun tileVulkan(handle:Long,pixels:IntArray,w:Int,h:Int):IntArray
    @Keep private external fun halideDetail(pixels:IntArray,w:Int,h:Int):IntArray
    private fun verify(context:Context){
        val hash=MessageDigest.getInstance("SHA-256")
        context.assets.open("camera-accelerator/realesrgan-x4plus.bin").use { input ->
            val buf=ByteArray(64*1024)
            while(true){val n=input.read(buf);if(n<0)break;hash.update(buf,0,n)}
        }
        check(hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}=="713ee713b0353afaa27976f0563a64a5043bd70b9bd8936c2e26e25ebcdbcddf")
    }
    internal fun smokeHalide(): IntArray {
        check(loaded)
        return halideDetail(IntArray(9*7){0xff4080c0.toInt()},9,7)
    }
    internal fun smokeVulkanDevices():Int {
        check(loaded)
        return vulkanDeviceCount()
    }
    internal fun smokeVulkan(context:Context):IntArray {
        check(loaded)
        verify(context)
        val handle=openVulkan(context.assets)
        check(handle!=0L)
        return try {
            tileVulkan(handle,IntArray(16*16){i -> if((i/16+i%16)%2==0)0xff203060.toInt() else 0xffd0b090.toInt()},16,16)
        } finally { closeVulkan(handle) }
    }
    suspend fun process(context:Context,uri:Uri,effect:CameraImageEffect,output:File)=withContext(Dispatchers.Default){
        lock.withLock {
            require(loaded){"Camera accelerator tidak tersedia."}
            val power=context.getSystemService(PowerManager::class.java)
            fun guard(){
                val memory=ActivityManager.MemoryInfo().also{context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}
                require(!memory.lowMemory){"Memori tidak mencukupi."}
                require(power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE){"Peranti terlalu panas."}
            }
            guard()
            val vulkan=effect==CameraImageEffect.VULKAN_SR
            val src=CameraImagePipeline.decodeFullResolution(context,uri,bytesPerPixel=if(vulkan)76L else 16L,extra=if(vulkan)512L*1024*1024 else 0L,scale=if(vulkan)4 else 1)
            try{
                val w=src.width;val h=src.height
                val result=Bitmap.createBitmap(w*(if(vulkan)4 else 1),h*(if(vulkan)4 else 1),Bitmap.Config.ARGB_8888)
                try{
                    if(vulkan){
                        verify(context)
                        val handle=openVulkan(context.assets);check(handle!=0L)
                        try{
                            val tile=128;val pad=16;val core=96
                            val pixels=IntArray(tile*tile);val row=IntArray(w)
                            for(y0 in 0 until h step core)for(x0 in 0 until w step core){
                                currentCoroutineContext().ensureActive();guard()
                                for(y in 0 until tile){
                                    src.getPixels(row,0,w,0,(y0+y-pad).coerceIn(0,h-1),w,1)
                                    for(x in 0 until tile)pixels[y*tile+x]=row[(x0+x-pad).coerceIn(0,w-1)]
                                }
                                val up=tileVulkan(handle,pixels,tile,tile)
                                check(up.size==512*512)
                                val cw=minOf(core,w-x0)*4;val ch=minOf(core,h-y0)*4
                                result.setPixels(up,pad*4*512+pad*4,512,x0*4,y0*4,cw,ch)
                            }
                        }finally{closeVulkan(handle)}
                    }else{
                        // Halide's kernel has a one-pixel halo; each tile preserves the original edge behavior.
                        val tile=512
                        val row=IntArray(w)
                        for(y0 in 0 until h step tile)for(x0 in 0 until w step tile){
                            currentCoroutineContext().ensureActive();guard()
                            val cw=minOf(tile,w-x0);val ch=minOf(tile,h-y0)
                            val tw=cw+2;val th=ch+2
                            val pixels=IntArray(tw*th)
                            for(y in 0 until th){
                                src.getPixels(row,0,w,0,(y0+y-1).coerceIn(0,h-1),w,1)
                                for(x in 0 until tw)pixels[y*tw+x]=row[(x0+x-1).coerceIn(0,w-1)]
                            }
                            val out=halideDetail(pixels,tw,th);check(out.size==pixels.size)
                            result.setPixels(out,tw+1,tw,x0,y0,cw,ch)
                        }
                    }
                    currentCoroutineContext().ensureActive();guard()
                    output.outputStream().use{check(result.compress(Bitmap.CompressFormat.JPEG,96,it))}
                }finally{result.recycle()}
            }catch(failure:Throwable){output.delete();throw failure}
            finally{src.recycle()}
        }
    }
}
