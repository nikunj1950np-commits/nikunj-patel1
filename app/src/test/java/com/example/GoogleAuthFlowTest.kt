package com.example

import com.example.ui.auth.formatCancellationErrorMessage
import com.example.ui.auth.isSupportedGoogleIdCredential
import com.example.ui.auth.isTechnicalCancellation
import com.example.ui.auth.shouldShowAuthScreen
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

class GoogleAuthFlowTest {

    @Test
    fun `credential type check accepts only CustomCredential with Google ID token type`() {
        assertTrue(isSupportedGoogleIdCredential(isCustomCredential = true, type = TYPE_GOOGLE_ID_TOKEN_CREDENTIAL))
        assertFalse(isSupportedGoogleIdCredential(isCustomCredential = false, type = TYPE_GOOGLE_ID_TOKEN_CREDENTIAL))
        assertFalse(isSupportedGoogleIdCredential(isCustomCredential = true, type = "android.credentials.TYPE_PASSWORD_CREDENTIAL"))
        assertFalse(isSupportedGoogleIdCredential(isCustomCredential = true, type = ""))
    }

    @Test
    fun `technical cancellation classifier distinguishes Play Services errors from user dismissal`() {
        // Real Play Services post-selection failure messages wrapped as cancellation
        assertTrue(isTechnicalCancellation("[16] Account reauth failed."))
        assertTrue(isTechnicalCancellation("Unable to get sync account"))
        assertTrue(isTechnicalCancellation("[28436] Caller has been temporarily blocked due to too many canceled sign-in prompts"))
        assertTrue(isTechnicalCancellation("DEVELOPER_ERROR: package or SHA mismatch"))
        assertTrue(isTechnicalCancellation("Network timeout during credential exchange"))

        // True user-initiated dismissal or blank
        assertFalse(isTechnicalCancellation("Activity is cancelled by the user."))
        assertFalse(isTechnicalCancellation("User cancelled the dialog"))
        assertFalse(isTechnicalCancellation(null))
        assertFalse(isTechnicalCancellation("   "))
    }

    @Test
    fun `cancellation error formatter produces actionable message without exposing secrets`() {
        val msg = formatCancellationErrorMessage("[16] Account reauth failed.")
        assertTrue(msg.contains("account selection", ignoreCase = true))
        assertTrue(msg.contains("[16] Account reauth failed."))

        val fallbackMsg = formatCancellationErrorMessage(null)
        assertTrue(fallbackMsg.contains("Google Play Services"))
    }

    @Test
    fun `auth gate navigation transitions only when authenticated or preview mode enabled`() {
        // Default unauthenticated startup -> AuthScreen
        assertTrue(shouldShowAuthScreen(hasActiveFirebaseUser = false, continueMarketPreview = false))

        // Authenticated Firebase session -> Terminal Host
        assertFalse(shouldShowAuthScreen(hasActiveFirebaseUser = true, continueMarketPreview = false))
        assertFalse(shouldShowAuthScreen(hasActiveFirebaseUser = true, continueMarketPreview = true))

        // Preview mode without Firebase login -> Terminal Host
        assertFalse(shouldShowAuthScreen(hasActiveFirebaseUser = false, continueMarketPreview = true))
    }

    @Test
    fun `google services web client id and package name match debug applicationId`() {
        val gsFile = java.io.File("google-services.json").takeIf { it.exists() }
            ?: java.io.File("app/google-services.json")
        assertTrue("app/google-services.json must exist", gsFile.exists())
        val json = gsFile.readText()
        assertTrue(json.contains("\"package_name\": \"com.aistudio.indiauswatch.k7m4px\""))
        assertTrue(json.contains("\"client_type\": 3"))

        // The certificate hash is the developer's local debug keystore SHA-1, registered with Firebase.
        // CI uses a placeholder config and a freshly generated keystore, so this check only applies locally.
        Assume.assumeFalse("CI placeholder google-services.json has no registered certificate", json.contains("CI_PLACEHOLDER"))
        Assume.assumeFalse("CI generates its own debug keystore", System.getenv("CI") == "true")
        assertTrue(json.contains("\"certificate_hash\": \"949962f2cbda973fc7d82c1e212a4f725abb3af9\""))
    }
}
