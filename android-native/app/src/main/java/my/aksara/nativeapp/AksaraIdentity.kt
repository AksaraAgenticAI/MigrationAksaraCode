package my.aksara.nativeapp

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/** The system's own identity check, for the Vault and whatever respects it. */
internal object AksaraIdentity {
    const val PREFERENCES="aksara_vault_gate"
    private const val METHODS=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    fun vaultEnabled(activity:Activity)=activity.getSharedPreferences(PREFERENCES,Activity.MODE_PRIVATE).getBoolean("enabled",false)
    fun available(activity:Activity)=activity.getSystemService(BiometricManager::class.java)
        ?.canAuthenticate(METHODS)==BiometricManager.BIOMETRIC_SUCCESS

    /** Cancel with the returned signal. Throws when the system cannot show its prompt. */
    fun confirm(activity:Activity,signal:CancellationSignal,success:()->Unit,failure:(String)->Unit){
        BiometricPrompt.Builder(activity)
            .setTitle("Aksara · Confirm your identity").setSubtitle("Biometrics or screen lock")
            .setAllowedAuthenticators(METHODS).build().authenticate(signal,activity.mainExecutor,
                object:BiometricPrompt.AuthenticationCallback(){
                    override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult)=success()
                    override fun onAuthenticationError(errorCode:Int,errString:CharSequence)=failure(errString.toString().take(120))
                })
    }
}
