package my.aksara.nativeapp.core.linux

import androidx.compose.runtime.Composable

@Composable
fun CortexPreviewScreen(onBack: () -> Unit, onDialogVisibilityChange: (Boolean) -> Unit, onEraseLocal:suspend()->Boolean={false}, privacyEnabled:Boolean=false) {
    // Never reached in the baseline: Cortex assets and native code are not packaged.
    AksaraLinuxScreen(onBack, onDialogVisibilityChange)
}

@Composable
internal fun CortexSharedWorkspace(onClose:()->Unit,onAttach:(android.net.Uri)->Unit) {
    // Never reached in baseline; the legacy Explorer remains available.
}
