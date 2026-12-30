package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeSensitiveInput

/** Fail closed when a control can contain typed input, including custom EditText subclasses. */
internal object DiveObservationPolicy {
    // Adapted from OpenRing SensitiveFilter.kt (MIT, b61094ab9e427d14913e61cea194fe9f4cee43cb).
    // Add Malay labels and drop the entire node subtree instead of redacting text alone.
    private val sensitiveLabels = listOf(
        "password", "kata laluan", "密碼", "助記詞", "mnemonic", "private key",
        "kunci peribadi", "私鑰", "secret", "passcode", "verification code",
        "kod pengesahan", "one-time code", "otp", "pin number", "kata sandi",
        "credit card number", "debit card number", "nombor kad", "seed phrase",
        "recovery code", "frasa pemulihan", "unlock device",
    )

    fun privateField(password: Boolean, editable: Boolean, className: String?): Boolean =
        password || editable || className?.contains("EditText", ignoreCase = true) == true ||
            className?.contains("Password", ignoreCase = true) == true

    fun sensitiveLabel(description: String?): Boolean {
        val label = description?.lowercase().orEmpty()
        return sensitiveLabels.any { label.contains(it) }
    }

    /** Reuse the existing application-wide secret/contact checks, not a new provider routing heuristic. */
    fun shareableLabel(value: String?): String? {
        val raw = value?.trim().orEmpty()
        if (raw.length > 512 || raw.isBlank() || raw.any(DiveText::unsafeControl) || sensitiveLabel(raw) || NativeSensitiveInput.connectorPayloadDetected(raw)) return null
        return raw.map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }
            .joinToString("").trim().take(100).takeIf { it.isNotBlank() }
    }

    /** Explicit metadata fallback, not a guessed image/icon action. Never expose a raw package resource path. */
    fun resourceLabel(resourceId: String?): String? {
        val suffix = resourceId?.substringAfterLast('/')?.takeIf { it.length in 2..100 } ?: return null
        val readable = suffix.replace('_', ' ').replace('-', ' ').trim()
        if (readable.none(Char::isLetter) || readable.lowercase() in setOf("button", "icon", "view", "control", "container", "item")) return null
        return shareableLabel(readable)
    }

    private fun controlName(label: String): String =
        label.trim().lowercase().split(' ').filterNot { it in setOf("button", "icon", "action", "control") }.joinToString(" ")

    fun reactionControl(label: String): Boolean = controlName(label) in
        setOf("like", "liked", "unlike", "remove like", "suka", "batal suka", "赞", "点赞", "取消点赞")

    /** Known send/post controls require an owned draft and exact local content/destination approval.
     * Arbitrary app labels are not an exhaustive transaction classifier; unknown mutations still need approval.
     */
    fun externalTextCommit(label: String, editorVisible: Boolean): Boolean {
        val name = controlName(label)
        return name in setOf("post", "send", "send message", "publish", "submit", "post comment", "send comment",
            "submit comment", "hantar", "hantar mesej", "hantar komen", "siar", "terbit", "发送", "发表", "发布", "提交") ||
            (editorVisible && name in setOf("comment", "reply", "komen", "balas", "评论", "回复"))
    }

    // Labels are not authority and arbitrary UI effects cannot be inferred from them. Obvious final
    // payment/trade/wager controls must be operated directly in their app, even with a generic tap.
    private val ownerOnlyCommitLabels = setOf(
        "buy", "pay", "pay now", "checkout", "check out", "place order", "confirm order",
        "confirm purchase", "confirm payment", "place bet", "place a bet", "submit bet",
        "confirm trade", "submit trade", "buy shares", "sell shares", "submit securities order",
        "pay for prescription", "beli", "bayar", "bayar sekarang", "sahkan pembelian",
        "sahkan bayaran", "buat pertaruhan", "购买", "支付", "立即支付", "确认支付", "下注", "确认交易"
    )
    fun ownerOnlyCommit(label: String): Boolean = controlName(label) in ownerOnlyCommitLabels

    fun allowedPackage(name: String, ownPackage: String): Boolean =
        name.isNotBlank() && name != ownPackage && name != "com.android.systemui" &&
            !name.endsWith(".permissioncontroller")

    /** No agent execution against OS security, permissions, installers, or account/authentication services. */
    fun agentAllowedPackage(name: String, ownPackage: String): Boolean =
        allowedPackage(name, ownPackage) && name != "android" && name != "com.android.settings" &&
            !name.endsWith(".packageinstaller") && !name.endsWith(".settings") &&
            !name.endsWith(".credentialmanager")
}
