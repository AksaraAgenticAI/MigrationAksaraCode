package my.aksara.nativeapp.feature.today

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** Dedicated tutorial-only vector glyphs, independent of the global icon registry. */
internal object TutorialGlyphs {
    val paths = mapOf(
        "start" to "3,17 3,6 9,3 12,6 15,3 21,6 21,17 12,21 3,17|12,6 12,21|6,9 9,8|15,8 18,9",
        "chat" to "3,5 17,5 21,9 21,15 15,15 10,21 10,15 3,15 3,5|6,9 9,9|12,9 15,9|6,12 16,12",
        "adaptive" to "12,2 16,7 12,12 8,7 12,2|12,12 20,9 22,14 17,19 12,12|12,12 7,19 2,14 4,9 12,12|7,19 12,22 17,19",
        "thinking" to "3,12 7,4 12,7 17,4 21,12 17,20 12,17 7,20 3,12|7,4 7,20|17,4 17,20|7,12 17,12",
        "voice" to "2,12 5,12 7,6 10,18 13,3 16,21 19,9 21,12 23,12",
        "autonomous" to "12,3 21,8 21,16 12,21 3,16 3,8 12,3|3,8 12,13 21,8|12,13 12,21|9,5 15,5",
        "agentic" to "3,7 8,3 12,7 16,3 21,7 17,12 21,17 16,21 12,17 8,21 3,17 7,12 3,7|9,12 15,12|12,9 12,15",
        "workspace" to "3,6 10,6 12,9 21,9 21,20 3,20 3,6|6,3 17,3 20,6|7,13 17,13|7,16 14,16",
        "background" to "4,5 20,5 20,19 4,19 4,5|7,15 10,10 13,15 16,8 18,12|9,2 15,2|9,22 15,22",
        "studio" to "3,20 3,4 21,4 21,20 3,20|5,17 10,10 14,15 17,12 20,17|16,7 19,7 19,10",
        "audio" to "4,8 8,8 13,4 13,20 8,16 4,16 4,8|16,8 19,12 16,16|19,5 23,12 19,19",
        "media" to "3,4 21,4 21,20 3,20 3,4|8,8 8,16 16,12 8,8|3,7 6,7|18,7 21,7|3,17 6,17|18,17 21,17",
        "linux" to "3,4 21,4 21,20 3,20 3,4|6,8 10,12 6,16|12,16 18,16|7,2 17,2",
        "research" to "4,4 15,4 19,8 19,12|4,4 4,21 15,21|7,8 13,8|7,12 11,12|13,14 17,12 21,16 17,20 13,16 13,14|20,19 23,22",
        "data" to "3,4 21,4 21,20 3,20 3,4|3,9 21,9|3,14 21,14|9,4 9,20|15,4 15,20",
        "intelligence" to "12,2 21,12 12,22 3,12 12,2|12,6 18,12 12,18 6,12 12,6|12,10 14,12 12,14 10,12 12,10",
        "privacy" to "12,2 21,6 19,16 12,22 5,16 3,6 12,2|8,12 16,12 16,17 8,17 8,12|10,12 10,9 14,9 14,12",
        "diagnostics" to "3,3 9,3|3,3 3,9|15,3 21,3 21,9|3,15 3,21 9,21|15,21 21,21 21,15|4,12 8,12 10,7 13,17 16,12 20,12",
        "today" to "3,5 21,5 21,21 3,21 3,5|7,2 7,8|17,2 17,8|3,10 21,10|7,14 10,14|14,14 17,14|7,17 10,17",
        "literary" to "3,4 9,6 12,10 15,6 21,4 21,17 15,19 12,22 9,19 3,17 3,4|12,10 12,22|6,9 9,11|15,11 18,9",
        "builder" to "3,3 9,3 9,9 3,9 3,3|15,3 21,3 21,9 15,9 15,3|3,15 9,15 9,21 3,21 3,15|15,18 21,18|18,15 18,21",
        "readiness" to "3,17 3,8 8,3 16,3 21,8 21,17 16,21 8,21 3,17|7,12 10,15 17,8",
        "fix" to "3,6 7,3 11,7 8,10 14,16 17,13 21,17 17,21 13,21 3,11 3,6",
        "tests" to "6,3 18,3 18,21 6,21 6,3|9,8 11,10 15,6|9,14 11,16 15,12|9,19 15,19",
        "changes" to "4,20 4,4 15,4 20,9 20,20 4,20|15,4 15,9 20,9|8,13 16,13|8,16 13,16|2,2 7,2"
    )
}
@Composable internal fun TutorialIcon(id:String,modifier:Modifier,color:Color){
    val points=remember(id){
        (TutorialGlyphs.paths[id] ?: TutorialGlyphs.paths.getValue("start")).split("|").map { segment ->
            segment.split(" ").map { point -> point.substringBefore(",").toFloat() to point.substringAfter(",").toFloat() }
        }
    }
    Canvas(modifier){
        val unit=minOf(size.width,size.height)/24f
        val dx=(size.width-24f*unit)/2f
        val dy=(size.height-24f*unit)/2f
        points.forEach { segment ->
            val path=Path()
            segment.forEachIndexed { index,(x,y) ->
                if(index==0)path.moveTo(dx+x*unit,dy+y*unit) else path.lineTo(dx+x*unit,dy+y*unit)
            }
            drawPath(path,color,style=Stroke(width=1.55f*unit,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
