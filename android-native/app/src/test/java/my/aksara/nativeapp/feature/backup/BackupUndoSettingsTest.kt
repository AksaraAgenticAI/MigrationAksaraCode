package my.aksara.nativeapp.feature.backup

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class BackupUndoSettingsTest {
    /** Implements only the real SharedPreferences boundary used by production;
     * unlike Android's throwing JVM stub, commit actually mutates this map. */
    private class Preferences {
        val values=linkedMapOf<String,Any>()
        var writable=true
        val api:SharedPreferences=Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)){_,method,_->when(method.name){
            "getAll"->values.toMap()
            "edit"->editor()
            else->error("Unexpected preference method ${method.name}")
        }} as SharedPreferences
        private fun editor():SharedPreferences.Editor {
            val edits=linkedMapOf<String,Any?>()
            lateinit var result:SharedPreferences.Editor
            result=Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)){_,method,args->when {
                method.name=="remove"->{edits[args!![0] as String]=null;result}
                method.name.startsWith("put")->{edits[args!![0] as String]=args[1];result}
                method.name=="commit"->{
                    if(writable)edits.forEach{(key,value)->if(value==null)values.remove(key) else values[key]=value}
                    writable
                }
                else->error("Unexpected editor method ${method.name}")
            }} as SharedPreferences.Editor
            return result
        }
    }
    @Test fun rollbackRestoresExactAllowedValuesAndAbsenceWithoutCopyingPrivatePreferences() {
        val stores=BackupSettings.stores.keys.associateWith{Preferences()}
        val appearance=stores.getValue("aksara_appearance_v1")
        appearance.values.putAll(mapOf("theme" to "light","icon" to "79B9EF","custom_icon_ink" to true,
            "accent" to "legacy unrestricted value","haptic_feedback" to setOf("legacy","type")))
        stores.getValue("aksara_local_account_v1").values["display_name"]="A synthetic old name"
        appearance.values["not_backup_data"]="private fixture must never enter undo"
        val before=stores.mapValues{it.value.values.toMap()}
        val snapshot=BackupSettings.undoSnapshot{stores.getValue(it).api}
        assertFalse(String(snapshot).contains("private fixture"))
        appearance.values["not_backup_data"]="independent current value"
        BackupSettings.write(mapOf("aksara_appearance_v1" to mapOf("theme" to "dark","language" to "ms","icon" to "000000"))){stores.getValue(it).api}
        stores.getValue("aksara_local_account_v1").values["display_name"]="new name"
        stores.getValue("aksara_today_prayer_zone").values["manual_zone"]="new zone"
        BackupSettings.undo(snapshot){stores.getValue(it).api}
        for((name,prefs) in stores) {
            val allowed=BackupSettings.stores.getValue(name).keys
            assertEquals(before.getValue(name).filterKeys{it in allowed},prefs.values.filterKeys{it in allowed})
        }
        assertEquals("independent current value",appearance.values["not_backup_data"])
    }
    @Test fun failedPreferenceCommitCanRetryTheSameImmutableUndoSnapshot() {
        val stores=BackupSettings.stores.keys.associateWith{Preferences()}
        val appearance=stores.getValue("aksara_appearance_v1")
        appearance.values["theme"]="light"
        val snapshot=BackupSettings.undoSnapshot{stores.getValue(it).api}
        appearance.values["theme"]="dark";appearance.writable=false
        assertThrows(IOException::class.java){BackupSettings.undo(snapshot){stores.getValue(it).api}}
        assertEquals("dark",appearance.values["theme"])
        appearance.writable=true
        BackupSettings.undo(snapshot){stores.getValue(it).api}
        assertEquals("light",appearance.values["theme"])
    }
}
