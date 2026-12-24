/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.schabi.newpipe.aksara

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import net.newpipe.app.aksara.StreamLook
import net.newpipe.app.aksara.StreamWallpaper
import net.newpipe.app.aksara.WindowPicture
import org.schabi.newpipe.util.ThemeHelper
import java.util.Collections
import java.util.WeakHashMap

/** Keeps every Stream screen on the theme and wallpaper that are chosen in Aksara. */
internal object AksaraScreens : Application.ActivityLifecycleCallbacks {
    private val shown = WeakHashMap<Activity, Any>()
    private val following: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())

    fun follow(application: Application, look: () -> StreamLook) {
        StreamLook.start(look)
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        shown[activity] = look(activity)
    }

    /** What decides the theme: glass or not, and Aksara's theme while it is followed. */
    private fun look(activity: Activity) =
        ThemeHelper.isGlass(activity) to StreamLook.current.theme.takeUnless { StreamLook.fixed }

    override fun onActivityResumed(activity: Activity) {
        val look = look(activity)
        if (shown.put(activity, look) == look) return
        // A changed day or night mode recreates the activity as well; Glass and Dark are both night.
        ThemeHelper.setDayNightMode(activity)
        if (activity is AppCompatActivity) activity.recreate()
    }

    override fun onActivityStarted(activity: Activity) {
        // The wallpaper may have been changed while Stream was in the background.
        StreamLook.refresh()
        StreamWallpaper.attach(activity)
        if (following.add(activity)) WindowPicture.followMovement(activity.window.decorView)
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
