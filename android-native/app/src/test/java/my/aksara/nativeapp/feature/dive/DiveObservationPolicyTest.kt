package my.aksara.nativeapp.feature.dive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiveObservationPolicyTest {
    @Test fun typedAndPasswordControlsArePrivateEvenWithAccessibleLabels() {
        assertTrue(DiveObservationPolicy.privateField(true, false, "Button"))
        assertTrue(DiveObservationPolicy.privateField(false, true, "CustomControl"))
        assertTrue(DiveObservationPolicy.privateField(false, false, "Vendor.EditTextView"))
        assertFalse(DiveObservationPolicy.privateField(false, false, "Button"))
    }

    @Test fun ownAndSystemPermissionWindowsAreExcluded() {
        assertFalse(DiveObservationPolicy.allowedPackage("io.renaissance", "io.renaissance"))
        assertFalse(DiveObservationPolicy.allowedPackage("com.android.systemui", "io.renaissance"))
        assertFalse(DiveObservationPolicy.allowedPackage("com.google.android.permissioncontroller", "io.renaissance"))
        assertTrue(DiveObservationPolicy.allowedPackage("org.example.reader", "io.renaissance"))
    }
}
