package my.aksara.nativeapp.feature.dive

/** Fail closed when a control can contain typed input, including custom EditText subclasses. */
internal object DiveObservationPolicy {
    fun privateField(password: Boolean, editable: Boolean, className: String?): Boolean =
        password || editable || className?.contains("EditText", ignoreCase = true) == true

    fun allowedPackage(name: String, ownPackage: String): Boolean =
        name.isNotBlank() && name != ownPackage && name != "com.android.systemui" &&
            !name.endsWith(".permissioncontroller")
}
