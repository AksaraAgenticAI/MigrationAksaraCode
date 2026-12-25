package my.aksara.nativeapp.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.LocalModalDismiss

/** Three covers in portrait; wider windows add covers instead of stretching them. */
internal fun bookshelfColumns(widthDp:Float):Int = when {
    widthDp<270f->2
    widthDp<520f->3
    else->(widthDp/148f).toInt().coerceIn(4,8)
}
/** Text cards need a readable measure, so they gain columns much later than covers do. */
internal fun readingColumns(widthDp:Float):Int = (widthDp/330f).toInt().coerceIn(1,3)

/** A hero never takes more than about half of a short (landscape or split) window. */
internal fun editorialHeroHeight(widthDp:Float,heightDp:Float):Float =
    minOf(widthDp*.56f,heightDp*.46f,320f).coerceAtLeast(104f)

/** Left-aligned title used by the full-size reading, writing and weather surfaces. */
@Composable internal fun EditorialHeader(title:String,onBack:()->Unit,modifier:Modifier=Modifier,closeModal:Boolean=false,ink:Color=AksaraUnifiedGlass.primary,
    actions:@Composable RowScope.()->Unit={}) {
    val back=uiLabel("Back","Kembali")
    val dismiss=LocalModalDismiss.current
    Row(modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).aksaraBouncyClick{if(dismiss!=null&&closeModal)dismiss(onBack) else onBack()}
            .semantics{contentDescription=back},contentAlignment=Alignment.Center){
            AksaraIcon("arrow-left",Modifier.size(20.dp),ink)
        }
        AksaraText(title,Modifier.weight(1f).padding(horizontal=6.dp).semantics{heading()},size=20f,line=26f,weight=650,color=ink,
            maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        actions()
    }
}

@Composable internal fun EditorialAction(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,active:Boolean=false,ink:Color=AksaraUnifiedGlass.primary) {
    Box(modifier.size(44.dp).clip(RoundedCornerShape(15.dp))
        .background(if(active)ink.copy(alpha=.14f) else Color.Transparent)
        .aksaraBouncyClick(enabled=enabled,onClick=onClick).semantics{contentDescription=label},contentAlignment=Alignment.Center){
        AksaraIcon(icon,Modifier.size(20.dp),if(enabled)ink else ink.copy(alpha=.5f))
    }
}

/** Ends what is going on: the same red glass everywhere, from ending a voice session to stopping a reading. */
@Composable internal fun EditorialEnd(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier,size:Dp=40.dp,iconSize:Dp=18.dp) {
    AksaraGlassSurface(modifier.size(size).aksaraBouncyClick(onClick=onClick).semantics{contentDescription=label},radius=999.dp,
        brush=Brush.linearGradient(listOf(Color(189,75,84,214),Color(105,33,52,214))),border=Color.Transparent,surfaceTint=Color(0xFFB32635),role=LiquidGlassRole.Row){
        AksaraIcon(icon,Modifier.align(Alignment.Center).size(iconSize),Color.White)
    }
}

@Composable internal fun EditorialSection(text:String,modifier:Modifier=Modifier) =
    AksaraText(text,modifier.semantics{heading()},size=16f,line=22f,weight=650,color=AksaraUnifiedGlass.primary)

/** A measured fraction only; callers pass the real reading or loading position. */
@Composable internal fun EditorialProgress(fraction:Float,modifier:Modifier=Modifier,height:Dp=3.dp,ink:Color=AksaraUnifiedGlass.primary) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(99.dp)).background(ink.copy(alpha=.16f))){
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f,1f)).background(ink.copy(alpha=.85f)))
    }
}

/** The shared selector with stable ids behind translated labels. */
@Composable internal fun EditorialChoice(options:List<Pair<String,String>>,selected:String,enabled:Boolean=true,onSelect:(String)->Unit) =
    my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(options.map{it.second},options.firstOrNull{it.first==selected}?.second.orEmpty(),enabled){label->
        options.firstOrNull{it.second==label}?.let{onSelect(it.first)}
    }
