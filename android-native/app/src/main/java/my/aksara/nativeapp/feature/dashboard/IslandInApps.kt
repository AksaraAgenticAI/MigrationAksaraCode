package my.aksara.nativeapp.feature.dashboard

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch
import my.aksara.look.AksaraHome
import my.aksara.look.AksaraLook
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.design.LocalUiLanguage
import my.aksara.nativeapp.core.design.LocalWindowGlass
import my.aksara.nativeapp.feature.chat.LocalWorkspaceIslandOpen
import my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity

/** Room above the title: the app is told that the status bar is this much taller, or is moved down if nobody asks. */
internal fun roomAbove(behindStatusBar: Int, statusBarShown: Boolean, wanted: Int): RoomAbove = when {
    wanted <= 0 || !statusBarShown -> RoomAbove(0, 0)
    behindStatusBar > 0 -> RoomAbove(wanted, 0)
    // A page that is not drawn behind the status bar never hears of it.
    else -> RoomAbove(0, wanted)
}
internal data class RoomAbove(val inset: Int, val padding: Int)

/**
 * Aksara's own Dynamic Island at the top of an integrated app, above its title. It shows what goes on elsewhere, such as
 * the song in Mochy or an answer Aksara is still writing. The island itself and its buttons are those of Aksara. It is
 * made only when there is something to show, and it reads only while the app is in front.
 */
internal class IslandInApps(private val aksara: Context, private val module: String) : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity !is ComponentActivity || !wholeScreen(activity)) return
        val island = AppIsland(activity, aksara, module)
        activity.lifecycleScope.launch { activity.repeatOnLifecycle(Lifecycle.State.RESUMED) { island.follow() } }
    }

    /** Dialogs, share targets and the lock screen of the music player have no title of an app. */
    private fun wholeScreen(activity: Activity): Boolean {
        if (activity.javaClass.simpleName == "LockScreenActivity") return false
        val style = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsFloating, android.R.attr.windowIsTranslucent))
        return try { !style.getBoolean(0, false) && !style.getBoolean(1, false) } finally { style.recycle() }
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

private class AppIsland(private val activity: ComponentActivity, private val aksara: Context, private val module: String) {
    private var entries by mutableStateOf<List<IntegratedEntry>>(emptyList())
    private var language by mutableStateOf("en")
    private var statusBar by mutableIntStateOf(0)
    private var statusBarShown by mutableStateOf(true)
    private var island: ComposeView? = null
    private lateinit var content: ViewGroup
    private var wanted = 0
    private var room = 0
    private var padding = 0
    private var moving: ValueAnimator? = null

    suspend fun follow() {
        followIntegrated(activity.applicationContext, module) { read ->
            if (read.map { it.activity to it.controls?.artwork } != entries.map { it.activity to it.controls?.artwork }) entries = read
            if (island == null && read.isNotEmpty()) attach()
        }
    }

    private fun look() {
        @Suppress("DEPRECATION")
        val prefs = aksara.getSharedPreferences("aksara_appearance_v1", Context.MODE_MULTI_PROCESS)
        language = prefs.getString("language", "en") ?: "en"
        // An app on a theme of its own has no wallpaper to look through: there the island is plain and dark.
        AksaraThemeState.set(when {
            AksaraLook.fixed -> "dark"
            AksaraLook.current.theme == AksaraLook.Theme.LIGHT -> "light"
            AksaraLook.current.theme == AksaraLook.Theme.DARK -> "dark"
            else -> "default"
        })
    }

    private fun attach() {
        val window = activity.window.decorView as? FrameLayout ?: return
        content = window.findViewById(android.R.id.content) ?: return
        look()
        padding = content.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets -> place(insets) }
        // While the keyboard moves, views are handed the insets of the window again.
        ViewCompat.setWindowInsetsAnimationCallback(content, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(insets: WindowInsetsCompat, runningAnimations: MutableList<WindowInsetsAnimationCompat>) = place(insets)
        })
        // Where Android itself keeps the page below the status bar, it uses the insets up and the page never hears of them.
        content.viewTreeObserver.addOnGlobalLayoutListener { measureBar(); pad() }
        island = ComposeView(activity).also {
            it.setViewTreeLifecycleOwner(activity)
            it.setViewTreeViewModelStoreOwner(activity)
            it.setViewTreeSavedStateRegistryOwner(activity)
            it.setViewTreeOnBackPressedDispatcherOwner(activity)
            it.setContent { Island() }
            window.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        measureBar()
    }

    private fun measureBar() {
        val insets = ViewCompat.getRootWindowInsets(activity.window.decorView) ?: return
        val type = WindowInsetsCompat.Type.statusBars()
        statusBarShown = insets.isVisible(type)
        statusBar = maxOf(insets.getInsets(type).top, insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top)
    }

    private fun place(insets: WindowInsetsCompat): WindowInsetsCompat {
        measureBar()
        val type = WindowInsetsCompat.Type.statusBars()
        val above = pad()
        if (above.inset == 0) return insets
        fun taller(bar: Insets) = Insets.of(bar.left, bar.top + above.inset, bar.right, bar.bottom)
        return WindowInsetsCompat.Builder(insets)
            .setInsets(type, taller(insets.getInsets(type)))
            .setInsetsIgnoringVisibility(type, taller(insets.getInsetsIgnoringVisibility(type)))
            .build()
    }

    /** The page moves down by itself when it starts below the status bar; a page behind the bar is told of a taller one. */
    private fun pad(): RoomAbove {
        val at = IntArray(2).also(content::getLocationInWindow)
        val above = roomAbove((statusBar - at[1]).coerceAtLeast(0), statusBarShown, room)
        if (content.paddingTop != padding + above.padding) content.setPadding(content.paddingLeft, padding + above.padding, content.paddingRight, content.paddingBottom)
        return above
    }

    /** The page below makes room as softly as the island appears. */
    private fun makeRoom(height: Int) {
        if (height == wanted) return
        wanted = height
        moving?.cancel()
        moving = ValueAnimator.ofInt(room, height).apply {
            duration = 220
            addUpdateListener { room = it.animatedValue as Int; pad(); ViewCompat.requestApplyInsets(content) }
            start()
        }
    }

    @Composable private fun Island() {
        var open by remember { mutableStateOf(false) }
        var reserve by remember { mutableStateOf(false) }
        var height by remember { mutableIntStateOf(0) }
        val low = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
        // A video that fills the screen, and a phone on its side, keep all of it.
        val shown = if (statusBarShown && !low) entries else emptyList()
        LaunchedEffect(AksaraLook.current, AksaraLook.fixed) { look() }
        LaunchedEffect(shown.isEmpty()) { if (shown.isEmpty()) open = false }
        // The room is that of the small island. Growing covers the page and does not move it.
        LaunchedEffect(reserve, height, open, statusBarShown) { if (!open) makeRoom(if (reserve && statusBarShown) height else 0) }
        CompositionLocalProvider(LocalUiLanguage provides language, LocalWindowGlass provides true, LocalBackdrop provides remember { HazeState() }, LocalWorkspaceIslandOpen provides { open = true }) {
            RegisterControls(shown)
            BackHandler(open) { open = false }
            Box(if (open) Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { open = false } else Modifier.fillMaxWidth()) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = with(LocalDensity.current) { statusBar.toDp() }).onSizeChanged { if (!open) height = it.height }) {
                    WorkspaceLiveActivity(false, extra = shown.map { it.activity }, forceVisible = true, onReserveSpaceChange = { reserve = it },
                        expandedByHost = open, onCollapse = { open = false }, onOpen = { work ->
                            open = false
                            dashboardModule(work.module)?.activity?.let { target ->
                                activity.startActivity(moduleIntent(activity, target), AksaraHome.fade(activity))
                            } ?: AksaraHome.show(activity)
                        })
                }
            }
        }
    }
}
