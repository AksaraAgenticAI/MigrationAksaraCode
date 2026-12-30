package my.aksara.nativeapp.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import java.util.Locale
import kotlin.math.abs

internal fun cryptoChangeMagnitude(change:Double):String=String.format(Locale.US,"%.2f%%",abs(change))
internal fun cryptoSignedChange(change:Double):String = when {
    change>0 -> "+"+cryptoChangeMagnitude(change)
    change<0 -> "−"+cryptoChangeMagnitude(change)
    else -> cryptoChangeMagnitude(change)
}
/** White on a tag of one colour: thin green or red letters are lost over a bright wallpaper. */
@Composable internal fun CryptoChangeText(change:Double,modifier:Modifier=Modifier,size:Float=11f){
    val magnitude=cryptoChangeMagnitude(change)
    val direction=when{change>0->"Up";change<0->"Down";else->"Unchanged"}
    val tag=when{change>0->AksaraSemanticColour.rise;change<0->AksaraSemanticColour.fall;else->null}
    Box(modifier.semantics(mergeDescendants=true){contentDescription="$direction $magnitude"}
        .then(if(tag!=null)Modifier.background(tag,RoundedCornerShape(7.dp)).padding(horizontal=6.dp,vertical=1.dp) else Modifier)) {
        if(tag!=null){
            // Semantic green/red is a known surface, not ordinary wallpaper ink.
            CompositionLocalProvider(LocalAksaraColorCustomization provides false,LocalAksaraSurfaceColor provides tag){
                AksaraText(cryptoSignedChange(change),size=size,weight=650,color=readableAppearanceInk(Color.White,tag),
                    tabularNums=true,textAlign=TextAlign.End,maxLines=1,softWrap=false)
            }
        }else{
            AksaraText(cryptoSignedChange(change),size=size,weight=650,color=AksaraSemanticColour.secondary,
                tabularNums=true,textAlign=TextAlign.End,maxLines=1,softWrap=false)
        }
    }
}
