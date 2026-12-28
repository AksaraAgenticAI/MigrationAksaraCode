package my.aksara.nativeapp.core.design

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * GitHub-flavoured Markdown tables, parsed outside the paragraph renderer so a wide table keeps readable columns
 * and scrolls horizontally instead of being squeezed into the message width. Only well-formed tables (header,
 * delimiter row, matching column count) are extracted; anything else stays ordinary Markdown text.
 */
internal object MarkdownTable {
    enum class Align { START, CENTER, END }
    data class Table(val header:List<String>,val align:List<Align>,val rows:List<List<String>>)
    sealed interface Block { data class Text(val text:String):Block; data class Grid(val table:Table):Block }

    private val delimiterCell=Regex("""^\s*:?-{3,}:?\s*$""")
    private const val MAX_COLUMNS=24
    private const val MAX_ROWS=400

    /** Cells of one row: outer pipes optional, `\|` is a literal pipe, pipes inside `code` stay in the cell. */
    fun cells(line:String):List<String>? {
        if('|' !in line)return null
        val out=mutableListOf<String>();val cell=StringBuilder();var code=false;var i=0
        val body=line.trim().let{if(it.startsWith("|"))it.substring(1) else it}
        while(i<body.length){
            val c=body[i]
            when{
                c=='\\'&&i+1<body.length&&body[i+1]=='|'->{cell.append('|');i++}
                c=='`'->{code=!code;cell.append(c)}
                c=='|'&&!code->{out+=cell.toString().trim();cell.setLength(0)}
                else->cell.append(c)
            }
            i++
        }
        if(cell.isNotBlank()||!body.trimEnd().endsWith("|"))out+=cell.toString().trim()
        return out.takeIf{it.isNotEmpty()&&it.size<=MAX_COLUMNS}
    }

    private fun alignment(cell:String)=cell.trim().let{when{it.startsWith(":")&&it.endsWith(":")->Align.CENTER;it.endsWith(":")->Align.END;else->Align.START}}

    fun split(source:String):List<Block> {
        // A grid needs pipes in both its header and delimiter. Ordinary prose needs no line/cell allocations.
        if('|' !in source)return listOf(Block.Text(if(source.isBlank())source else source.trimEnd('\n')))
        val lines=source.split('\n')
        val blocks=mutableListOf<Block>();val text=StringBuilder()
        fun flush(){if(text.isNotEmpty()){blocks+=Block.Text(text.toString().trimEnd('\n'));text.setLength(0)}}
        var i=0
        while(i<lines.size){
            val header=cells(lines[i])
            val delimiter=if(header==null)null else lines.getOrNull(i+1)?.let(::cells)
            if(header!=null&&delimiter!=null&&delimiter.size==header.size&&delimiter.all{delimiterCell.matches(it)}){
                val rows=mutableListOf<List<String>>()
                var j=i+2
                while(j<lines.size&&rows.size<MAX_ROWS){
                    val row=lines[j].takeIf{it.isNotBlank()}?.let(::cells)?:break
                    rows+=List(header.size){row.getOrElse(it){""}}
                    j++
                }
                flush()
                blocks+=Block.Grid(Table(header,delimiter.map(::alignment),rows))
                i=j
                continue
            }
            text.append(lines[i]).append('\n')
            i++
        }
        flush()
        return blocks.filterNot{it is Block.Text&&it.text.isBlank()}.ifEmpty{listOf(Block.Text(source))}
    }

    /** Inline emphasis and code inside a cell; no links or HTML are interpreted. */
    fun inline(cell:String,code:SpanStyle):AnnotatedString = buildAnnotatedString {
        var i=0
        while(i<cell.length){
            val c=cell[i]
            if(c=='`'){val end=cell.indexOf('`',i+1);if(end>i){withStyle(code){append(cell.substring(i+1,end))};i=end+1;continue}}
            if(cell.startsWith("**",i)){val end=cell.indexOf("**",i+2);if(end>i+2){withStyle(SpanStyle(fontWeight=FontWeight.SemiBold)){append(cell.substring(i+2,end))};i=end+2;continue}}
            append(c);i++
        }
    }
}

/** Column widths follow the widest cell (bounded), rows follow the tallest cell; the grid scrolls horizontally. */
@Composable internal fun MarkdownTableGrid(table:MarkdownTable.Table,size:Float,color:Color) {
    val light=AksaraThemeState.isLight
    val headerBackground=if(light)AksaraThemeState.secondarySurface else Color(0x33FFFFFF)
    val open=LocalOpenText.current
    val rule=color.copy(alpha=if(open).24f else .14f)
    val shadow=AksaraTypography.adaptiveShadow(color,open=open)
    val code=SpanStyle(fontFamily=FluidityTypography.mono)
    val columns=table.header.size
    val maxCell=280.dp
    val minCell=56.dp
    androidx.compose.foundation.layout.Box(Modifier.clip(RoundedCornerShape(9.dp)).horizontalScroll(rememberScrollState())) {
        Layout(content={
            (listOf(table.header)+table.rows).forEachIndexed{rowIndex,row->
                row.forEachIndexed{column,value->
                    val style=AksaraTypography.style(size-1f,(size-1f)*1.45f,if(rowIndex==0)600 else 400,color).copy(shadow=shadow,
                        textAlign=when(table.align.getOrNull(column)){MarkdownTable.Align.CENTER->TextAlign.Center;MarkdownTable.Align.END->TextAlign.End;else->TextAlign.Start})
                    BasicText(MarkdownTable.inline(value,code),
                        // On the wallpaper there is no box: a rule under each row that fades out at both ends of the table.
                        (if(open)Modifier.drawBehind{
                            val clear=rule.copy(alpha=0f)
                            val stops=listOf(if(column==0)clear else rule,rule,if(column==columns-1)clear else rule)
                            if(rowIndex<table.rows.size)drawLine(Brush.horizontalGradient(stops),Offset(0f,this.size.height),Offset(this.size.width,this.size.height),1.dp.toPx())
                        } else Modifier.background(if(rowIndex==0)headerBackground else if(rowIndex%2==0)rule.copy(alpha=.05f) else Color.Transparent))
                            .padding(horizontal=10.dp,vertical=6.dp),style=style)
                }
            }
        }){measurables,_->
            val max=maxCell.roundToPx();val min=minCell.roundToPx()
            val loose=measurables.map{it.maxIntrinsicWidth(Int.MAX_VALUE).coerceIn(min,max)}
            val widths=IntArray(columns){c->loose.filterIndexed{i,_->i%columns==c}.maxOrNull()?:min}
            // Intrinsics first, then exactly one measurement per cell (Compose forbids measuring twice).
            val heights=measurables.chunked(columns).map{r->r.mapIndexed{c,m->m.maxIntrinsicHeight(widths[c])}.max()}
            val rowsFixed=measurables.chunked(columns).mapIndexed{r,ms->ms.mapIndexed{c,m->m.measure(Constraints.fixed(widths[c],heights[r]))}}
            layout(widths.sum(),heights.sum()){
                var y=0
                rowsFixed.forEachIndexed{r,row->var x=0;row.forEachIndexed{c,p->p.place(x,y);x+=widths[c]};y+=heights[r]}
            }
        }
    }
}
