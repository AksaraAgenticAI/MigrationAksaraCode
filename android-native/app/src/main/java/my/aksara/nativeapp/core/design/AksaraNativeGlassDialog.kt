package my.aksara.nativeapp.core.design

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.chrisbanes.haze.HazeState

/** App-owned dialogs are registered in the workspace, not in a separate Android window.
 * Keep every registered entry composed so nested dialogs do not dispose their parent.
 * Only the top entry draws and accepts input; all glass samples the same wallpaper.
 */
internal class AksaraModalRegistry {
    internal class Entry(
        val content:State<@Composable ()->Unit>,
        val dismiss:State<()->Unit>,
        val properties:State<DialogProperties>,
        val locals:State<CompositionLocalContext>
    )
    internal val entries=mutableStateListOf<Entry>()
    val active:Boolean get()=entries.isNotEmpty()
    /** A capture surface that owns the whole display is on top, so nothing may be drawn over it. */
    val edgeToEdge:Boolean get()=entries.lastOrNull()?.properties?.value?.let{!it.decorFitsSystemWindows}==true
}

internal val LocalAksaraModalRegistry=staticCompositionLocalOf<AksaraModalRegistry?>{null}

@Composable internal fun AksaraRegisteredModalHost(registry:AksaraModalRegistry,backdrop:HazeState,progress:Float){
    // An opaque full-display surface hides the wallpaper; blurring it behind the camera only costs frames.
    if(!registry.edgeToEdge)AksaraModalFocusLayer(backdrop,progress,Modifier.fillMaxSize())
    val top=registry.entries.lastOrNull()
    registry.entries.toList().forEach{entry->
        key(entry){
            val front=entry===top
            val properties=entry.properties.value
            // DialogProperties already names the window behaviour: false means the content lays out its own insets.
            val insets=if(properties.decorFitsSystemWindows)Modifier.imePadding().safeDrawingPadding() else Modifier
            val focusRequester=remember{FocusRequester()}
            LaunchedEffect(front){if(front)focusRequester.requestFocus()}
            BackHandler(enabled=front){if(properties.dismissOnBackPress)entry.dismiss.value()}
            Box(Modifier.fillMaxSize().aksaraModalForeground(!front)
                .then(if(front)Modifier else Modifier.clearAndSetSemantics{})){
                if(front)Box(Modifier.fillMaxSize().clickable(interactionSource=null,indication=null){
                    if(properties.dismissOnClickOutside)entry.dismiss.value()
                })
                BoxWithConstraints(Modifier.fillMaxSize().then(insets),contentAlignment=Alignment.Center){
                    val width=if(properties.usePlatformDefaultWidth)Modifier.padding(horizontal=21.dp).widthIn(max=600.dp).fillMaxWidth() else Modifier.fillMaxSize()
                    CompositionLocalProvider(entry.locals.value){
                        CompositionLocalProvider(LocalBackdrop provides backdrop,LocalAksaraModalRegistry provides registry,LocalContentColor provides AksaraUnifiedGlass.primary){
                            Box(width.heightIn(max=maxHeight).aksaraModalEntrance().focusRequester(focusRequester).focusable(enabled=front).pointerInput(Unit){
                                awaitPointerEventScope{while(true)awaitPointerEvent()}
                            }){entry.content.value()}
                        }
                    }
                }
            }
        }
    }
}

/** Fallback only for isolated Compose hosts (for example component tests).
 * Never blur a whole foreign window: no wallpaper-only optical source exists there.
 */
@Composable private fun AksaraIsolatedWindowFocus(){
    val window=(LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect{
        window?.let{w->
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(.18f)
            if(Build.VERSION.SDK_INT>=31){
                w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val attributes=w.attributes
                attributes.blurBehindRadius=0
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
    val registry=LocalAksaraModalRegistry.current
    // A soft pop on open and a muted tap on close; Sound Effect OFF, silent mode and active capture mute both.
    val soundContext=androidx.compose.ui.platform.LocalContext.current
    // A full-display capture surface is a destination, not a dialog, and stays silent.
    if(properties.decorFitsSystemWindows)DisposableEffect(Unit){
        AksaraFeedback.play(soundContext,AksaraSound.DIALOG_OPEN)
        onDispose{AksaraFeedback.play(soundContext,AksaraSound.DIALOG_CLOSE)}
    }
    if(registry!=null){
        val latestContent=rememberUpdatedState(content)
        val latestDismiss=rememberUpdatedState(onDismissRequest)
        val latestProperties=rememberUpdatedState(properties)
        val latestLocals=rememberUpdatedState(currentCompositionLocalContext)
        val entry=remember(registry){AksaraModalRegistry.Entry(latestContent,latestDismiss,latestProperties,latestLocals)}
        DisposableEffect(registry,entry){
            registry.entries.add(entry)
            onDispose{registry.entries.remove(entry)}
        }
    }else{
        Dialog(onDismissRequest=onDismissRequest,properties=properties){
            AksaraIsolatedWindowFocus()
            val backdrop=remember{HazeState()}
            CompositionLocalProvider(LocalBackdrop provides backdrop,LocalContentColor provides AksaraUnifiedGlass.primary){
                Box(Modifier.aksaraModalEntrance()){content()}
            }
        }
    }
}

/** Preserve existing approval/preview callbacks while using the common glass shell. */
@Composable internal fun AksaraGlassAlertDialog(
    onDismissRequest:()->Unit,
    title:@Composable ()->Unit,
    text:@Composable ()->Unit,
    confirmButton:@Composable ()->Unit,
    dismissButton:(@Composable ()->Unit)?=null
){
    AksaraNativeGlassDialog(onDismissRequest=onDismissRequest){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                title()
                Box(Modifier.weight(1f,fill=false)){text()}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}
