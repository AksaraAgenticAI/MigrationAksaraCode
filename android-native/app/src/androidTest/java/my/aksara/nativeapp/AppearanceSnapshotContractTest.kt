package my.aksara.nativeapp

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import my.aksara.look.AksaraLook
import my.aksara.nativeapp.core.design.AksaraAppearanceController
import my.aksara.nativeapp.core.design.integratedLook
import org.junit.Assert.*
import org.junit.Test

/** Real same-process provider IPC contract and a freshly created integrated appearance snapshot. */
class AppearanceSnapshotContractTest {
    @Test fun ownerSnapshotPropagatesIndependentInkAndResetsAcrossReinitialization() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val prefs=context.getSharedPreferences("aksara_appearance_v1",Context.MODE_PRIVATE)
        val previous=prefs.all
        val provider=Uri.parse("content://${context.packageName}.appearance")
        try {
            // Missing theme (fresh install) and reset must both select Dark; existing explicit selections survive.
            assertTrue(prefs.edit().remove("theme").commit())
            assertEquals("dark",context.contentResolver.call(provider,"snapshot",null,null)?.getString("theme"))
            val appearance=AksaraAppearanceController(context)
            assertEquals("dark",appearance.state.theme)
            appearance.reset()
            AksaraLook.start{integratedLook(context)}
            assertEquals(AksaraLook.Theme.DARK,AksaraLook.current.theme)
            assertEquals(Color.White,AksaraLook.textInk)
            assertEquals(Color.White,AksaraLook.iconInk)
            appearance.theme("default")
            assertTrue(AksaraLook.refresh())
            assertEquals(AksaraLook.Theme.GLASS,AksaraLook.current.theme)
            assertEquals(Color.Black,AksaraLook.textInk)
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(R.font.inter_variable,AksaraLook.current.font)
            assertEquals(AksaraLook.current.font,AksaraLook.current.headingFont)
            assertTrue(appearance.colors("EA8895","79B9EF",customIconInk=true,customFontInk=true))
            assertTrue(AksaraLook.refresh())
            assertEquals(Color(0xFFEA8895),AksaraLook.iconInk)
            assertEquals(Color(0xFF79B9EF),AksaraLook.textInk)
            val snapshot=checkNotNull(context.contentResolver.call(provider,"snapshot",null,null))
            assertEquals(AksaraLook.iconInkArgb(),snapshot.getInt("iconArgb"))
            assertEquals(AksaraLook.textInkArgb(),snapshot.getInt("textArgb"))
            assertTrue(snapshot.getBoolean("customIconInk"))
            assertTrue(snapshot.getBoolean("customFontInk"))
            // Change only icon while the reader is warm; the font must not change.
            assertTrue(appearance.colors("000000","79B9EF",customIconInk=true,customFontInk=true))
            assertTrue(AksaraLook.refresh())
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(Color(0xFF79B9EF),AksaraLook.textInk)
            // Fresh controller and fresh look source emulate process reinitialization without a live Activity.
            val fresh=AksaraAppearanceController(context)
            AksaraLook.start{integratedLook(context)}
            assertEquals(Color.Black,AksaraLook.iconInk)
            assertEquals(Color(0xFF79B9EF),AksaraLook.textInk)
            fresh.reset()
            assertTrue(AksaraLook.refresh())
            assertEquals("dark",fresh.state.theme)
            assertEquals(AksaraLook.Theme.DARK,AksaraLook.current.theme)
            assertEquals(Color.White,AksaraLook.textInk)
            assertEquals(Color.White,AksaraLook.iconInk)
        } finally {
            val edit=prefs.edit().clear()
            previous.forEach{(k,v)->when(v){
                is String->edit.putString(k,v);is Boolean->edit.putBoolean(k,v);is Int->edit.putInt(k,v)
                is Long->edit.putLong(k,v);is Float->edit.putFloat(k,v)
                is Set<*>->edit.putStringSet(k,v.filterIsInstance<String>().toSet())
                else->Unit
            }}
            edit.commit()
            AksaraAppearanceController(context)
            AksaraLook.start{integratedLook(context)}
        }
    }
}
