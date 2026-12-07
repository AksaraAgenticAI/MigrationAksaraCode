package my.aksara.nativeapp.core.network

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Recovery advice only; never automatically replays an inference or tool action. */
internal object ChatFailurePolicy {
    fun retrySeconds(header:String?,nowMs:Long=System.currentTimeMillis()):Long? {
        val value=header?.trim()?.takeIf{it.isNotEmpty()}?:return null
        value.toLongOrNull()?.let{return it.takeIf{n->n>0}?.coerceAtMost(86400)}
        return runCatching{
            val date=ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            val remaining=date-nowMs
            if(remaining<=0)null else ((remaining.coerceAtMost(86_400_000)+999)/1000)
        }.getOrNull()
    }
    fun recovery(status:Int?):String=when(status){
        402->"Baki kredit provider tidak mencukupi. Semak bil atau gunakan Adaptive."
        429->"Provider mencapai had kadar. Tunggu sebelum cuba semula."
        401,403->"Semak konfigurasi atau kebenaran gateway."
        503,502,504->"Gateway atau provider tidak tersedia. Teks separa dikekalkan."
        else->"Tiada pengulangan automatik inferens; gunakan Retry jika perlu."
    }
}
