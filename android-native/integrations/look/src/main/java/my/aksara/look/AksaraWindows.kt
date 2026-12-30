/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.Collections
import java.util.WeakHashMap

/** Keeps every window of an integrated app on the theme and wallpaper that are chosen in Aksara. */
open class AksaraWindows : Application.ActivityLifecycleCallbacks {
    private val following: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())

    fun follow(application: Application, look: () -> AksaraLook) {
        AksaraLook.start(look)
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        // The theme or the wallpaper may have been changed while the app was in the background.
        AksaraLook.refresh()
        AksaraWallpaper.attach(activity)
        if (following.add(activity)) WindowPicture.followMovement(activity.window.decorView)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = AksaraHome.follow(activity)

    override fun onActivityResumed(activity: Activity) {
        // Returning to an existing activity restores its scene owner even if
        // Android did not recreate the window or run onStart again.
        AksaraLook.refresh()
        AksaraWallpaper.attach(activity)
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
