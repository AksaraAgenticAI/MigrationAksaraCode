package my.aksara.nativeapp.core.apps

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import my.aksara.nativeapp.feature.chat.forgetLiveArtwork
import my.aksara.nativeapp.feature.library.GutenbergCovers
import my.aksara.nativeapp.feature.voice.BergamotRuntime
import my.aksara.nativeapp.feature.voice.BundledSpeech

/**
 * Lets go of what can be read again once Aksara is out of sight and Android looks for memory, so that Android has less
 * reason to close it. What a screen still shows is held by that screen and stays. Memory search is not touched.
 */
internal object HiddenMemory {
    /** Leaving the screen alone is not enough: a person who looks at a message comes straight back. */
    fun frees(level: Int) = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

    fun follow(application: Application) = application.registerComponentCallbacks(object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) { if (frees(level)) release() }
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        @Deprecated("Deprecated in Java") override fun onLowMemory() = Unit
    })
    private fun release() {
        forgetLiveArtwork(); GutenbergCovers.forget()
        BundledSpeech.releaseWarm(); BergamotRuntime.releaseWarm()
    }
}
