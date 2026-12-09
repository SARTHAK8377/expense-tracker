package com.upitracker.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * The app lock uses the phone's own lock: fingerprint or face if set up, otherwise (or instead)
 * the phone's PIN, pattern or password. The app never sees or stores any of it.
 */
object AppLock {
    // Fingerprint/face OR the screen lock, whichever the person prefers at the prompt.
    private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** The phone has a screen lock (and maybe fingerprint/face) the prompt can use. */
    fun available(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

    /** Opens the phone's settings to add a screen lock (and fingerprint, where the phone offers it). */
    fun openLockSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, ALLOWED)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        runCatching { context.startActivity(intent) }.onFailure { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    /** Shows the system unlock prompt; [onResult] gets true once the person has unlocked. */
    fun prompt(activity: FragmentActivity, title: String, onResult: (Boolean) -> Unit) {
        val prompt = BiometricPrompt(
            activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
                // A finger that didn't match: the prompt stays up and lets them try again.
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle("Use your fingerprint, face or phone screen lock")
                .setAllowedAuthenticators(ALLOWED)
                .build(),
        )
    }

    tailrec fun Context.fragmentActivity(): FragmentActivity? = when (this) {
        is FragmentActivity -> this
        is ContextWrapper -> baseContext.fragmentActivity()
        else -> null
    }
}
