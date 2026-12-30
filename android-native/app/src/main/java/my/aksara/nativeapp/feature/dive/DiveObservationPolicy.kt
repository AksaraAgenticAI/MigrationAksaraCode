package my.aksara.nativeapp.feature.dive

/** Fail closed when a control can contain typed input, including custom EditText subclasses. */
internal object DiveObservationPolicy {
    // Adapted from OpenRing SensitiveFilter.kt (MIT, b61094ab9e427d14913e61cea194fe9f4cee43cb).
    // Add Malay labels and drop the entire node subtree instead of redacting text alone.
    private val sensitiveLabels = listOf(
        "password", "kata laluan", "密碼", "助記詞", "mnemonic", "private key",
        "kunci peribadi", "私鑰", "secret",
    )

    fun privateField(password: Boolean, editable: Boolean, className: String?): Boolean =
        password || editable || className?.contains("EditText", ignoreCase = true) == true ||
            className?.contains("Password", ignoreCase = true) == true

    fun sensitiveLabel(description: String?): Boolean {
        val label = description?.lowercase().orEmpty()
        return sensitiveLabels.any { label.contains(it) }
    }

    fun allowedPackage(name: String, ownPackage: String): Boolean =
        name.isNotBlank() && name != ownPackage && name != "com.android.systemui" &&
            !name.endsWith(".permissioncontroller")
}
