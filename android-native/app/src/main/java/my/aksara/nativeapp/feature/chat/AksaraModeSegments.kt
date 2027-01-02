package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraModeSegments(labels:List<String>,selected:String,enabled:Boolean,onSelect:(String)->Unit)=
    AksaraGlobalSelector(labels,selected,enabled,onSelect=onSelect)

/** Shared selection behavior. Vertical presentation accommodates long labels. */
@Composable
internal fun AksaraGlobalSelector(labels:List<String>,selected:String,enabled:Boolean=true,vertical:Boolean=false,horizontalScroll:Boolean=false,optionEnabled:(String)->Boolean={true},onSelect:(String)->Unit){
    require(labels.isNotEmpty())
    val animated=aksaraMotionAllowed()
    if(vertical){
        val rowHeight=42.dp
        Box(Modifier.fillMaxWidth().height(rowHeight*labels.size)){
            val span=rememberLiquidSpan(labels.indexOf(selected).coerceAtLeast(0).toFloat(),animated)
            if(selected in labels)AksaraSelectionLens(Modifier.liquidSpan(span,vertical=true,slots=labels.size).padding(2.dp),14.dp,AksaraUnifiedGlass.primary.copy(alpha=.14f))
            Column(Modifier.fillMaxSize()){
                labels.forEach{label->Box(Modifier.fillMaxWidth().height(rowHeight).aksaraMotionClick(enabled=enabled&&optionEnabled(label),selected=selected==label){onSelect(label)},contentAlignment=Alignment.Center){AksaraText(label,size=12f,weight=if(selected==label)700 else 500)}}
            }
        }
        return
    }
    if(horizontalScroll){
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)){
            labels.forEach { label ->
                val chosen=selected==label
                Box(Modifier.width(116.dp).height(40.dp).aksaraMotionClick(enabled=enabled&&optionEnabled(label),selected=chosen){onSelect(label)},contentAlignment=Alignment.Center){
                    if(chosen) AksaraSelectionLens(Modifier.matchParentSize(),14.dp,AksaraUnifiedGlass.primary.copy(alpha=.14f))
                    AksaraText(label,size=12f,weight=if(chosen)700 else 500)
                }
            }
        }
        return
    }
    // Light and Dark: the same track on the page as inside a card. Glass has no fill of its own anywhere.
    AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp),radius=22.dp,border=Color.Transparent,
        surfaceTint=if(AksaraThemeState.isDefault)null else AksaraThemeState.secondarySurface){
      Box(Modifier.fillMaxSize().padding(2.dp)){
        val span=rememberLiquidSpan(labels.indexOf(selected).coerceAtLeast(0).toFloat(),animated)
        if(selected in labels)AksaraSelectionLens(Modifier.liquidSpan(span,vertical=false,slots=labels.size).padding(1.dp),20.dp,AksaraUnifiedGlass.primary.copy(alpha=.14f))
        Row(Modifier.fillMaxSize()){
            labels.forEach{label->
                Box(Modifier.weight(1f).fillMaxHeight().aksaraMotionClick(enabled=enabled&&optionEnabled(label),selected=selected==label){onSelect(label)},contentAlignment=Alignment.Center){
                    AksaraText(label,Modifier.padding(horizontal=4.dp),size=13f,line=16f,weight=if(selected==label)700 else 500,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,least=10f)
                }
            }
        }
      }
    }
}

/**
 * Liquid selection: the two edges of the selection glass are separate springs, in slot units. Moving to another slot,
 * the leading edge is stiff and the trailing edge soft, so the glass stretches across like a drop of liquid and
 * gathers again on arrival; its area is continuous, never a jump or a second shape. Reduced motion snaps both edges.
 */
internal class LiquidSpan(start:Float) { val lead=Animatable(start); val tail=Animatable(start+1f) }

@Composable internal fun rememberLiquidSpan(index:Float,animated:Boolean):LiquidSpan {
    val span=remember{LiquidSpan(index)}
    LaunchedEffect(index,animated){
        if(!animated){span.lead.snapTo(index);span.tail.snapTo(index+1f);return@LaunchedEffect}
        val forward=index>span.lead.value
        launch{span.lead.animateTo(index,spring(dampingRatio=.78f,stiffness=if(forward) 360f else 900f))}
        launch{span.tail.animateTo(index+1f,spring(dampingRatio=.78f,stiffness=if(forward) 900f else 360f))}
    }
    return span
}

/** Places the selection across [slots] equal slots of the parent; the edges are read in layout only (no recomposition). */
internal fun Modifier.liquidSpan(span:LiquidSpan,vertical:Boolean,slots:Int):Modifier=layout{measurable,constraints->
    val extent=(if(vertical) constraints.maxHeight else constraints.maxWidth).toFloat()
    val slot=extent/slots
    val start=(span.lead.value*slot).coerceIn(0f,extent)
    val end=(span.tail.value*slot).coerceIn(start,extent)
    val length=(end-start).toInt().coerceAtLeast(0)
    val placeable=measurable.measure(if(vertical) Constraints.fixed(constraints.maxWidth,length) else Constraints.fixed(length,constraints.maxHeight))
    layout(constraints.maxWidth,constraints.maxHeight){ if(vertical) placeable.place(0,start.toInt()) else placeable.place(start.toInt(),0) }
}

/** For rich or scrollable rows whose variable content cannot share a moving indicator. */
@Composable internal fun Modifier.aksaraGlobalSelectionRow(selected:Boolean,enabled:Boolean=true,onClick:()->Unit):Modifier =
    (if(selected)aksaraGlassLift(RoundedCornerShape(14.dp)) else clip(RoundedCornerShape(14.dp))).aksaraMotionClick(enabled=enabled,selected=selected,onClick=onClick)

private val switchWords=setOf(setOf("On","Off"),setOf("Hidup","Mati"))

/**
 * One setting and its choice, always in sight. Two words that mean on and off are a switch; any other short choice is a
 * row of segments under the name. Nothing has to be opened first.
 */
@Composable
internal fun AksaraCompactSelector(label:String,labels:List<String>,selected:String,enabled:Boolean=true,icon:String?=null,note:String?=null,onSelect:(String)->Unit){
    require(labels.isNotEmpty())
    if(labels.toSet() in switchWords){
        val on=labels.first{it=="On"||it=="Hidup"}
        AksaraSettingsSwitch(label,selected==on,{onSelect(if(it)on else labels.first{word->word!=on})},enabled,icon,note)
        return
    }
    Column(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
        AksaraSettingsLine(label,icon,note)
        AksaraGlobalSelector(labels,selected,enabled=enabled,onSelect=onSelect)
    }
}

/** The whole row is the target; the track is brighter glass when it is on. */
@Composable
internal fun AksaraSettingsSwitch(label:String,checked:Boolean,onChange:(Boolean)->Unit,enabled:Boolean=true,icon:String?=null,note:String?=null){
    AksaraSettingsLine(label,icon,note,Modifier.aksaraBouncyClick(enabled=enabled){onChange(!checked)}
        .semantics(mergeDescendants=true){role=Role.Switch;toggleableState=ToggleableState(checked)},enabled){AksaraSwitchMark(checked,enabled)}
}

@Composable internal fun AksaraSwitchMark(checked:Boolean,enabled:Boolean=true){
    val at by animateFloatAsState(if(checked)1f else 0f,if(aksaraMotionAllowed())spring(dampingRatio=.72f,stiffness=520f) else snap(),label="switch")
    val pill=RoundedCornerShape(50)
    val glass=AksaraThemeState.isDefault
    Box(Modifier.graphicsLayer{alpha=if(enabled)1f else .5f}.size(width=48.dp,height=29.dp)
        .then(if(checked)Modifier.aksaraGlassLift(pill,1.7f) else Modifier.clip(pill).background(AksaraUnifiedGlass.primary.copy(alpha=.10f)).then(if(glass)Modifier.aksaraGlassRim(pill,1.4f) else Modifier))){
        val thumb=Modifier.offset{IntOffset((3.dp+19.dp*at).roundToPx(),3.dp.roundToPx())}.size(23.dp)
        if(glass) AksaraSelectionLens(thumb,999.dp,Color.Transparent,1.65f)
        else {
            val thumbInk=AksaraUnifiedGlass.primary
            Box(thumb.clip(CircleShape).drawBehind{drawRect(thumbInk.copy(alpha=.45f+.55f*at.coerceIn(0f,1f)))})
        }
    }
}

/** A name with its icon before it, its state or explanation under it, and a control at the end. */
@Composable internal fun AksaraSettingsLine(label:String,icon:String?,note:String?,modifier:Modifier=Modifier,enabled:Boolean=true,color:Color=AksaraUnifiedGlass.primary,trailing:(@Composable ()->Unit)?=null){
    // Faded as one picture with its shadow; faded ink over its own shadow would only turn to a dull grey.
    val resting=if(enabled)Modifier else Modifier.graphicsLayer{alpha=.6f;compositingStrategy=androidx.compose.ui.graphics.CompositingStrategy.Offscreen}
    Row(modifier.fillMaxWidth().heightIn(min=50.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        if(icon!=null)Box(Modifier.size(22.dp),contentAlignment=Alignment.Center){AksaraIcon(icon,Modifier.size(21.dp).then(resting),color,navigationInk=true)}
        Column(Modifier.weight(1f)){
            AksaraText(label,resting,size=15f,line=20f,weight=550,color=color)
            if(!note.isNullOrBlank())AksaraText(note,size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
        }
        trailing?.invoke()
    }
}

/** A choice between options: the chosen one carries a bright round mark instead of a word. */
@Composable internal fun AksaraChoiceMark(chosen:Boolean){
    Box(Modifier.size(24.dp).then(if(chosen)Modifier.aksaraGlassLift(CircleShape,1.7f) else Modifier.clip(CircleShape).background(AksaraUnifiedGlass.primary.copy(alpha=.10f)).then(if(AksaraThemeState.isDefault)Modifier.aksaraGlassRim(CircleShape,1.2f) else Modifier)),
        contentAlignment=Alignment.Center){if(chosen)AksaraIcon("confirm",Modifier.size(15.dp),AksaraUnifiedGlass.primary)}
}
@Composable internal fun AksaraSettingsChoice(label:String,icon:String?,chosen:Boolean,enabled:Boolean=true,note:String?=null,onClick:()->Unit){
    AksaraSettingsLine(label,icon,note,Modifier.aksaraBouncyClick(enabled=enabled,onClick=onClick).semantics(mergeDescendants=true){role=Role.RadioButton;this.selected=chosen},enabled||chosen){AksaraChoiceMark(chosen)}
}

/** The quiet name of a group of settings, on the scene itself. */
@Composable internal fun AksaraGroupLabel(text:String)=
    AksaraText(text,Modifier.padding(start=16.dp,top=6.dp),size=13f,line=18f,weight=600,color=AksaraUnifiedGlass.primary)

@Composable
internal fun AksaraCompactControl(text:String,enabled:Boolean=true,onClick:()->Unit){
    AksaraGlassSurface(Modifier.widthIn(min=88.dp,max=156.dp).height(AksaraGlassTokens.controlHeight)
        .aksaraBouncyClick(enabled=enabled,onClick=onClick),
        radius=20.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        AksaraText(text,Modifier.align(Alignment.Center).padding(horizontal=8.dp),
            size=12f,line=14f,weight=600,maxLines=2,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
