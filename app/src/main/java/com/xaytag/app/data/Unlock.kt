package com.xaytag.app.data

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/** Fingerabdruck, sonst PIN, Muster oder Passwort des Handys. */
object Unlock {
    fun phoneIsSecure(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    fun phoneIsLocked(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceLocked

    /** [done]: hat es geklappt, und wenn nicht, warum. Selbst abgebrochen: ohne Grund. */
    fun ask(activity: Activity, title: String, done: (Boolean, String?) -> Unit) {
        if (!phoneIsSecure(activity)) return done(false, "Set up a PIN or fingerprint in Android's settings first")
        BiometricPrompt.Builder(activity).setTitle(title)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
            .authenticate(
                CancellationSignal(), activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true, null)
                    override fun onAuthenticationError(code: Int, text: CharSequence) {
                        val own = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        done(false, if (own) null else text.toString())
                    }
                },
            )
    }
}
