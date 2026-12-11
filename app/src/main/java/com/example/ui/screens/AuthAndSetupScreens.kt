package com.example.ui.screens

import android.content.Context
import android.util.Log
import android.util.Patterns
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.agnes.AgnesVideoModel
import com.example.i18n.AppLanguage
import com.example.i18n.StudioLocaleManager
import com.example.i18n.findHostActivity
import com.example.ui.components.LanguagePickerSheet
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.AnamorphicCyan
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.StudioViolet
import com.example.ui.viewmodel.KeyConnectionUiState
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findHostActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

internal fun isValidAuthEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    displayName: String = "",
    forceUpdateDisplayName: Boolean = false,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findHostActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val result = Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                val trimmedName = displayName.trim()
                val shouldUpdateName = trimmedName.isNotBlank() &&
                    (forceUpdateDisplayName || result.user?.displayName.isNullOrBlank())
                if (shouldUpdateName) {
                    runCatching {
                        result.user?.updateProfile(userProfileChangeRequest { this.displayName = trimmedName })?.await()
                        result.user?.reload()?.await()
                    }
                }
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account available on device: ${e.message}", e)
            onAuthError("No Google account found on this device. Add a Google account in device Settings or sign in with Email Link below.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(mapAuthError(e, "Google Sign-In", context))
        }
    }
}

fun onSendEmailMagicLink(
    context: Context,
    email: String,
    scope: CoroutineScope,
    onSent: () -> Unit,
    onError: (String) -> Unit
) {
    val trimmed = email.trim()
    if (!isValidAuthEmail(trimmed)) {
        onError(context.getString(R.string.auth_invalid_email))
        return
    }
    scope.launch {
        try {
            val actionCodeSettings = ActionCodeSettings.newBuilder()
                .setUrl("https://gen-lang-client-0838971852.firebaseapp.com/auth/callback")
                .setHandleCodeInApp(true)
                .setAndroidPackageName(context.packageName, true, null)
                .build()
            Firebase.auth.sendSignInLinkToEmail(trimmed, actionCodeSettings).await()
            onSent()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "sendSignInLinkToEmail failed", e)
            onError(mapAuthError(e, "Email Link", context))
        }
    }
}

fun onCompleteEmailMagicLink(
    email: String,
    emailLink: String,
    displayName: String = "",
    forceUpdateDisplayName: Boolean = false,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    val trimmedLink = emailLink.trim()
    val trimmedEmail = email.trim()
    if (!Firebase.auth.isSignInWithEmailLink(trimmedLink)) {
        onError("The pasted URL is not a valid Firebase sign-in link.")
        return
    }
    if (!isValidAuthEmail(trimmedEmail)) {
        onError("Enter the matching email address above to verify this link.")
        return
    }
    scope.launch {
        try {
            val result = Firebase.auth.signInWithEmailLink(trimmedEmail, trimmedLink).await()
            val trimmedName = displayName.trim()
            val shouldUpdateName = trimmedName.isNotBlank() &&
                (forceUpdateDisplayName || result.user?.displayName.isNullOrBlank())
            if (shouldUpdateName) {
                runCatching {
                    result.user?.updateProfile(userProfileChangeRequest { this.displayName = trimmedName })?.await()
                    result.user?.reload()?.await()
                }
            }
            onAuthSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "signInWithEmailLink failed", e)
            onError(mapAuthError(e, "Email Link"))
        }
    }
}

internal fun mapAuthError(
    e: Exception,
    providerLabel: String = "Sign-In",
    context: Context? = null
): String {
    val code = (e as? FirebaseAuthException)?.errorCode.orEmpty()
    val msg = e.localizedMessage.orEmpty()
    return when {
        code == "ERROR_OPERATION_NOT_ALLOWED" || "OPERATION_NOT_ALLOWED" in msg || "not enabled" in msg.lowercase() ->
            context?.getString(R.string.auth_provider_notice)
                ?: "$providerLabel is not enabled yet in your Firebase Console (Authentication -> Sign-in method). Use Google Sign-In now or enable $providerLabel in Firebase Console."
        code == "ERROR_INVALID_ACTION_CODE" || "expired" in msg.lowercase() ->
            "This email sign-in link is invalid or has already expired. Request a fresh link."
        code == "ERROR_UNAUTHORIZED_DOMAIN" || "UNAUTHORIZED_DOMAIN" in msg ->
            "Auth callback domain is not authorized in Firebase Console -> Authentication -> Settings -> Authorized domains."
        else -> msg.ifBlank { "$providerLabel authentication failed." }
    }
}

fun signOutUser(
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
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    selectedLanguage: AppLanguage,
    pendingEmailFromStore: String,
    incomingDeepLink: String? = null,
    externalAuthError: String? = null,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSavePendingEmail: (email: String, displayName: String) -> Unit,
    onClearPendingEmail: () -> Unit = {},
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isSignUpMode by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var email by remember(pendingEmailFromStore) { mutableStateOf(pendingEmailFromStore) }
    var pastedLink by remember(incomingDeepLink) { mutableStateOf(incomingDeepLink.orEmpty()) }
    var linkSentToEmail by remember(pendingEmailFromStore) {
        mutableStateOf(pendingEmailFromStore.takeIf { it.isNotBlank() })
    }
    var showEmailLinkVerifier by remember(pendingEmailFromStore, incomingDeepLink) {
        mutableStateOf(pendingEmailFromStore.isNotBlank() || !incomingDeepLink.isNullOrBlank())
    }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember(externalAuthError) { mutableStateOf(externalAuthError) }
    var showLanguageSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "authAurora")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auroraDrift"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.24f)
            )

            // Dynamic Cinema Aurora Glow
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(CinemaAmber.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * (0.2f + 0.15f * drift), size.height * 0.16f),
                        radius = size.width * 0.72f
                    ),
                    center = Offset(size.width * (0.2f + 0.15f * drift), size.height * 0.16f),
                    radius = size.width * 0.72f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AnamorphicCyan.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * (0.85f - 0.15f * drift), size.height * 0.72f),
                        radius = size.width * 0.68f
                    ),
                    center = Offset(size.width * (0.85f - 0.15f * drift), size.height * 0.72f),
                    radius = size.width * 0.68f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StudioViolet.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.92f),
                        radius = size.width * 0.6f
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.92f),
                    radius = size.width * 0.6f
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Brand + Instant Language Switcher Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(CinemaAmber, CinemaAmber.copy(alpha = 0.7f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MovieCreation,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = stringResource(R.string.auth_hero_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                Surface(
                    onClick = { showLanguageSheet = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("auth_language_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Language,
                            contentDescription = stringResource(R.string.auth_language_button),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${selectedLanguage.codeBadge} • ${if (StudioLocaleManager.isRtl(selectedLanguage)) "RTL" else "LTR"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Column(
                modifier = Modifier.widthIn(max = 500.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Animated Hero Copy
                AnimatedContent(targetState = isSignUpMode, label = "authHeaderCopy") { signUp ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(if (signUp) R.string.auth_signup_title else R.string.auth_welcome_title),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(if (signUp) R.string.auth_signup_subtitle else R.string.auth_welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Modern Segmented Sign In / Create Account Switcher
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(false to R.string.auth_tab_sign_in, true to R.string.auth_tab_sign_up).forEach { (tabSignUp, labelRes) ->
                            val selected = isSignUpMode == tabSignUp
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        isSignUpMode = tabSignUp
                                        errorMessage = null
                                        statusMessage = null
                                    }
                                    .testTag(if (tabSignUp) "auth_mode_sign_up" else "auth_mode_sign_in")
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Main Auth Glass Card
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                    contentPadding = PaddingValues(20.dp)
                ) {
                    // Display Name (shown during Create Account)
                    AnimatedVisibility(visible = isSignUpMode) {
                        Column {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text(stringResource(R.string.auth_display_name_label)) },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_display_name_input")
                            )
                            Spacer(Modifier.height(14.dp))
                        }
                    }

                    // 1. Primary Google Credential Manager Button
                    Button(
                        onClick = {
                            isLoading = true
                            errorMessage = null
                            statusMessage = null
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                displayName = if (isSignUpMode) displayName else "",
                                forceUpdateDisplayName = isSignUpMode,
                                onAuthSuccess = {
                                    isLoading = false
                                    onClearPendingEmail()
                                    onAuthSuccess()
                                },
                                onAuthError = { msg ->
                                    isLoading = false
                                    errorMessage = msg
                                },
                                scope = scope,
                                onAuthCancelled = { isLoading = false }
                            )
                        },
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("google_sign_in_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(if (isSignUpMode) R.string.sign_up_google else R.string.sign_in_google),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        Text(
                            text = stringResource(R.string.auth_or_divider),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    }
                    Spacer(Modifier.height(16.dp))

                    // 2. Passwordless Email Magic Link (Sign Up & Sign In)
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text(stringResource(R.string.auth_email_label)) },
                        placeholder = { Text(stringResource(R.string.auth_email_placeholder)) },
                        leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_email_input")
                    )

                    Spacer(Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            errorMessage = null
                            statusMessage = null
                            isLoading = true
                            onSendEmailMagicLink(
                                context = context,
                                email = email,
                                scope = scope,
                                onSent = {
                                    isLoading = false
                                    val cleanEmail = email.trim()
                                    val cleanName = if (isSignUpMode) displayName.trim() else ""
                                    onSavePendingEmail(cleanEmail, cleanName)
                                    linkSentToEmail = cleanEmail
                                    showEmailLinkVerifier = true
                                    statusMessage = context.getString(R.string.auth_magic_link_sent, cleanEmail)
                                },
                                onError = { err ->
                                    isLoading = false
                                    errorMessage = err
                                }
                            )
                        },
                        enabled = !isLoading && email.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("auth_email_link_button")
                    ) {
                        Icon(Icons.Rounded.MarkEmailRead, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(if (isSignUpMode) R.string.auth_signup_magic_link else R.string.auth_send_magic_link),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { showEmailLinkVerifier = !showEmailLinkVerifier },
                            modifier = Modifier.testTag("auth_toggle_link_verifier")
                        ) {
                            Text(
                                text = stringResource(R.string.auth_complete_link_button),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    AnimatedVisibility(visible = showEmailLinkVerifier) {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            OutlinedTextField(
                                value = pastedLink,
                                onValueChange = { pastedLink = it },
                                label = { Text(stringResource(R.string.auth_paste_link_label)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_paste_link_input")
                            )
                            Spacer(Modifier.height(8.dp))
                            StudioPrimaryButton(
                                text = stringResource(R.string.auth_complete_link_button),
                                onClick = {
                                    isLoading = true
                                    errorMessage = null
                                    val effectiveEmail = email.trim().ifBlank { linkSentToEmail.orEmpty() }
                                    onCompleteEmailMagicLink(
                                        email = effectiveEmail,
                                        emailLink = pastedLink,
                                        displayName = if (isSignUpMode) displayName else "",
                                        forceUpdateDisplayName = isSignUpMode,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isLoading = false
                                            onClearPendingEmail()
                                            onAuthSuccess()
                                        },
                                        onError = { err ->
                                            isLoading = false
                                            errorMessage = err
                                        }
                                    )
                                },
                                enabled = !isLoading && pastedLink.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_verify_link_button")
                            )
                        }
                    }

                    if (!statusMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = statusMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = EmeraldReady
                        )
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Security & Provider Footer Card
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.auth_provider_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    }

    if (showLanguageSheet) {
        LanguagePickerSheet(
            selectedLanguage = selectedLanguage,
            onSelectLanguage = onSelectLanguage,
            onDismiss = { showLanguageSheet = false }
        )
    }
}

@Composable
fun ApiKeySetupScreen(
    keyState: KeyConnectionUiState,
    onValidateAndConnect: (String, AgnesVideoModel) -> Unit,
    onContinueToStudio: () -> Unit,
    onSkipForLocalTools: () -> Unit
) {
    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var preferredModel by remember { mutableStateOf(AgnesVideoModel.FLASH) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Column(modifier = Modifier.widthIn(max = 520.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.api_setup_title),
                    style = MaterialTheme.typography.headlineLarge
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.api_setup_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))

            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.api_key_card_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text(stringResource(R.string.api_key_input_label)) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle key visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input")
                )

                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.api_key_default_model),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgnesVideoModel.entries.forEach { model ->
                        val selected = preferredModel == model
                        OutlinedButton(
                            onClick = { preferredModel = model },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Text(model.displayName, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                StudioPrimaryButton(
                    text = if (keyState.isValidating) stringResource(R.string.validating_gateway) else stringResource(R.string.validate_and_connect),
                    icon = Icons.Rounded.AutoAwesome,
                    enabled = !keyState.isValidating && apiKeyInput.isNotBlank(),
                    onClick = { onValidateAndConnect(apiKeyInput, preferredModel) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("validate_connect_button")
                )

                if (keyState.isValidating) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.validating_gateway), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (!keyState.validationError.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = keyState.validationError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (keyState.isConnected) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldReady)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.connected_status)} (${keyState.keyHint.orEmpty()})",
                            color = EmeraldReady,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    StudioPrimaryButton(
                        text = stringResource(R.string.enter_studio),
                        onClick = onContinueToStudio,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            StudioGlassCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Text(
                    text = stringResource(R.string.security_notice_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.security_notice_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            TextButton(
                onClick = onSkipForLocalTools,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("skip_key_setup_button")
            ) {
                Text(stringResource(R.string.explore_local_first))
            }
        }
    }
}
