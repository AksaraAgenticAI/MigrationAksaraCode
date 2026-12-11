package my.aksara.nativeapp

/** Enable is an access policy, not a permanent foreground screenshot ban. */
internal object VaultCapturePolicy {
    fun blocks(locked:Boolean,authenticating:Boolean,sensitive:Boolean,protectedBackground:Boolean):Boolean =
        locked || authenticating || sensitive || protectedBackground
}
