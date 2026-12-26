package my.aksara.nativeapp.core.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The round arrow back to the newest message, the same in Main Chat and Cortex. Its words are for a screen reader. */
@Composable internal fun JumpToLatest(modifier:Modifier=Modifier,onClick:()->Unit) {
    val label=uiLabel("Jump to latest message","Ke mesej terkini")
    AksaraGlassSurface(modifier.aksaraMotionEntrance("jump-to-latest").size(40.dp).clip(CircleShape).aksaraBouncyClick(onClick=onClick)
        .semantics{contentDescription=label},radius=999.dp,blur=AksaraGlassTokens.capsuleBlur,border=Color.Transparent) {
        Box(Modifier.size(40.dp),contentAlignment=Alignment.Center){
            AksaraIcon("arrow-right",Modifier.size(18.dp).rotate(90f),AksaraUnifiedGlass.primary)
        }
    }
}
