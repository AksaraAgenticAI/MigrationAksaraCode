/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.lang.ref.WeakReference

/**
 * The way between Aksara and the apps of its Dashboard. All of them are windows of one task. Going from one to another
 * brings it to the front as it was left and closes nothing, so an app opens the second time as fast as a page.
 */
object AksaraHome {
    private const val MAIN = "my.aksara.nativeapp.MainActivity"
    private const val DESTINATION = "aksara_destination"
    private const val DASHBOARD = "dashboard"

    /** Brought to the front if it is open anywhere in the task, and opened there if it is not. */
    const val KEEP = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP

    /** Same wallpaper on both sides: a short fade, and no window that slides over another. */
    @JvmStatic
    fun fade(context: Context): Bundle? =
        ActivityOptions.makeCustomAnimation(context, R.anim.aksara_fade_in, R.anim.aksara_fade_out).toBundle()

    /** Back to where Aksara was left. */
    @JvmStatic
    fun show(activity: Activity) = open(activity, null)

    /** Aksara with its Dashboard open. */
    @JvmStatic
    fun dashboard(activity: Activity) = open(activity, DASHBOARD)

    private fun open(activity: Activity, destination: String?) {
        val intent = Intent().setClassName(activity.packageName, MAIN).addFlags(KEEP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (destination != null) intent.setAction(Intent.ACTION_VIEW).putExtra(DESTINATION, destination)
        activity.startActivity(intent, fade(activity))
    }

    private var front = WeakReference<Activity>(null)

    /** An app's first screen: there is one of it, and Back from it leads to Aksara. */
    internal fun follow(activity: Activity) {
        if (activity !is ComponentActivity || activity.javaClass.name !in FRONT) return
        // A link from outside can open a second one, which takes the place of the first.
        front.get()?.takeIf { it !== activity && !it.isFinishing && !it.isDestroyed && it.javaClass == activity.javaClass }?.finish()
        front = WeakReference(activity)
        // The first callback is asked last, after everything the app itself closes with Back.
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = show(activity)
        })
    }

    private val FRONT = setOf(
        "com.mochyy.mochymusic.MainActivity", "org.schabi.newpipe.MainActivity", "app.concat.editor.MainActivity",
        "dev.warden.MainActivity", "acr.browser.lightning.DefaultBrowserActivity",
    )
}
