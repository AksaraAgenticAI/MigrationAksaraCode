package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.style.TextOverflow
import my.aksara.nativeapp.core.design.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** One editor and one action tree for both modes: no remount, lost selection or IME restart.
 * Measure the SAME inline text width for typed, pasted and restored draft changes.
 * Main Chat may explicitly expand on focus/IME/draft state; Cortex retains measured expansion.
 */
@Composable internal fun AdaptiveComposerLayout(
    draft:String,style:TextStyle,animate:Boolean,
    attachment:@Composable ()->Unit,editor:@Composable ()->Unit,actions:@Composable ()->Unit,inlineOnly:Boolean=false,forceExpanded:Boolean?=null
){
    val textMeasurer=rememberTextMeasurer(cacheSize=2)
    // Observe the current editor value in the measure phase, even while IME updates arrive.
    val currentDraft=rememberUpdatedState(draft)
    val currentExpansion=rememberUpdatedState(forceExpanded)
    Layout(
        content={Box{attachment()};Box{editor()};Box{actions()}},
        modifier=Modifier.fillMaxWidth()
            .then(if(animate)Modifier.animateContentSize(spring(dampingRatio=Spring.DampingRatioNoBouncy,stiffness=1400f)) else Modifier)
            .padding(horizontal=8.dp,vertical=4.dp)
    ){measurables,constraints->
        val w=constraints.maxWidth
        val maxH=constraints.maxHeight
        val gap=4.dp.roundToPx()
        val textPadding=6.dp.roundToPx()
        val loose=constraints.copy(minWidth=0,minHeight=0)
        val left=measurables[0].measure(loose)
        val right=measurables[2].measure(loose.copy(maxWidth=(w-left.width-gap).coerceAtLeast(0)))
        val inlineWidth=(w-left.width-right.width-gap*2).coerceAtLeast(0)
        val probeWidth=(inlineWidth-textPadding).coerceAtLeast(1)
        val draft=currentDraft.value
        val expanded=currentExpansion.value ?: (!inlineOnly&&draft.isNotEmpty() && (draft.contains('\n')||draft.length>512||
            textMeasurer.measure(AnnotatedString(draft),style,softWrap=true,maxLines=2,
                constraints=Constraints(maxWidth=probeWidth)).let{it.lineCount>1||it.hasVisualOverflow}))
        val controlsH=maxOf(left.height,right.height)
        val editorW=if(expanded)w else inlineWidth
        val editorH=if(expanded)(maxH-controlsH-gap).coerceAtLeast(0) else maxH
        val measuredHeight=if(expanded && editorH>0) maxOf(if(currentExpansion.value==true)24.dp.roundToPx() else 0,textMeasurer.measure(
            // A bounded probe only determines height; the actual editor retains every character.
            AnnotatedString(draft.take(4096)),style,softWrap=true,
            constraints=Constraints(maxWidth=(editorW-textPadding).coerceAtLeast(1),maxHeight=editorH)
        ).size.height).coerceAtMost(editorH) else 0
        val field=measurables[1].measure(Constraints(minWidth=editorW,maxWidth=editorW,
            minHeight=measuredHeight,maxHeight=editorH))
        val desired=if(expanded)field.height+gap+controlsH else maxOf(controlsH,field.height)
        val h=desired.coerceIn(constraints.minHeight,constraints.maxHeight)
        layout(w,h){
            if(expanded){
                field.placeRelative(0,0)
                left.placeRelative(0,(h-left.height).coerceAtLeast(0))
                right.placeRelative(w-right.width,(h-right.height).coerceAtLeast(0))
            }else{
                left.placeRelative(0,(h-left.height)/2)
                field.placeRelative(left.width+gap,(h-field.height)/2)
                right.placeRelative(w-right.width,(h-right.height)/2)
            }
        }
    }
}

/** Match the established Linux placeholder typography without changing entered text size. */
@Composable internal fun AksaraComposerPlaceholder(text:String,fontSize:Float=11f) {
    val refinedSize=AksaraVisualPolicy.precisionSize(fontSize,protected=LocalAksaraPrecisionProtected.current)
    androidx.compose.animation.Crossfade(targetState=text,animationSpec=androidx.compose.animation.core.tween(if(aksaraMotionAllowed())180 else 0),label="composer-placeholder"){label->
        BasicText(label,style=AksaraTypography.style(refinedSize,AksaraVisualPolicy.precisionLine(fontSize,18f,refinedSize),color=uiTextColor(if(AksaraThemeState.isDefault)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary))
            .copy(fontFamily=FluidityTypography.body,fontWeight=androidx.compose.ui.text.font.FontWeight.Medium),maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
