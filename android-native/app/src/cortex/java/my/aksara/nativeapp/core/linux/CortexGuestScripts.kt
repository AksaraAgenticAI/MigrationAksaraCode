package my.aksara.nativeapp.core.linux

import android.content.Context

/**
 * Guest-side Python programs run inside the Ubuntu workspace by [CortexNativeAgentEngine]. They live
 * as reviewable asset files (the python files under assets/cortex-foundation/guest) instead of string literals embedded
 * in Kotlin, so they can be linted, diffed and audited like any other script. Each is passed to
 * `python3 -I -c` exactly as the former inline literal was.
 */
internal object CortexGuestScripts {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun load(context: Context, name: String): String {
        require(name.matches(Regex("[a-z][a-z-]{2,40}"))) { "Unknown guest script." }
        return cache.getOrPut(name) {
            context.applicationContext.assets.open("cortex-foundation/guest/$name.py").bufferedReader().use { it.readText() }
        }
    }
}
