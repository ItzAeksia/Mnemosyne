package io.github.itzaeksia.mnemosyne

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/** Asks for the phone's own fingerprint, face or screen lock. Mnemosyne never sees any of them. */
object Lock {
    fun possible(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** [older] shows the screen lock itself, for Android versions that can't mix it with a fingerprint. */
    fun ask(activity: MainActivity, title: String, older: (Intent) -> Unit, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION")
            val screen = activity.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, null)
            // No screen lock is set any more, so there's nothing to check against.
            return if (screen == null) done(true) else older(screen)
        }
        if (!possible(activity)) return done(true)
        val prompt = BiometricPrompt.Builder(activity).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) prompt.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") prompt.setDeviceCredentialAllowed(true)
        prompt.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = done(true)
            override fun onAuthenticationError(code: Int, message: CharSequence?) = done(false)
        })
    }
}
