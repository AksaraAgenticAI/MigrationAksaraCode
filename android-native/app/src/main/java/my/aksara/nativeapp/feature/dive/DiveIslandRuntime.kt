package my.aksara.nativeapp.feature.dive

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.voice.DiveVoiceService
import java.util.Locale

/**
 * Presentation bridge for the already-owned DiveRuntime session. Runs on the
 * accessibility-service main thread, even when its overlay is hidden.
 */
internal object DiveIslandRuntime {
    val hostVisible = DiveIslandHost.visible
    private var serviceOwner: Context? = null
    private var registeredOwner: Context? = null

    fun connect(context: Context) {
        if (serviceOwner === context) return
        registeredOwner?.let { NativeRuntimeBus.cancellations.unregister(DiveIslandPresentation.LABEL, it) }
        registeredOwner = null
        serviceOwner = context
    }

    fun sync(context: Context, snapshot: DiveRuntime.Snapshot) {
        if (serviceOwner !== context) return
        val phase = snapshot.session.phase.name.lowercase(Locale.ROOT)
        if (NativeRuntimeBus.state.value.latest[DiveIslandPresentation.MODULE]?.status != phase) {
            NativeRuntimeBus.publish(DiveIslandPresentation.MODULE, phase)
        }
        val label = DiveIslandPresentation.LABEL
        if (snapshot.session.isActive && registeredOwner !== context) {
            registeredOwner?.let { NativeRuntimeBus.cancellations.unregister(label, it) }
            registeredOwner = context
            NativeRuntimeBus.cancellations.register(label, context) { stop(context) }
        } else if (!snapshot.session.isActive && registeredOwner === context) {
            NativeRuntimeBus.cancellations.unregister(label, context)
            registeredOwner = null
        }
    }

    fun stop(context: Context) {
        // Stop the single session first (invalidates generation and cancels work).
        DiveRuntime.stop()
        DiveVoiceService.stop(context)
    }

    fun close(context: Context) {
        NativeRuntimeBus.cancellations.unregister(DiveIslandPresentation.LABEL, context)
        if (serviceOwner !== context) return
        serviceOwner = null
        if (registeredOwner === context) registeredOwner = null
        NativeRuntimeBus.publish(DiveIslandPresentation.MODULE, "cancelled")
        DiveVoiceService.stop(context)
    }
}

/** Registered only by the real Aksara workspace, not by its background Activity. */
@Composable
internal fun DiveWorkspaceHost() {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val owner = remember { Any() }
    DisposableEffect(lifecycle, owner) {
        DiveIslandHost.attach(owner, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, _ ->
            DiveIslandHost.update(owner, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            DiveIslandHost.detach(owner)
        }
    }
}
