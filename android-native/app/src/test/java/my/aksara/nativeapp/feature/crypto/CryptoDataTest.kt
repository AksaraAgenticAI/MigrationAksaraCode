package my.aksara.nativeapp.feature.crypto

import java.io.File
import java.time.Instant
import my.aksara.nativeapp.feature.today.*
import org.junit.Assert.*
import org.junit.Test

class CryptoDataTest {
    private fun item(title:String,link:String,date:String)="<item><title>$title</title><pubDate>$date</pubDate><link><![CDATA[$link]]></link><description>x</description></item>"
    private fun feed(vararg items:String)="""<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>Cointelegraph.com News</title><link>https://cointelegraph.com</link>${items.joinToString("")}</channel></rss>"""

    @Test fun everyCoinHasItsOwnLogo() {
        val coins=(TodayShariahReference.listed+TodayShariahReference.unverified).map{it.symbol}
        val logos=coins.map{requireNotNull(coinLogo(it)){it}}
        assertEquals(23,logos.toSet().size)
        assertNull(coinLogo("DOGE"))
    }
    /** Android reads an arc's two flags only when they stand apart from the numbers around them. */
    @Test fun logosAreWrittenAsAndroidReadsThem() {
        val files=File("src/main/res/drawable").listFiles{file->file.name.startsWith("coin_")}!!
        assertEquals(23,files.size)
        for(file in files)for(path in Regex("pathData=\"([^\"]+)\"").findAll(file.readText()))
            for(arc in Regex("[aA]([^a-zA-Z]*)").findAll(path.groupValues[1])){
                val parts=arc.groupValues[1].trim().split(Regex("\\s+"))
                assertEquals(file.name,0,parts.size%7)
                assertTrue(file.name,parts.chunked(7).all{it[3] in setOf("0","1")&&it[4] in setOf("0","1")})
            }
    }
    @Test fun headlinesAreReadNewestFirst() {
        val news=CryptoNews.parse(feed(
            item("Older","https://cointelegraph.com/news/a?utm_source=rss_feed","Fri, 25 Dec 2026 13:33:38 +0000"),
            item("Bitcoin &amp; the\n market","https://cointelegraph.com/news/b","Sat, 26 Dec 2026 12:00:00 +0000")))
        assertEquals(listOf("Bitcoin & the market","Older"),news.map{it.title})
        assertEquals("https://cointelegraph.com/news/b",news[0].link)
    }
    @Test fun onlyThePublishersOwnSecureLinksOpen() {
        val good=item("Good","https://cointelegraph.com/news/a","Sat, 26 Dec 2026 12:00:00 +0000")
        val bad=listOf("http://cointelegraph.com/x","https://evil.example/x","https://cointelegraph.com.evil.example/x","javascript:alert(1)","")
            .map{item("Bad",it,"Sat, 26 Dec 2026 13:00:00 +0000")}
        assertEquals(listOf("Good"),CryptoNews.parse(feed(good,*bad.toTypedArray(),item("No date","https://cointelegraph.com/y","soon"))).map{it.title})
    }
    @Test fun aFeedWithEntitiesOrWithoutHeadlinesIsRefused() {
        assertThrows(IllegalArgumentException::class.java){CryptoNews.parse("""<!DOCTYPE x [<!ENTITY a "b">]>"""+feed(item("&a;","https://cointelegraph.com/a","Sat, 26 Dec 2026 12:00:00 +0000")))}
        assertThrows(IllegalArgumentException::class.java){CryptoNews.parse(feed())}
        assertThrows(Exception::class.java){CryptoNews.parse("<html><body>Security checkpoint")}
    }
    @Test fun agesAreShort() {
        val now=Instant.parse("2026-12-26T12:00:00Z")
        assertEquals(listOf("0 min","59 min","1 h","47 h","2 d"),listOf(-5L,59,60,47*60+59,48*60).map{headlineAge(now.minusSeconds(it*60),now)})
    }
    @Test fun aLongHistoryKeepsItsWholeRangeAndItsLastPrice() {
        val prices=TodayDetailParsers.btcHistory("{\"prices\":["+(1..721).joinToString(","){"[${it*1000},${40000+it}]"}+"]}")
        assertTrue(prices.size in 60..120)
        assertEquals(40721.0,prices.last().usd,0.0)
        assertTrue(prices.first().at<8000)
        assertEquals(10.0,changeOver(listOf(CryptoPrice(1,100.0),CryptoPrice(2,110.0)))!!,1e-9)
    }
    @Test fun moneyIsWrittenForItsSize() {
        assertEquals(listOf("$49,385","$2.22","$0.1262","$0.000012"),listOf(49385.0,2.22,0.126156,0.000012).map(::dollars))
        assertEquals("RM 205,369",ringgit(205369.0))
    }
}
