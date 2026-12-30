package my.aksara.nativeapp.feature.writing

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Characters [start, end) that were typed over instead of removed. */
internal data class Strike(val start:Int,val end:Int)

/** One sheet of paper. [flows] marks a sheet that was cut only because it was full, so its text continues unbroken. */
internal data class WritingSheet(val text:String="",val strikes:List<Strike> = emptyList(),val flows:Boolean=false)

internal enum class PaperStyle(val english:String,val malay:String,val paper:Long,val rule:Long,val dark:Boolean=false) {
    IVORY("Ivory","Gading",0xFFF6F0E4,0xFFE4DAC8),
    LAID("Laid","Bertekstur",0xFFEFEBE1,0xFFDCD5C6),
    RULED("Ruled","Bergaris",0xFFFAF8F3,0xFFC9D2D3),
    GRID("Grid","Petak",0xFFF7F8F6,0xFFD5DBD8),
    KRAFT("Kraft","Kraf",0xFFD3B797,0xFFBF9F7C),
    CARBON("Carbon","Karbon",0xFF1E2022,0xFF2E3134,dark=true)
}
/** [onDark] is the same ribbon on dark paper, light enough to read. */
internal enum class InkStyle(val english:String,val malay:String,val ink:Long,val onDark:Long) {
    BLACK("Black","Hitam",0xFF1F1C1A,0xFFEDEAE4),
    SEPIA("Sepia","Sepia",0xFF5A3A26,0xFFE0C3A8),
    RED("Red","Merah",0xFF9A2A2A,0xFFF0A09A),
    GREEN("Green","Hijau",0xFF23563F,0xFF9FD3B4),
    VIOLET("Violet","Ungu",0xFF4F2F66,0xFFD0B4E4)
}
internal enum class TypeFace(val label:String) { MONO("Mono"),MONO_BOLD("Mono Bold"),GROTESK("Grotesk"),SANS("Sans"),HUMANIST("Humanist"),SERIF("Serif") }

internal data class WritingDocument(
    val id:String,val title:String="",val sheets:List<WritingSheet> = listOf(WritingSheet()),
    val paper:PaperStyle=PaperStyle.IVORY,val ink:InkStyle=InkStyle.BLACK,val face:TypeFace=TypeFace.MONO,val size:Int=17,
    val created:Long=0L,val updated:Long=0L,
    /** Stands among the poems of the Library instead of the drafts of the Typewriter. */
    val poem:Boolean=false
) {
    val inkColor get()=if(paper.dark)ink.onDark else ink.ink
    /** The name shown when none was given: the first words actually written. */
    fun displayTitle(untitled:String)=title.ifBlank{
        sheets.asSequence().map{WritingText.clean(it).lineSequence().firstOrNull(String::isNotBlank).orEmpty().trim()}.firstOrNull(String::isNotBlank)?.take(48)?:untitled
    }
}

internal object WritingText {
    /** What a reader is meant to read: everything except the characters that were struck over. */
    fun clean(sheet:WritingSheet):String {
        if(sheet.strikes.isEmpty())return sheet.text
        val out=StringBuilder(sheet.text.length);var from=0
        for(strike in sheet.strikes){
            val start=strike.start.coerceIn(from,sheet.text.length)
            out.append(sheet.text,from,start);from=strike.end.coerceIn(start,sheet.text.length)
        }
        return out.append(sheet.text,from,sheet.text.length).toString()
    }
    fun plain(sheets:List<WritingSheet>):String = buildString{
        sheets.forEachIndexed{index,sheet->
            val text=clean(sheet);append(text)
            if(index<sheets.lastIndex&&!sheet.flows&&!text.endsWith('\n'))append('\n')
        }
    }
    /** Runs of letters and digits, joined by an apostrophe or hyphen inside a word; an ideograph counts as one word. */
    fun words(text:String):Int {
        var count=0;var inside=false;var i=0
        while(i<text.length){
            val point=text.codePointAt(i);val width=Character.charCount(point)
            when{
                Character.isIdeographic(point)->{count++;inside=false}
                Character.isLetterOrDigit(point)->{if(!inside)count++;inside=true}
                inside&&Character.getType(point) in MARKS->Unit
                inside&&(point=='\''.code||point==0x2019||point=='-'.code)&&i+width<text.length&&Character.isLetterOrDigit(text.codePointAt(i+width))->Unit
                else->inside=false
            }
            i+=width
        }
        return count
    }
    private val MARKS=setOf(Character.NON_SPACING_MARK.toInt(),Character.COMBINING_SPACING_MARK.toInt(),Character.ENCLOSING_MARK.toInt())
    fun words(sheets:List<WritingSheet>)=sheets.sumOf{words(clean(it))}
}

internal data class SheetPlace(val sheets:List<WritingSheet>,val index:Int,val caret:Int)

/**
 * A sheet holds a bounded amount of text, so each keystroke lays out one sheet however long the document is. Overflow
 * from typing or a paste continues on new sheets directly after the current one, and nothing is dropped.
 */
internal object WritingSheets {
    const val CAPACITY=6_000
    private fun cut(text:String,capacity:Int):Int {
        val line=text.lastIndexOf('\n',capacity-1);if(line>=capacity/2)return line+1
        val space=text.lastIndexOf(' ',capacity-1);if(space>=capacity/2)return space+1
        return if(Character.isHighSurrogate(text[capacity-1]))capacity-1 else capacity
    }
    fun split(sheet:WritingSheet,capacity:Int=CAPACITY):List<WritingSheet> {
        if(sheet.text.length<=capacity)return listOf(sheet)
        val out=mutableListOf<WritingSheet>();var from=0
        while(sheet.text.length-from>capacity){
            val to=from+cut(sheet.text.substring(from,from+capacity),capacity)
            out+=part(sheet,from,to,flows=true);from=to
        }
        return out+part(sheet,from,sheet.text.length,sheet.flows)
    }
    private fun part(sheet:WritingSheet,from:Int,to:Int,flows:Boolean)=WritingSheet(sheet.text.substring(from,to),
        sheet.strikes.mapNotNull{Strike(maxOf(it.start,from)-from,minOf(it.end,to)-from).takeIf{s->s.end>s.start}},flows)
    fun settle(sheets:List<WritingSheet>,index:Int,caret:Int,capacity:Int=CAPACITY):SheetPlace {
        val parts=split(sheets[index],capacity)
        if(parts.size==1)return SheetPlace(sheets,index,caret)
        var at=index;var rest=caret
        for(part in parts.dropLast(1)){if(rest<part.text.length)break;rest-=part.text.length;at++}
        return SheetPlace(sheets.take(index)+parts+sheets.drop(index+1),at,rest)
    }
}

internal object WritingCodec {
    fun encode(document:WritingDocument):String = JSONObject().put("version",1).put("id",document.id).put("title",document.title)
        .put("paper",document.paper.name).put("ink",document.ink.name).put("face",document.face.name).put("size",document.size)
        .put("created",document.created).put("updated",document.updated).apply{if(document.poem)put("shelf","poem")}
        .put("sheets",JSONArray().apply{document.sheets.forEach{sheet->
            put(JSONObject().put("text",sheet.text).put("flows",sheet.flows).put("strikes",JSONArray().apply{sheet.strikes.forEach{put(it.start);put(it.end)}}))
        }}).toString()

    /** Text is never repaired silently: a file that cannot be understood is an error and stays on disk as it is. */
    fun decode(raw:String,id:String):WritingDocument {
        val root=JSONObject(raw)
        require(root.getInt("version")==1){"Unsupported document version"}
        require(root.getString("id")==id){"Document identity mismatch"}
        val rows=root.getJSONArray("sheets")
        val sheets=(0 until rows.length()).map{i->
            val row=rows.getJSONObject(i);val text=row.getString("text");val marks=row.optJSONArray("strikes")?:JSONArray()
            WritingSheet(text,Strikes.normalise((0 until marks.length()/2).map{Strike(marks.getInt(it*2),marks.getInt(it*2+1))},text.length),row.optBoolean("flows"))
        }.ifEmpty{listOf(WritingSheet())}
        fun <T:Enum<T>> named(values:List<T>,key:String)=root.optString(key).let{name->values.firstOrNull{it.name==name}?:values.first()}
        return WritingDocument(id,root.optString("title"),sheets,named(PaperStyle.entries,"paper"),named(InkStyle.entries,"ink"),
            named(TypeFace.entries,"face"),root.optInt("size",17).coerceIn(12,30),root.optLong("created"),root.optLong("updated"),root.optString("shelf")=="poem")
    }
}

internal data class WritingShelf(val documents:List<WritingDocument>,val unreadable:Int)

/** One app-private file per document. A save replaces the whole file or leaves the previous one untouched. */
internal class WritingStore(private val folder:File,private val clock:()->Long=System::currentTimeMillis) {
    internal var beforeAccess:()->Unit={}
    private fun valid(id:String)=runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false)
    private fun file(id:String):File {require(valid(id)){"Invalid document"};return File(folder,"$id.json")}
    fun create(like:WritingDocument?=null,poem:Boolean=false):WritingDocument {
        val now=clock()
        return WritingDocument(UUID.randomUUID().toString(),paper=like?.paper?:PaperStyle.IVORY,ink=like?.ink?:InkStyle.BLACK,
            face=like?.face?:TypeFace.MONO,size=like?.size?:17,created=now,updated=now,poem=poem)
    }
    @Synchronized fun list():WritingShelf {
        beforeAccess()
        var unreadable=0
        val documents=folder.listFiles().orEmpty().filter{it.extension=="json"&&valid(it.nameWithoutExtension)}.mapNotNull{file->
            runCatching{WritingCodec.decode(file.readText(Charsets.UTF_8),file.nameWithoutExtension)}.getOrElse{unreadable++;null}
        }.sortedByDescending{it.updated}
        return WritingShelf(documents,unreadable)
    }
    @Synchronized fun load(id:String):WritingDocument {beforeAccess();return WritingCodec.decode(file(id).readText(Charsets.UTF_8),id)}
    @Synchronized fun save(document:WritingDocument) {
        beforeAccess()
        val target=file(document.id)
        if(!folder.isDirectory&&!folder.mkdirs())throw IOException("Storage unavailable")
        val temporary=File(folder,document.id+".part")
        try{
            FileOutputStream(temporary).use{out->
                out.write(WritingCodec.encode(document).toByteArray(Charsets.UTF_8));out.flush();out.fd.sync()
            }
            try{Files.move(temporary.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
            catch(_:AtomicMoveNotSupportedException){Files.move(temporary.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING)}
        }finally{temporary.delete()}
    }
    fun duplicate(id:String,title:String):WritingDocument {
        val now=clock()
        return load(id).copy(id=UUID.randomUUID().toString(),title=title,created=now,updated=now).also(::save)
    }
    @Synchronized fun delete(id:String) {
        beforeAccess()
        val target=file(id)
        if(target.exists()&&!target.delete())throw IOException("Could not delete document")
    }
    @Synchronized fun restore(documents:List<WritingDocument>,replace:Boolean) {
        val here=list().documents.mapTo(HashSet()){it.id}
        documents.filter{replace||it.id !in here}.forEach(::save)
        if(replace){val kept=documents.mapTo(HashSet()){it.id};here.filter{it !in kept}.forEach(::delete)}
    }
}
