package my.aksara.nativeapp.core.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** The one slider of Aksara: a line and a thumb in the ink of the theme. [tick] marks the ordinary value. */
@Composable internal fun AksaraSlider(value:Float,onValue:(Float)->Unit,description:String,shown:String,tag:String,modifier:Modifier=Modifier,steps:Int=0,tick:Float?=null){
    val latest by rememberUpdatedState(onValue)
    val ink=uiAccent();val rest=AksaraUnifiedGlass.primary.copy(alpha=.22f);val mark=AksaraUnifiedGlass.primary.copy(alpha=.4f)
    fun Float.along(width:Int,inset:Float)=((this-inset)/(width-2*inset).coerceAtLeast(1f)).coerceIn(0f,1f)
    Canvas(modifier.height(44.dp).semantics{
        contentDescription=description;testTag=tag;stateDescription=shown
        progressBarRangeInfo=ProgressBarRangeInfo(value.coerceIn(0f,1f),0f..1f,steps);setProgress{latest(it.coerceIn(0f,1f));true}
    }.pointerInput(Unit){detectTapGestures{latest(it.x.along(size.width,8.dp.toPx()))}}
        .pointerInput(Unit){detectHorizontalDragGestures(onDragStart={latest(it.x.along(size.width,8.dp.toPx()))}){change,_->change.consume();latest(change.position.x.along(size.width,8.dp.toPx()))}}){
        val middle=size.height/2;val inset=8.dp.toPx().coerceAtMost(size.width/2);val end=size.width-inset;val thick=4.dp.toPx()
        val thumb=inset+(end-inset)*value.coerceIn(0f,1f)
        drawLine(rest,Offset(inset,middle),Offset(end,middle),thick,StrokeCap.Round)
        if(tick!=null){val at=inset+(end-inset)*tick;drawLine(mark,Offset(at,middle-6.dp.toPx()),Offset(at,middle+6.dp.toPx()),2.dp.toPx(),StrokeCap.Round)}
        drawLine(ink,Offset(inset,middle),Offset(thumb,middle),thick,StrokeCap.Round)
        drawCircle(ink,inset,Offset(thumb,middle))
    }
}
