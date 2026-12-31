package my.aksara.nativeapp.feature.explore

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Native, bounded editing model; no remote links or executable worksheet formula storage. */
internal enum class OfficeAlign { LEFT, CENTER, RIGHT }
internal enum class OfficeParagraphKind { BODY, HEADING, BULLET, NUMBERED }
internal data class OfficeParagraphStyle(val kind:OfficeParagraphKind=OfficeParagraphKind.BODY,val align:OfficeAlign=OfficeAlign.LEFT,val bold:Boolean=false,val italic:Boolean=false,val spacing:Int=2){
    init{require(spacing in 0..5)}
    fun json()=JSONObject().put("kind",kind.name).put("align",align.name).put("bold",bold).put("italic",italic).put("spacing",spacing)
    companion object{
        fun read(j:JSONObject)=OfficeParagraphStyle(OfficeParagraphKind.valueOf(j.getString("kind")),OfficeAlign.valueOf(j.getString("align")),j.getBoolean("bold"),j.getBoolean("italic"),j.getInt("spacing"))
        // GenOffice commands/paragraph-spacing.ts (3f26e998); 1/20 pt spacing and line multipliers.
        val afterTwips=listOf(0,80,120,200,120,160)
        val lineScale=listOf(1f,1f,1.15f,1.15f,1.5f,2f)
    }
}
internal data class OfficeCellStyle(val bold:Boolean=false,val align:OfficeAlign=OfficeAlign.LEFT){
    fun json()=JSONObject().put("bold",bold).put("align",align.name)
    companion object{fun read(j:JSONObject)=OfficeCellStyle(j.getBoolean("bold"),OfficeAlign.valueOf(j.getString("align")))}
}
internal data class OfficeSheet(val name:String,val body:String="",val formats:Map<String,OfficeCellStyle> = emptyMap()){
    private val parsed by lazy{OfficeGrid.parse(body)}
    fun rows()=parsed
    init {
        require(name.length in 1..31&&!name.startsWith("\u0027")&&!name.endsWith("\u0027")&&name.none{it in "[]:*?/\\"||it<' '})
        require(body.length<=OfficeGrid.MAX_CHARS*2&&formats.size<=OfficeGrid.MAX_CELLS)
    }
    fun json()=JSONObject().put("name",name).put("body",body).put("formats",JSONObject().also{j->formats.forEach{(at,style)->j.put(at,style.json())}})
    companion object{
        fun read(j:JSONObject)=OfficeSheet(j.getString("name"),j.getString("body"),j.getJSONObject("formats").let{f->f.keys().asSequence().associateWith{at->OfficeGrid.address(at);OfficeCellStyle.read(f.getJSONObject(at))}}).also{it.rows()}
    }
}
/** Slide text boxes retain their position/size and order; units are thousandths of the slide canvas. */
internal data class OfficeSlideObject(val text:String,val x:Int=64,val y:Int=96,val width:Int=872,val height:Int=240,val bold:Boolean=false){
    init{require(text.length<=32_767&&x in 0..900&&y in 0..900&&width in 100..1000-x&&height in 80..1000-y)}
    fun json()=JSONObject().put("text",text).put("x",x).put("y",y).put("w",width).put("h",height).put("bold",bold)
    fun shift(dx:Int,dy:Int)=copy(x=(x+dx).coerceIn(0,minOf(900,1000-width)),y=(y+dy).coerceIn(0,minOf(900,1000-height)))
    fun resize(dw:Int,dh:Int)=copy(width=(width+dw).coerceIn(100,1000-x),height=(height+dh).coerceIn(80,1000-y))
    companion object{fun read(j:JSONObject)=OfficeSlideObject(j.getString("text"),j.getInt("x"),j.getInt("y"),j.getInt("w"),j.getInt("h"),j.getBoolean("bold"))}
}
internal object OfficeWorkspaceModel{
    const val MAX_SHEETS=32
    const val MAX_SLIDES=500
    const val MAX_OBJECTS=16
    fun validate(sheets:List<OfficeSheet>){
        require(sheets.size in 1..MAX_SHEETS)
        require(sheets.map{it.name.lowercase(Locale.ROOT)}.distinct().size==sheets.size)
        var cells=0;var chars=0
        for(s in sheets){
            val rows=s.rows()
            cells+=rows.sumOf{it.size};chars+=rows.sumOf{r->r.sumOf{it.length}}
            require(cells<=OfficeGrid.MAX_CELLS&&chars<=OfficeGrid.MAX_CHARS)
            s.formats.keys.forEach{OfficeGrid.address(it)}
        }
    }
    // GenOffice sheet-tab-menu.ts: stable move before target; retain selected identity.
    fun <T> move(items:List<T>,from:Int,to:Int):List<T>{
        require(from in items.indices&&to in items.indices)
        return items.toMutableList().apply{add(to,removeAt(from))}
    }
    fun nextSheetName(sheets:List<OfficeSheet>):String {
        val used=sheets.map{it.name.lowercase(Locale.ROOT)}.toSet()
        return (1..MAX_SHEETS+1).map{"Sheet $it"}.first{it.lowercase(Locale.ROOT) !in used}
    }
    fun objects(page:String):List<OfficeSlideObject>{
        val title=page.substringBefore('\n')
        val body=page.substringAfter('\n',"")
        return listOf(OfficeSlideObject(title,64,80,872,220,true),OfficeSlideObject(body,64,350,872,560))
    }
    fun validateSlides(objects:List<List<OfficeSlideObject>>){
        require(objects.size<=MAX_SLIDES&&objects.all{it.size in 1..MAX_OBJECTS})
        require(objects.sumOf{list->list.sumOf{it.text.length}}<=OfficeGrid.MAX_CHARS)
    }
    fun page(objects:List<OfficeSlideObject>)=objects.joinToString("\n"){it.text}
}
