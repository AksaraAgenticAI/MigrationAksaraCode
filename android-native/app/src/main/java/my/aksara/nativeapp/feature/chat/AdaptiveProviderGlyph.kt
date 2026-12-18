package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import my.aksara.nativeapp.core.design.*
import kotlin.math.sin

/** A previous answer is not a live routing event. Retired providers are excluded. */
internal fun selectedProviderGlyph(id:String,lastProvider:String,busy:Boolean):Boolean =
    !busy && id in ProviderConnectionStatus.expected && ProviderIdentity.normalize(lastProvider)==id

@Composable
internal fun AdaptiveProviderGlyph(id: String, status: String, refreshing: Boolean,
    lastProvider: String, busy: Boolean, modifier: Modifier) {
    val selected = selectedProviderGlyph(id,lastProvider,busy)
    // A probe is a neutral checking state, not a successful inference.
    val phase = iconPhase(refreshing, 600)
    val breathing = iconPhase(status.equals("online",true) && !refreshing, 1800)
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            if(refreshing || selected || status.equals("online",true)) {
                val p = phase.value
                val color = if(refreshing) AksaraUnifiedGlass.primary else aiModelStatusInk(status)
                drawCircle(color.copy(alpha=if(refreshing) .10f+.22f*(1f-p) else if(selected) .21f else .06f+.05f*(.5f+.5f*sin(breathing.value*2*Math.PI).toFloat())),size.minDimension*.49f)
                if(refreshing) drawArc(color.copy(alpha=.8f),p*360f,105f,false,style=Stroke(width=size.minDimension*.055f))
            }
        }
        ProviderBrandIcon(id,Modifier.align(Alignment.Center).size(ProviderListIconSize),AksaraUnifiedGlass.primary,navigationInk=true)
    }
}
