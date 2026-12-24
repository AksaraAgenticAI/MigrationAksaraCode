package my.aksara.nativeapp.feature.chat

import android.content.Context
import org.json.JSONArray

internal data class LocalJourneyEntry(val question:String,val answer:String,val group:String)
internal data class PhilosophyQuote(val question:String,val author:String,val work:String,val translation:String,val url:String,val category:String,
    val original:String="",val section:String="",val rights:String=""){
    val answer:String get()=if(category=="Philosophy of Love")translation+"\n\n"+author+" · "+work
        else "“"+translation+"”\n\n"+author+" • [Source]("+url+")"
}
// Only new Love receipts have a plain author/work footer. Legacy source
// links and all other categories continue through the original renderer.
internal fun loveAttribution(text:String):String? {
    val footer=text.substringAfterLast("\n\n","")
    return footer.takeIf{it.contains(" · ")&&!it.contains("[Source](")&&'\n' !in it}
}

// Compact legacy quote footers on display only; persisted text and source URLs are unchanged.
internal fun compactPhilosophyAttribution(text:String):String {
    val split=text.lastIndexOf("\n\n")
    if(split<0)return text
    val footer=text.substring(split+2)
    val source=footer.lastIndexOf(" · [Source](")
    if(source<0||!footer.endsWith(")"))return text
    val attribution=footer.substring(0,source)
    val author=attribution.substringBefore(" · ").trim()
    if(author.isBlank()||!attribution.contains(" · "))return text
    return text.substring(0,split+2)+author+" • "+footer.substring(source+3)
}
internal fun loadPhilosophyQuotes(context:Context):List<PhilosophyQuote>{
    val quotes=JSONArray(context.assets.open("philosophy-journey.json").bufferedReader().use{it.readText()})
    return (0 until quotes.length()).map{i->
        val row=quotes.getJSONObject(i)
        val author=row.getString("author")
        PhilosophyQuote(if(i==0)"Words of Wisdom" else "Words of Wisdom "+(i+1)+" · "+author,author,row.getString("work"),row.getString("translation"),row.getString("url"),row.getString("category"),
            row.optString("original"),row.optString("section"),row.optString("rights"))
    }
}

/** One authored chapter of Beyond the Code; [part] groups the contents page. */
internal data class JourneyChapter(val part:String,val title:String,val text:String)

internal fun loadJourneyChapters(context:Context):List<JourneyChapter> {
    val rows=JSONArray(context.assets.open("journey.json").bufferedReader().use{it.readText()})
    return (0 until rows.length()).map{i->rows.getJSONObject(i).let{JourneyChapter(it.getString("part"),it.getString("title"),it.getString("text"))}}
}

internal fun loadLocalJourneys(context:Context):List<LocalJourneyEntry> {
    fun read(name:String)=JSONArray(context.assets.open(name).bufferedReader().use{it.readText()})
    val entries=mutableListOf<LocalJourneyEntry>()
    loadPhilosophyQuotes(context).forEach{quote->entries+=LocalJourneyEntry(quote.question,quote.answer,"philosophy")}
    val poems=read("karya-index.json")
    var index=0
    for(i in 0 until poems.length()) {
        val row=poems.getJSONObject(i)
        val title=row.getString("title")
        if(title.equals("ANTARA CAHAYA DAN GELAP",ignoreCase=true))continue
        val lines=row.getJSONArray("lines")
        val body=(0 until lines.length()).joinToString("\n"){lines.getString(it)}
        entries+=LocalJourneyEntry(if(index==0)"Puisi Gaya Bebas" else "Puisi Gaya Bebas "+(index+1)+" · "+title,
            "Puisi Gaya Bebas\n\n"+title+"\n\n"+body+"\n\nShaiful Ridhwan","poetry")
        index++
    }
    return entries
}
