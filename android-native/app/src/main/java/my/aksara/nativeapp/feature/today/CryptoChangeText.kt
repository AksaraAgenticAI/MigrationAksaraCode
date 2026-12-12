package my.aksara.nativeapp.feature.today

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import my.aksara.nativeapp.core.design.*
import java.util.Locale
import kotlin.math.abs

internal fun cryptoChangeMagnitude(change:Double):String=String.format(Locale.US,"%.2f%%",abs(change))
internal fun cryptoSignedChange(change:Double):String = when {
    change>0 -> "+"+cryptoChangeMagnitude(change)
    change<0 -> "−"+cryptoChangeMagnitude(change)
    else -> cryptoChangeMagnitude(change)
}
@Composable internal fun CryptoChangeText(change:Double,modifier:Modifier=Modifier,size:Float=11f){
    val magnitude=cryptoChangeMagnitude(change)
    val direction=when{change>0->"Up";change<0->"Down";else->"Unchanged"}
    AksaraText(cryptoSignedChange(change),modifier.semantics{contentDescription="$direction $magnitude"},
        size=size,weight=600,color=when{change>0->AksaraSemanticColour.success;change<0->AksaraSemanticColour.error;else->AksaraSemanticColour.secondary},
        tabularNums=true,textAlign=TextAlign.End)
}
