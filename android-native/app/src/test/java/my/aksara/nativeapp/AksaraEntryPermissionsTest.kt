package my.aksara.nativeapp

import android.Manifest
import org.junit.Assert.*
import org.junit.Test

class AksaraEntryPermissionsTest {
    @Test fun modernAndroidRequiresAllSixRuntimeGroups(){
        val all=AksaraEntryPermissions.requirements(35)
        assertEquals(6,all.size)
        assertEquals(setOf(Manifest.permission.POST_NOTIFICATIONS,Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.READ_CALENDAR,Manifest.permission.RECORD_AUDIO,
            Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.CAMERA),AksaraEntryPermissions.missing(35){false}.toSet())
        assertFalse(Manifest.permission.CAMERA in AksaraEntryPermissions.missingRequired(35){false})
        val granted=setOf(Manifest.permission.POST_NOTIFICATIONS,Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CALENDAR,Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.CAMERA)
        assertTrue(AksaraEntryPermissions.missing(35){it in granted}.isEmpty())
        assertEquals(listOf(Manifest.permission.READ_CALENDAR),AksaraEntryPermissions.missing(35){it in granted&&it!=Manifest.permission.READ_CALENDAR})
    }
    @Test fun cameraPermissionIsRequestedButDoesNotGateCoreEntry(){
        val required=setOf(Manifest.permission.POST_NOTIFICATIONS,Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CALENDAR,Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT)
        assertTrue(AksaraEntryPermissions.missingRequired(35){it in required}.isEmpty())
        assertEquals(listOf(Manifest.permission.CAMERA),AksaraEntryPermissions.nextGroup(35,required){it in required})
    }
    @Test fun requestsGroupsSequentiallyAndDoesNotLoopDeniedPermissions(){
        val attempted=linkedSetOf<String>()
        val granted=setOf(Manifest.permission.RECORD_AUDIO)
        val expected=listOf(
            listOf(Manifest.permission.POST_NOTIFICATIONS),
            listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION),
            listOf(Manifest.permission.READ_CALENDAR),
            listOf(Manifest.permission.BLUETOOTH_CONNECT),
            listOf(Manifest.permission.CAMERA)
        )
        expected.forEach{group->
            val next=AksaraEntryPermissions.nextGroup(35,attempted){it in granted}
            assertEquals(group,next)
            attempted.addAll(next)
        }
        assertTrue(AksaraEntryPermissions.nextGroup(35,attempted){it in granted}.isEmpty())
        assertFalse(AksaraEntryPermissions.missing(35){it in granted}.isEmpty())
        attempted.clear()
        assertEquals(expected.first(),AksaraEntryPermissions.nextGroup(35,attempted){it in granted})
    }
    @Test fun denialDetectionAllowsApproximateLocation(){
        val location=listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION)
        assertFalse(AksaraEntryPermissions.deniedGroup(35,location){it==Manifest.permission.ACCESS_COARSE_LOCATION})
        assertFalse(AksaraEntryPermissions.deniedGroup(35,location){it==Manifest.permission.ACCESS_FINE_LOCATION})
        assertTrue(AksaraEntryPermissions.deniedGroup(35,location){false})
        assertTrue(AksaraEntryPermissions.deniedGroup(35,listOf(Manifest.permission.READ_CALENDAR)){false})
        assertFalse(AksaraEntryPermissions.deniedGroup(35,listOf(Manifest.permission.READ_CALENDAR)){it==Manifest.permission.READ_CALENDAR})
        assertFalse(AksaraEntryPermissions.deniedGroup(30,listOf(Manifest.permission.POST_NOTIFICATIONS)){false})
    }
    @Test fun legacyKaliTargetDoesNotRequestModernRuntimeGroups(){
        val missing=AksaraEntryPermissions.missing(35,28){false}
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in missing)
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in missing)
        assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION),
            AksaraEntryPermissions.nextGroup(35,emptySet(),28){false})
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in AksaraEntryPermissions.missing(35,35){false})
        assertTrue(Manifest.permission.BLUETOOTH_CONNECT in AksaraEntryPermissions.missing(35,31){false})
    }
    @Test fun olderAndroidDoesNotRequestUnsupportedPermissions(){
        val missing=AksaraEntryPermissions.missing(30){false}
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in missing)
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in missing)
        assertTrue(Manifest.permission.READ_CALENDAR in missing)
        assertTrue(Manifest.permission.RECORD_AUDIO in missing)
    }
}
