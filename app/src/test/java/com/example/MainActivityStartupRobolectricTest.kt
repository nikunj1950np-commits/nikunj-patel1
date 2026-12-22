package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.firebase.isFirebaseConfigured
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityStartupRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_startsCleanlyWithFirebaseConfigured_andEntersLiveTerminalPreview() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Verify Firebase is configured via google-services.json on this APK build
        assertTrue(isFirebaseConfigured(context))

        // Verify release-prep manifest identity & declared permissions
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        assertEquals("com.aistudio.indiauswatch.k7m4px", context.packageName)
        assertEquals("1.0", pkgInfo.versionName)
        assertEquals(1L, pkgInfo.longVersionCode)
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains(android.Manifest.permission.INTERNET))
        assertTrue(perms.contains(android.Manifest.permission.ACCESS_NETWORK_STATE))
        assertTrue(perms.contains(android.Manifest.permission.POST_NOTIFICATIONS))

        // Splash appears or transitions cleanly into AuthScreen with Google Sign-In & Preview fallback
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithTag("globalmarket_iq_splash").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("globalmarket_iq_splash").performClick()
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("continue_market_preview_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_terminal").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_watchlist").assertIsDisplayed()
        assertFalse(composeRule.activity.isFinishing)
    }
}
