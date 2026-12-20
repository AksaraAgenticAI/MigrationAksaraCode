package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import my.aksara.nativeapp.core.network.ChatEvent

/** Public publisher metadata only. No chat history, prompt, coordinates or API
 * credentials are sent to feeds. No arbitrary URLs or unbounded downloads. */
internal object AksaraPublicNews {
    private data class Feed(val publisher:String,val url:String,val hosts:Set<String>)
    internal data class Item(val title:String,val url:String,val published:Instant,val publisher:String)
    private val feeds=listOf(
        Feed("BBC Technology","https://feeds.bbci.co.uk/news/technology/rss.xml",setOf("bbc.com","www.bbc.com","bbc.co.uk","www.bbc.co.uk")),
        Feed("TechCrunch","https://techcrunch.com/feed/",setOf("techcrunch.com","www.techcrunch.com")),
        Feed("Ars Technica","https://arstechnica.com/feed/",setOf("arstechnica.com","www.arstechnica.com"))
    )
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(4,TimeUnit.SECONDS).connectTimeout(2,TimeUnit.SECONDS).build()
    fun eligible(question:String):Boolean {
        val q=question.trim().lowercase().replace(Regex("[?.!,]")," ").replace(Regex("\\s+")," ").trim()
        return Regex("^(?:(?:apa|apakah|beri|berikan|senaraikan|cari|semak) )?berita teknologi (?:terkini|terbaru|hari ini|hari ni|semasa)(?: (?:sertakan|dengan|beserta) (?:pautan |link )?sumber(?: sebenar| sahih| rasmi)?)?$").matches(q)
    }
    internal fun parse(bytes:ByteArray,publisher:String,hosts:Set<String>,now:Instant):List<Item>{
        if(bytes.size>400000)return emptyList()
        val parser=Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
        parser.setInput(ByteArrayInputStream(bytes),null)
        val result=mutableListOf<Item>()
        var title="";var link="";var date="";var inItem=false
        while(parser.eventType!=XmlPullParser.END_DOCUMENT){
            if(parser.eventType==XmlPullParser.DOCDECL)return emptyList()
            if(parser.eventType==XmlPullParser.START_TAG){
                when(parser.name){
                    "item"->{inItem=true;title="";link="";date=""}
                    "title"->if(inItem)title=parser.nextText().take(220)
                    "link"->if(inItem)link=parser.nextText().take(1000)
                    "pubDate"->if(inItem)date=parser.nextText().take(120)
                }
            }else if(parser.eventType==XmlPullParser.END_TAG&&parser.name=="item"&&inItem){
                inItem=false
                val url=runCatching{java.net.URI(link.trim())}.getOrNull()
                val published=runCatching{ZonedDateTime.parse(date.trim(),DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()}.getOrNull()
                if(url!=null&&url.scheme=="https"&&url.userInfo==null&&(url.host?.lowercase()?.let{it in hosts}==true)&&
                    published!=null&&!published.isAfter(now.plusSeconds(600))&&!published.isBefore(now.minusSeconds(7*86400L))&&title.isNotBlank()){
                    result.add(Item(title.replace(Regex("[\\p{Cntrl}]")," ").trim(),url.toString(),published,publisher))
                    if(result.size>=30)break
                }
            }
            parser.next()
        }
        return result
    }
    suspend fun fetch():ChatEvent.Done?=supervisorScope {
        val now=Instant.now()
        val all=feeds.map{feed->async(Dispatchers.IO){
            runCatching{
                client.newCall(Request.Builder().url(feed.url).header("Accept","application/rss+xml, application/xml, text/xml").build()).execute().use responseScope@{response->
                    if(!response.isSuccessful)return@responseScope emptyList<Item>()
                    val body=response.body?:return@responseScope emptyList<Item>()
                    if(body.contentLength()>400000)return@responseScope emptyList<Item>()
                    val output=ByteArrayOutputStream()
                    body.byteStream().use{input->
                        val buffer=ByteArray(8192)
                        while(true){val n=input.read(buffer);if(n<0)break;if(output.size()+n>400000)return@responseScope emptyList<Item>();output.write(buffer,0,n)}
                    }
                    parse(output.toByteArray(),feed.publisher,feed.hosts,now)
                }
            }.getOrDefault(emptyList())
        }}.awaitAll().flatten().distinctBy{it.url}.sortedByDescending{it.published}
        if(all.isEmpty())return@supervisorScope null
        val selected=(all.distinctBy{it.publisher}+all).distinctBy{it.url}.take(3)
        val zone=ZoneId.of("Asia/Kuala_Lumpur")
        val formatter=DateTimeFormatter.ofPattern("d MMM uuuu",java.util.Locale.forLanguageTag("ms-MY")).withZone(zone)
        val reply=buildString{
            append("Berita teknologi daripada RSS rasmi penerbit (sehingga 7 hari terakhir):\n\n")
            selected.forEachIndexed{i,item->append(i+1).append(". ").append(item.title).append(" (").append(item.publisher).append(", ").append(formatter.format(item.published)).append(")\n\n")}
            append("Semakan: ").append(AksaraIntelligenceV8.clock()).append(". Tajuk asal dikekalkan. Isi penuh dan dakwaan artikel belum disahkan. 📰🔎")
        }
        ChatEvent.Done(reply,"aksara_local",selected.map{it.publisher+" · "+it.title to it.url},model="publisher-rss-v8",researchStatus="publisher-rss",toolsUsed=listOf("publisher_rss"),evidenceLevel="search_excerpt")
    }
}
