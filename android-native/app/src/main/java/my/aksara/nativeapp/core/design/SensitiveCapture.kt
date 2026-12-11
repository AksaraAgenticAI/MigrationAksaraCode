package my.aksara.nativeapp.core.design

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.MainActivity

/** Reference counted at the Activity; leaving one secret field cannot unprotect another. */
@Composable internal fun ProtectSensitiveCapture(protected:Boolean){
    val activity=LocalContext.current as? MainActivity
    val owner=remember{Any()}
    DisposableEffect(activity,owner,protected){
        if(protected)activity?.protectSensitiveCapture(owner,true)
        onDispose{if(protected)activity?.protectSensitiveCapture(owner,false)}
    }
}
