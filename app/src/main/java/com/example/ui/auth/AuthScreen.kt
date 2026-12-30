package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.firebase.isFirebaseConfigured
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun resolveWebClientId(context: Context): String? {
    return try {
        context.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) null else try {
            context.getString(resId).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}

internal fun extractGoogleIdToken(credential: Credential): String? {
    if (!isSupportedGoogleIdCredential(credential is CustomCredential, credential.type)) {
        return null
    }
    return try {
        GoogleIdTokenCredential.createFrom(credential.data).idToken.takeIf { it.isNotBlank() }
    } catch (e: GoogleIdTokenParsingException) {
        runCatching { Log.e("Auth", "Failed to parse Google ID token credential", e) }
        null
    }
}

internal fun isSupportedGoogleIdCredential(isCustomCredential: Boolean, type: String): Boolean {
    return isCustomCredential && type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
}

internal fun isTechnicalCancellation(message: String?): Boolean {
    val msg = message?.lowercase()?.trim().orEmpty()
    if (msg.isEmpty()) return false
    val technicalKeywords = listOf(
        "reauth",
        "blocked",
        "sync",
        "developer",
        "configuration",
        "sha",
        "package",
        "network",
        "timeout",
        "16",
        "10",
        "8",
        "unable to",
        "failed",
        "error",
        "caller"
    )
    return technicalKeywords.any { msg.contains(it) }
}

internal fun formatCancellationErrorMessage(message: String?): String {
    val detail = message?.takeIf { it.isNotBlank() } ?: "Google Play Services did not complete account authorization."
    return "Google Sign-In could not complete after account selection ($detail). Verify Google account sync & Play Services, or tap 'Continue to Live Terminal (Preview)' below."
}

internal fun shouldShowAuthScreen(hasActiveFirebaseUser: Boolean, continueMarketPreview: Boolean): Boolean {
    return !hasActiveFirebaseUser && !continueMarketPreview
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
): Job? {
    if (!isFirebaseConfigured(context)) {
        Log.d("Auth", "attemptAutoSignIn skipped: firebaseConfigured=false")
        onUnauthenticated()
        return null
    }
    if (Firebase.auth.currentUser != null) {
        Log.d("Auth", "attemptAutoSignIn: existing Firebase user session detected")
        onAuthSuccess()
        return null
    }
    val clientId = resolveWebClientId(context)
    if (clientId == null) {
        Log.w("Auth", "attemptAutoSignIn aborted: webClientIdAvailable=false")
        onUnauthenticated()
        return null
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return scope.launch {
        try {
            val activityContext = context.findActivity() ?: context
            val credentialContext = MutableContextWrapper(activityContext)
            val cred = credentialManager.getCredential(credentialContext, request).credential
            val token = extractGoogleIdToken(cred)
            Log.d("Auth", "attemptAutoSignIn: credentialType=${cred.type}, idTokenAvailable=${token != null}")
            if (token != null) {
                val authResult = Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                val signedIn = (authResult.user ?: Firebase.auth.currentUser) != null
                Log.d("Auth", "attemptAutoSignIn: firebaseAuthSuccess=$signedIn")
                if (signedIn) {
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("Auth", "attemptAutoSignIn: no auto session (${e.javaClass.simpleName})")
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    if (!isFirebaseConfigured(context)) {
        Log.w("Auth", "onGoogleSignInClicked aborted: firebaseConfigured=false")
        onAuthError("Google Sign-In & Cloud Sync require Firebase setup. Tap 'Continue to Live Terminal' to use all live market features.")
        return
    }
    val clientId = resolveWebClientId(context)
    if (clientId == null) {
        Log.e("Auth", "onGoogleSignInClicked aborted: default_web_client_id missing")
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    Log.d("Auth", "Starting Google Sign-In flow: webClientIdAvailable=true, flow=GetSignInWithGoogleOption")

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val activityContext = context.findActivity()
            if (activityContext == null) {
                Log.e("Auth", "onGoogleSignInClicked aborted: no Activity found in Context (${context.javaClass.simpleName})")
                onAuthError("Unable to open Google Sign-In picker from non-Activity context.")
                return@launch
            }
            val credentialContext = MutableContextWrapper(activityContext)
            Log.d("Auth", "Launching CredentialManager.getCredential on ${activityContext.javaClass.simpleName}")

            val result = try {
                credentialManager.getCredential(credentialContext, primaryRequest)
            } catch (e: NoCredentialException) {
                Log.w("Auth", "GetSignInWithGoogleOption returned NoCredentialException; retrying once with GetGoogleIdOption(filterByAuthorizedAccounts=false)", e)
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                credentialManager.getCredential(credentialContext, fallbackRequest)
            }

            val cred = result.credential
            Log.d("Auth", "Credential received: class=${cred.javaClass.simpleName}, type=${cred.type}")

            val token = extractGoogleIdToken(cred)
            Log.d("Auth", "Google ID token extraction result: idTokenAvailable=${token != null}")
            if (token != null) {
                Log.d("Auth", "Calling Firebase.auth.signInWithCredential...")
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                val verifiedUser = authResult.user ?: Firebase.auth.currentUser
                val hasActiveUser = verifiedUser != null
                Log.d("Auth", "Firebase signInWithCredential finished: hasActiveUser=$hasActiveUser")
                if (hasActiveUser) {
                    onAuthSuccess()
                } else {
                    Log.e("Auth", "Firebase signInWithCredential returned without active currentUser")
                    onAuthError("Firebase sign-in completed without an active user session. Please try again.")
                }
            } else {
                Log.e("Auth", "Credential did not contain a valid Google ID token (type=${cred.type})")
                onAuthError("Google account was selected, but a valid Google ID token was not returned. Check SHA-1 / OAuth configuration.")
            }
        } catch (e: CancellationException) {
            Log.w("Auth", "Google Sign-In coroutine cancelled (e.g., UI disposed or superseded)", e)
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "GetCredentialCancellationException: message=${e.message}", e)
            if (isTechnicalCancellation(e.message)) {
                onAuthError(formatCancellationErrorMessage(e.message))
            } else {
                onAuthCancelled()
            }
        } catch (e: NoCredentialException) {
            Log.w("Auth", "NoCredentialException after fallback: message=${e.message}", e)
            onAuthError("No eligible Google account credential was returned. Ensure a Google account is signed in on this device and Sign-in prompts are enabled.")
        } catch (e: GetCredentialException) {
            Log.e("Auth", "GetCredentialException: class=${e.javaClass.simpleName}, type=${e.type}, message=${e.message}", e)
            onAuthError("Google Sign-In error (${e.type}): ${e.localizedMessage ?: e.message ?: "Credential retrieval failed"}")
        } catch (e: FirebaseAuthException) {
            Log.e("Auth", "FirebaseAuthException: errorCode=${e.errorCode}, message=${e.message}", e)
            onAuthError("Firebase sign-in failed (${e.errorCode}): ${e.localizedMessage ?: "Authentication failed"}. Tap 'Continue to Live Terminal (Preview)' below.")
        } catch (e: Exception) {
            Log.e("Auth", "Unexpected Exception during Google Sign-In: class=${e.javaClass.simpleName}, message=${e.message}", e)
            onAuthError(
                (e.localizedMessage ?: "Sign in failed.") +
                    " You can also tap 'Continue to Live Terminal (Preview)' below to use live markets immediately."
            )
        }
    }
}

fun performGoogleSignOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    Firebase.auth.signOut()
                } catch (_: Exception) {
                }
                onSignOutComplete()
            }
        }
    }
}

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    onContinueMarketOnly: () -> Unit = {},
    isFirebaseConfigured: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var autoSignInJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        autoSignInJob = attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { /* Ready for interactive button */ },
            scope = scope
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Terminal Banner Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CarbonSurface)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_terminal_hero_1795837853892),
                    contentDescription = "GLOBALMARKET IQ Market Intelligence Command Center",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    ObsidianCanvas.copy(alpha = 0.90f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Surface(
                        color = SaffronAmber.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "THINK • ANALYSE • TRADE SMART",
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_globalmarket_iq_logo_1795860898359),
                            contentDescription = "GLOBALMARKET IQ Official Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(11.dp))
                        )
                        Column {
                            Text(
                                text = "GLOBALMARKET IQ",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "AI Decision Maker • Options Chain • 19-Module Intraday Suite",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Feature Highlights
            Card(
                colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                border = BorderStroke(1.dp, HairlineBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AuthFeatureRow(
                        icon = Icons.Default.Analytics,
                        tint = BullishEmerald,
                        title = "Complete Indian Market Breadth & 15-Sector Scanner",
                        subtitle = "Live UP/DOWN counts for Nifty 50, Sensex, Bank Nifty, Nifty 500, VWAP, EMA 9/21, RSI, MACD & Divergence Alerts."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.Public,
                        tint = SaffronAmber,
                        title = "20 India-US Govt & Macro Tracking Dimensions",
                        subtitle = "Verified official RSS feeds from PIB, RBI, SEBI, Federal Reserve & White House with clickable references."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.AutoAwesome,
                        tint = TelemetryCyan,
                        title = "Gemini AI Impact Analysis (English & हिन्दी)",
                        subtitle = "Sector & NSE stock impact, intraday/swing guidance, and Daily AI Market Intelligence Reports."
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.CloudDone,
                        tint = BullishEmerald,
                        title = "Private Cloud Watchlist & Saved Briefings",
                        subtitle = "Sign in with Google to sync your stock watchlists, targets, stop-losses, and saved AI reports securely."
                    )
                }
            }

            if (!isFirebaseConfigured) {
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "Firebase setup is not enabled. Cloud Sync, Google Sign-In, and live Gemini AI require Firebase — AI features currently return sample placeholder responses. Tap 'Continue to Live Terminal' below to launch immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SaffronAmber,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    autoSignInJob?.cancel()
                    autoSignInJob = null
                    errorMessage = null
                    isLoading = true
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isLoading = false
                            onAuthSuccess()
                        },
                        onAuthError = { msg ->
                            isLoading = false
                            errorMessage = msg
                        },
                        scope = scope,
                        onAuthCancelled = {
                            isLoading = false
                        }
                    )
                },
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TelemetryCyan,
                    contentColor = ObsidianCanvas
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("google_sign_in_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = ObsidianCanvas,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Authenticating...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Sign in with Google to Launch Terminal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = onContinueMarketOnly,
                enabled = !isLoading,
                border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("continue_market_preview_button")
            ) {
                Text(
                    text = "Continue to Live Terminal (Preview — No Cloud Sync)",
                    style = MaterialTheme.typography.labelLarge,
                    color = TelemetryCyan,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "Zero fabricated prices • Real public NSE/BSE & official government feeds • Google Sign-In unlocks Cloud Watchlist sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun AuthFeatureRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = SlateCard,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
