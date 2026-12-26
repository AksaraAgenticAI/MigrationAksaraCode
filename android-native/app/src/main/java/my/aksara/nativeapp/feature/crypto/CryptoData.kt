package my.aksara.nativeapp.feature.crypto

import androidx.annotation.DrawableRes
import java.io.StringReader
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.SAXParserFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.network.SharedHttp
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** The local mark of every coin Aksara names: one white disc each, so they stand together in any theme. */
@DrawableRes internal fun coinLogo(symbol:String):Int?=when(symbol.uppercase(Locale.US)) {
    "BTC"->R.drawable.coin_btc;"ETH"->R.drawable.coin_eth;"XRP"->R.drawable.coin_xrp;"LTC"->R.drawable.coin_ltc
    "BCH"->R.drawable.coin_bch;"SOL"->R.drawable.coin_sol;"ADA"->R.drawable.coin_ada;"LINK"->R.drawable.coin_link
    "UNI"->R.drawable.coin_uni;"MATIC"->R.drawable.coin_matic;"AVAX"->R.drawable.coin_avax;"DOT"->R.drawable.coin_dot
    "ATOM"->R.drawable.coin_atom;"WLD"->R.drawable.coin_wld;"XLM"->R.drawable.coin_xlm;"SNX"->R.drawable.coin_snx
    "MKR"->R.drawable.coin_mkr;"CRV"->R.drawable.coin_crv;"AAVE"->R.drawable.coin_aave;"NEAR"->R.drawable.coin_near
    "ALGO"->R.drawable.coin_algo;"HBAR"->R.drawable.coin_hbar;"GRT"->R.drawable.coin_grt
    else->null
}

internal fun dollars(value:Double):String=String.format(Locale.US,when{value<0.01->"$%,.6f";value<1->"$%,.4f";value<1000->"$%,.2f";else->"$%,.0f"},value)
internal fun ringgit(value:Double):String=String.format(Locale.US,if(value<1000)"RM %,.2f" else "RM %,.0f",value)

internal data class CryptoHeadline(val title:String,val link:String,val at:Instant)

/** "12 min", "3 h" or "2 d": the shortest honest age of a headline. */
internal fun headlineAge(at:Instant,now:Instant):String {
    val minutes=Duration.between(at,now).toMinutes().coerceAtLeast(0)
    return when{minutes<60->"$minutes min";minutes<48*60->"${minutes/60} h";else->"${minutes/(24*60)} d"}
}

/**
 * Headlines from the feed Cointelegraph publishes for readers. Only the title, the time and the link are read; the article
 * opens on its own site. Its terms keep the content for personal reading and away from AI, so nothing here is written to
 * storage or given to a model.
 */
internal object CryptoNews {
    const val SOURCE="Cointelegraph"
    private const val FEED="https://cointelegraph.com/rss"
    private const val HOST="cointelegraph.com"
    private const val TTL_MS=15*60_000L
    private val client by lazy{SharedHttp.builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS).build()}
    @Volatile private var held:Pair<Long,List<CryptoHeadline>>?=null

    /** Whether the publisher has answered since [at]. */
    fun readSince(at:Long)=held?.let{it.first>=at}==true

    /** The latest headlines, those read before when the source does not answer, or null when there are none. */
    suspend fun latest(force:Boolean=false):List<CryptoHeadline>? = withContext(Dispatchers.IO) {
        val now=System.currentTimeMillis()
        held?.takeIf{!force&&now-it.first in 0 until TTL_MS}?.let{return@withContext it.second}
        try {
            val response=client.newCall(Request.Builder().url(FEED).header("Accept","application/rss+xml, application/xml")
                .header("User-Agent","AksaraAndroid").build()).awaitBoundedText(1_000_000)
            check(response.isSuccessful){"HTTP ${response.code}"}
            parse(response.text).also{held=now to it}
        } catch(cancelled:CancellationException){throw cancelled} catch(_:Exception){held?.second}
    }

    fun parse(xml:String):List<CryptoHeadline> {
        // A feed needs no document type; without one there are no entities to expand.
        require(!xml.contains("<!DOCTYPE",true)){"Unexpected document type"}
        val found=mutableListOf<CryptoHeadline>()
        SAXParserFactory.newInstance().newSAXParser().parse(InputSource(StringReader(xml)),object:DefaultHandler() {
            var inside=false;var title="";var link="";var date="";val text=StringBuilder()
            override fun startElement(uri:String?,local:String?,name:String,attributes:Attributes?) {
                if(name=="item"){inside=true;title="";link="";date=""}
                text.setLength(0)
            }
            override fun characters(part:CharArray,start:Int,length:Int) { if(inside)text.append(part,start,length) }
            override fun endElement(uri:String?,local:String?,name:String) {
                if(inside)when(name) {
                    "title"->title=text.toString();"link"->link=text.toString();"pubDate"->date=text.toString()
                    "item"->{inside=false;headline(title,link,date)?.let(found::add)}
                }
                text.setLength(0)
            }
        })
        require(found.isNotEmpty()){"No headlines"}
        return found.distinctBy{it.link}.sortedByDescending{it.at}.take(15)
    }
    private fun headline(title:String,link:String,date:String):CryptoHeadline? {
        val shown=title.replace(Regex("\\s+")," ").trim().take(240).ifEmpty{return null}
        val url=link.trim().toHttpUrlOrNull()?.takeIf{it.isHttps&&(it.host==HOST||it.host.endsWith(".$HOST"))}?:return null
        val at=runCatching{ZonedDateTime.parse(date.trim(),DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()}.getOrNull()?:return null
        return CryptoHeadline(shown,url.toString(),at)
    }
}
