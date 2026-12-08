package my.aksara.nativeapp.core.design

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.chrisbanes.haze.HazeState
import java.util.function.Consumer

/** Native windows cannot sample another Compose/Haze window. Use platform cross-window blur
 * when available, with a restrained dim fallback when Android disables it. */
@Composable internal fun AksaraNativeWindowFocus() {
    val window=(LocalView.current.parent as? DialogWindowProvider)?.window
    val manager=LocalContext.current.getSystemService(WindowManager::class.java)
    var available by remember(manager){mutableStateOf(false)}
    DisposableEffect(manager){
        if(Build.VERSION.SDK_INT>=31 && manager!=null){
            val listener=Consumer<Boolean>{available=it}
            available=manager.isCrossWindowBlurEnabled
            manager.addCrossWindowBlurEnabledListener(listener)
            onDispose{manager.removeCrossWindowBlurEnabledListener(listener)}
        }else onDispose{}
    }
    val progress by aksaraModalFocusProgress(true)
    val radius=with(LocalDensity.current){(20.dp*progress).roundToPx()}
    SideEffect{
        window?.let{w->
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if(available).04f else .18f)
            if(Build.VERSION.SDK_INT>=31){
                if(available)w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                else w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val attributes=w.attributes
                attributes.blurBehindRadius=if(available)radius else 0
                w.attributes=attributes
            }
        }
    }
}
@Composable internal fun AksaraNativeGlassDialog(
    onDismissRequest:()->Unit,
    properties:DialogProperties=DialogProperties(),
    content:@Composable ()->Unit
){
    Dialog(onDismissRequest=onDismissRequest,properties=properties){
        AksaraNativeWindowFocus()
        val backdrop=remember{HazeState()}
        CompositionLocalProvider(LocalBackdrop provides backdrop,LocalContentColor provides AksaraUnifiedGlass.primary){
            Box(Modifier.aksaraModalEntrance()){content()}
        }
    }
}
