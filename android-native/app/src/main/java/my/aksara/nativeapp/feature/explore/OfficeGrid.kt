package my.aksara.nativeapp.feature.explore

import org.json.JSONArray
import org.json.JSONObject


/**
 * Native adaptations of GenOffice (Apache-2.0), pinned 3f26e998:
 * packages/xlsx-gateway/src/gateway/csv-import.ts (quote-state rows),
 * domain/cell-address.ts (A1 addresses), domain/sort-range.ts (stable blank-last order).
 * Aksara keeps every cell as literal text and bounds editable sheets for mobile.
 */
internal object OfficeGrid {
    const val MAX_ROWS=10_000
    const val MAX_COLS=256
    const val MAX_CELLS=100_000
    const val MAX_CHARS=1_000_000
    private const val MAX_CELL=32_767
    private val separators=listOf(',', ';', '\t')

    fun validate(rows:List<List<String>>){
        require(rows.size<=MAX_ROWS)
        var count=0;var chars=0
        rows.forEach{row->
            require(row.isNotEmpty()&&row.size<=MAX_COLS)
            count+=row.size;require(count<=MAX_CELLS)
            row.forEach{value->require(value.length<=MAX_CELL&&value.none{it<' '&&it !in "\r\n\t"});chars+=value.length;require(chars<=MAX_CHARS)}
        }
    }

    // Explicitly quoted fields and escaped quotes are preserved. Unlike an
    // external export, internal encoding never prefixes apostrophes to values.
    fun parse(input:String,delimiter:Char='\t',check:()->Unit={}):List<List<String>>{
        require(delimiter in separators&&input.length<=MAX_CHARS*2)
        val text=input
        val sep=delimiter
        if(text.isEmpty())return emptyList()
        val rows=mutableListOf<List<String>>()
        var row=mutableListOf<String>();val field=StringBuilder()
        var quoted=false;var closed=false;var touched=false;var cells=0
        fun push(){
            require(field.length<=MAX_CELL&&row.size<MAX_COLS&&++cells<=MAX_CELLS)
            row+=field.toString();field.clear();closed=false;touched=false
        }
        fun rowEnd(){push();require(rows.size<MAX_ROWS);rows+=row;row=mutableListOf()}
        var i=0
        check()
        while(i<text.length){
            if(i%4096==0)check()
            val c=text[i++]
            if(quoted){
                if(c=='"'){
                    if(i<text.length&&text[i]=='"'){field.append('"');i++}
                    else{quoted=false;closed=true}
                }else field.append(c)
            }else when{
                c==sep->push()
                c=='\r'||c=='\n'->{if(c=='\r'&&i<text.length&&text[i]=='\n')i++;rowEnd()}
                c=='"'&&!touched&&!closed->{quoted=true;touched=true}
                closed->error("Unexpected character after quoted cell")
                c=='"'->error("Unexpected quote in cell")
                else->{field.append(c);touched=true}
            }
            require(field.length<=MAX_CELL)
        }
        require(!quoted){"Unclosed quoted cell"}
        if(touched||closed||field.isNotEmpty()||row.isNotEmpty())rowEnd()
        validate(rows);check();return rows
    }

    fun csv(text:String,check:()->Unit={}):List<List<String>>{
        val hint=Regex("^\uFEFF?sep=([,;\\t])\\r?\\n",RegexOption.IGNORE_CASE).find(text)
        if(hint!=null)return parse(text.substring(hint.range.last+1),hint.groupValues[1].single(),check)
        // Use complete quoted records, consistent widths first, then field count.
        val candidates=separators.mapNotNull{sep->
            try{sep to parse(text.removePrefix("\uFEFF"),sep,check)}catch(e:java.util.concurrent.CancellationException){throw e}catch(e:IllegalArgumentException){null}catch(e:IllegalStateException){null}
        }
        require(candidates.isNotEmpty()){"Invalid delimited text"}
        val best=candidates.maxWithOrNull(compareBy<Pair<Char,List<List<String>>>>{
            val rows=it.second
            if(rows.size>=2&&rows.first().size>1&&rows.all{r->r.size==rows.first().size})1 else 0
        }.thenBy{it.second.sumOf{r->(r.size-1).coerceAtLeast(0)}})!!
        return best.second
    }

    fun encode(rows:List<List<String>>):String{
        validate(rows)
        return rows.joinToString("\n"){row->row.joinToString("\t"){value->
            if((row.size==1&&value.isEmpty())||value.any{it in "\t\r\n\""})"\""+value.replace("\"","\"\"")+"\"" else value
        }}
    }

    data class Cell(val row:Int,val column:Int)
    fun address(value:String):Cell{
        val match=requireNotNull(Regex("^\\$?([A-Z]{1,3})\\$?([1-9][0-9]{0,6})$").matchEntire(value.trim())){"Invalid A1 address"}
        val col=match.groupValues[1].fold(0){n,c->n*26+(c-'A'+1)}-1
        val row=match.groupValues[2].toInt()-1
        require(row in 0 until MAX_ROWS&&col in 0 until MAX_COLS)
        return Cell(row,col)
    }
    fun columnLabel(col:Int):String{
        require(col in 0 until 16_384)
        var n=col+1;var label=""
        while(n>0){n--;label=('A'+n%26)+label;n/=26}
        return label
    }
    fun edit(rows:List<List<String>>,cell:Cell,value:String)=editMany(rows,mapOf(cell to value))
    fun editMany(rows:List<List<String>>,changes:Map<Cell,String>):List<List<String>>{
        validate(rows)
        val copy=rows.map{it.toMutableList()}.toMutableList()
        changes.forEach{(cell,value)->
            require(cell.row in 0 until MAX_ROWS&&cell.column in 0 until MAX_COLS)
            while(copy.size<=cell.row)copy.add(mutableListOf(""))
            val line=copy[cell.row]
            while(line.size<=cell.column)line+=""
            line[cell.column]=value
        }
        validate(copy);return copy
    }
    private val number=Regex("^-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?$")
    private fun numeric(v:String)=v.takeIf{number.matches(it)&&it.length<=15}?.toBigDecimalOrNull()
    /** Rows move as units; ties preserve original order, blanks always last. */
    fun sort(rows:List<List<String>>,column:Int,ascending:Boolean,header:Boolean):List<List<String>>{
        require(column in 0 until MAX_COLS);validate(rows)
        val start=if(header&&rows.isNotEmpty())1 else 0
        val sorted=rows.drop(start).withIndex().sortedWith{a,b->
            val x=a.value.getOrNull(column).orEmpty();val y=b.value.getOrNull(column).orEmpty()
            val cmp=when{
                x.isEmpty()&&y.isEmpty()->0
                x.isEmpty()->1
                y.isEmpty()->-1
                else->{
                    val nx=numeric(x);val ny=numeric(y)
                    val c=when{nx!=null&&ny!=null->nx.compareTo(ny);nx!=null->-1;ny!=null->1;else->x.compareTo(y,ignoreCase=true)}
                    if(ascending)c else -c
                }
            }
            if(cmp!=0)cmp else a.index.compareTo(b.index)
        }.map{it.value}
        return rows.take(start)+sorted
    }
}

internal enum class OfficeMode { DOCUMENT, SPREADSHEET, PRESENTATION }

/** One atomic stored copy retains content and exact mode; legacy plain text remains readable. */
internal data class OfficeDraft(val mode:OfficeMode=OfficeMode.DOCUMENT,val body:String="",
    val workbook:List<OfficeSheet> = emptyList(),val activeSheet:Int=0,
    val paragraphStyles:Map<Int,OfficeParagraphStyle> = emptyMap(),val slideObjects:List<List<OfficeSlideObject>> = emptyList()){
    private val parsed by lazy{OfficeGrid.parse(body)}
    fun rows()=parsed
    fun pages()=if(body.isEmpty())emptyList() else rows().map{require(it.size==1);it.single()}
    fun asText()=if(mode==OfficeMode.PRESENTATION)pages().joinToString("\n") else body
    fun sheets()=workbook.ifEmpty{listOf(OfficeSheet("Aksara",body))}
    fun paragraphs()=body.split('\n')
    fun style(index:Int)=paragraphStyles[index]?:OfficeParagraphStyle()
    fun withParagraph(index:Int,text:String):OfficeDraft{
        require(mode==OfficeMode.DOCUMENT)
        val inserted=text.split('\n')
        val lines=paragraphs().toMutableList().apply{removeAt(index);addAll(index,inserted)}
        val next=lines.joinToString("\n")
        require(next.length<=OfficeGrid.MAX_CHARS&&lines.size<=OfficeGrid.MAX_ROWS)
        val delta=inserted.size-1
        return copy(body=next,paragraphStyles=if(delta==0)paragraphStyles else paragraphStyles.mapKeys{(at,_)->if(at>index)at+delta else at})
    }
    fun addParagraph(index:Int):OfficeDraft{
        val lines=paragraphs().toMutableList().apply{add(index+1,"")}
        require(lines.size<=OfficeGrid.MAX_ROWS)
        return copy(body=lines.joinToString("\n"),paragraphStyles=paragraphStyles.mapKeys{(at,_)->if(at>index)at+1 else at})
    }
    fun withStyle(index:Int,style:OfficeParagraphStyle):OfficeDraft{
        require(index in paragraphs().indices)
        return copy(paragraphStyles=if(style==OfficeParagraphStyle())paragraphStyles-index else paragraphStyles+(index to style))
    }
    fun editRows(rows:List<List<String>>,formats:Map<String,OfficeCellStyle> = sheets()[activeSheet].formats):OfficeDraft{
        val current=sheets()[activeSheet]
        val next=current.copy(body=OfficeGrid.encode(rows),formats=formats)
        return book(sheets().toMutableList().apply{set(activeSheet,next)},activeSheet)
    }
    fun sortedSheet(column:Int,ascending:Boolean,header:Boolean):OfficeDraft{
        val old=rows()
        val sorted=OfficeGrid.sort(old,column,ascending,header)
        val indexes=old.withIndex().groupBy{it.value}.mapValues{(_,v)->java.util.ArrayDeque(v.map{it.index})}
        val destinations=sorted.mapIndexed{i,row->indexes.getValue(row).removeFirst() to i}.toMap()
        val formats=sheets()[activeSheet].formats.mapKeys{(key,_)->
            val at=OfficeGrid.address(key);OfficeGrid.columnLabel(at.column)+((destinations[at.row]?:at.row)+1)
        }
        return editRows(sorted,formats)
    }
    fun selectSheet(index:Int)=book(sheets(),index)
    fun insertSheet():OfficeDraft{
        val list=sheets()
        require(list.size<OfficeWorkspaceModel.MAX_SHEETS)
        return book(list.toMutableList().apply{add(activeSheet,OfficeSheet(OfficeWorkspaceModel.nextSheetName(list)))},activeSheet)
    }
    fun renameSheet(name:String)=book(sheets().toMutableList().apply{set(activeSheet,get(activeSheet).copy(name=name.trim()))},activeSheet)
    fun removeSheet():OfficeDraft{
        require(sheets().size>1)
        val next=sheets().toMutableList().apply{removeAt(activeSheet)}
        return book(next,activeSheet.coerceAtMost(next.lastIndex))
    }
    fun moveSheet(to:Int)=book(OfficeWorkspaceModel.move(sheets(),activeSheet,to),to)
    fun slides()=slideObjects.ifEmpty{pages().map(OfficeWorkspaceModel::objects)}
    fun switch(next:OfficeMode):OfficeDraft{
        if(mode==next)return this
        val text=asText()
        return when(next){
            OfficeMode.DOCUMENT->OfficeDraft(next,text)
            OfficeMode.SPREADSHEET->grid(if(text.isEmpty())emptyList() else if('\t' in text)OfficeGrid.parse(text) else text.lines().map{listOf(it)})
            OfficeMode.PRESENTATION->deck(text.lines().filter{it.isNotBlank()})
        }
    }
    fun saved():String{
        if(workbook.isEmpty()&&paragraphStyles.isEmpty()&&slideObjects.isEmpty())return "AKSARA-OFFICE-1\n"+mode.name+"\n"+body
        return "AKSARA-OFFICE-2\n"+JSONObject().put("mode",mode.name).put("body",body).put("active",activeSheet)
            .put("workbook",JSONArray().also{a->workbook.forEach{a.put(it.json())}})
            .put("paragraphs",JSONObject().also{j->paragraphStyles.forEach{(index,style)->j.put(index.toString(),style.json())}})
            .put("slides",JSONArray().also{a->slideObjects.forEach{v->a.put(JSONArray().also{b->v.forEach{b.put(it.json())}})}}).toString()
    }
    companion object {
        fun grid(rows:List<List<String>>)=OfficeDraft(OfficeMode.SPREADSHEET,OfficeGrid.encode(rows)).also{it.rows()}
        fun book(sheets:List<OfficeSheet>,active:Int=0):OfficeDraft{
            OfficeWorkspaceModel.validate(sheets);require(active in sheets.indices)
            return if(sheets.size==1&&sheets[0].name=="Aksara"&&sheets[0].formats.isEmpty())OfficeDraft(OfficeMode.SPREADSHEET,sheets[0].body)
                else OfficeDraft(OfficeMode.SPREADSHEET,sheets[active].body,sheets.toList(),active)
        }
        fun deck(pages:List<String>)=OfficeDraft(OfficeMode.PRESENTATION,OfficeGrid.encode(pages.map{listOf(it)})).also{it.pages()}
        fun arrangedDeck(objects:List<List<OfficeSlideObject>>):OfficeDraft{
            OfficeWorkspaceModel.validateSlides(objects)
            return deck(objects.map(OfficeWorkspaceModel::page)).copy(slideObjects=objects)
        }
        fun restore(text:String):OfficeDraft{
            if(text.startsWith("AKSARA-OFFICE-2\n")){
                require(text.length<=12_000_000)
                val j=JSONObject(text.substringAfter('\n'))
                val mode=OfficeMode.valueOf(j.getString("mode"))
                val body=j.getString("body")
                require(body.length<=OfficeGrid.MAX_CHARS*2)
                val workbook=j.getJSONArray("workbook").let{a->require(a.length()<=OfficeWorkspaceModel.MAX_SHEETS);List(a.length()){OfficeSheet.read(a.getJSONObject(it))}}
                val active=j.getInt("active")
                val paragraphs=j.getJSONObject("paragraphs").let{v->v.keys().asSequence().associate{key->key.toInt() to OfficeParagraphStyle.read(v.getJSONObject(key))}}
                val slides=j.getJSONArray("slides").let{a->require(a.length()<=OfficeWorkspaceModel.MAX_SLIDES);List(a.length()){i->a.getJSONArray(i).let{v->require(v.length()<=OfficeWorkspaceModel.MAX_OBJECTS);List(v.length()){OfficeSlideObject.read(v.getJSONObject(it))}}}}
                if(mode==OfficeMode.SPREADSHEET&&workbook.isNotEmpty()){require(book(workbook,active).body==body)}
                else require(workbook.isEmpty()&&active==0)
                if(mode==OfficeMode.DOCUMENT)require(paragraphs.keys.all{it in body.split('\n').indices})else require(paragraphs.isEmpty())
                if(mode==OfficeMode.PRESENTATION&&slides.isNotEmpty())require(arrangedDeck(slides).body==body)else require(slides.isEmpty())
                return OfficeDraft(mode,body,workbook,active,paragraphs,slides)
            }
            if(!text.startsWith("AKSARA-OFFICE-1\n"))return OfficeDraft(body=text)
            val rest=text.substringAfter('\n')
            val draft=OfficeDraft(OfficeMode.valueOf(rest.substringBefore('\n')),rest.substringAfter('\n',""))
            when(draft.mode){OfficeMode.SPREADSHEET->draft.rows();OfficeMode.PRESENTATION->draft.pages();else->Unit}
            return draft
        }
    }
}
