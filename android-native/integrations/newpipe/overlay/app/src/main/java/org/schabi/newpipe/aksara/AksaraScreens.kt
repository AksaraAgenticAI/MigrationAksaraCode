/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.schabi.newpipe.aksara

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import my.aksara.look.AksaraLook
import my.aksara.look.AksaraWindows
import org.schabi.newpipe.util.ThemeHelper
import java.util.WeakHashMap

/** Keeps every Stream screen on the theme and wallpaper that are chosen in Aksara. */
internal object AksaraScreens : AksaraWindows() {
    private val shown = WeakHashMap<Activity, Any>()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        super.onActivityCreated(activity, savedInstanceState)
        shown[activity] = look(activity)
    }

    /** What decides the theme: glass or not, and Aksara's theme while it is followed. */
    private fun look(activity: Activity) =
        listOf(ThemeHelper.isGlass(activity), AksaraLook.current.theme.takeUnless { AksaraLook.fixed },
            AksaraLook.usesDarkGlassInk, AksaraLook.textInkArgb(), AksaraLook.iconInkArgb(), AksaraLook.current.font)

    override fun onActivityResumed(activity: Activity) {
        super.onActivityResumed(activity)
        val look = look(activity)
        if (shown.put(activity, look) == look) return
        // A changed day or night mode recreates the activity as well; Glass and Dark are both night.
        ThemeHelper.setDayNightMode(activity)
        if (activity is AppCompatActivity) activity.recreate()
    }
}
