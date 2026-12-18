package my.aksara.nativeapp

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.core.design.SaraMascotVisibility

/** These visible-Sara cases represent someone who enabled the mascot, not the fresh-install default. */
@Composable
internal fun SaraVisibleTestAppearance(theme: String? = null, content: @Composable () -> Unit) {
    val base = LocalContext.current.applicationContext
    val appearance = remember(base) {
        val fixtureContext = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                base.getSharedPreferences("visual_test_" + name, mode)
        }
        // Only the fixture preferences are changed. No test leaves Sara unhidden in the app profile.
        val prefs = fixtureContext.getSharedPreferences("aksara_appearance_v1", Context.MODE_PRIVATE)
        check(prefs.edit().clear().putString("theme", theme ?: AksaraThemeState.theme)
            .putString("sara_mascot_visibility", SaraMascotVisibility.VISIBLE.persistedValue).commit())
        AksaraAppearanceController(fixtureContext)
    }
    SideEffect { if (theme != null && appearance.state.theme != theme) appearance.theme(theme) }
    CompositionLocalProvider(LocalAksaraAppearance provides appearance, content = content)
}
