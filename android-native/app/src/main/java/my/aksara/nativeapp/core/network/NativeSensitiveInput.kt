package my.aksara.nativeapp.core.network

/** Conservative signal for detected sensitive input, not a guarantee of anonymization.
 * Plain public URLs are handled by the separate web/semantic policies. */
internal object NativeSensitiveInput {
    private val sensitivePattern=Regex("""\b(password|kata laluan|api key|token|secret|kesihatan|diagnosis|medical|alamat|peribadi|akaun|bank|credential|nombor telefon|telefon|ubat|gaji|salary|private key|kad pengenalan|nric|passport|pasport|otp|pin number|access key|authorization|bearer|recovery code|seed phrase|frasa pemulihan|kata sandi|kata kunci rahsia|kad kredit|credit card|debit card|social security|ssn|date of birth|tarikh lahir|birth date|home address|alamat rumah|iban|swift code|routing number|nombor akaun|account number|credit card number)\b|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\d{6,}|\b(?:\d[ -]?){13,19}\b""",RegexOption.IGNORE_CASE)
    fun detected(text: String): Boolean = sensitivePattern.containsMatchIn(text)
    private val contactEmail=Regex("""[\w.+-]+@[\w.-]+\.[a-z]{2,}""",RegexOption.IGNORE_CASE)
    /** Only for explicitly approved private connector exchanges; normal chat is unchanged.
     * Ordinary email addresses do not by themselves constitute credentials. */
    fun connectorDetected(text:String):Boolean = detected(contactEmail.replace(text,"[contact]"))
}
