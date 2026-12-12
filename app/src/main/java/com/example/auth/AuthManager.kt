package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.firebase.FirestoreSyncManager
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.FirebaseAuth.AuthStateListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

data class UserProfile(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String? = null,
    val provider: String = "google.com"
)

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    data class Authenticated(val user: UserProfile) : AuthState()
    data class Error(val message: String) : AuthState()
}

sealed class PhoneAuthState {
    object Idle : PhoneAuthState()
    object SendingCode : PhoneAuthState()
    data class CodeSent(val phoneNumberE164: String) : PhoneAuthState()
    object VerifyingOtp : PhoneAuthState()
    data class Failure(val message: String) : PhoneAuthState()
}

class AuthManager(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("healthmind_auth_prefs", Context.MODE_PRIVATE)

    private val credentialManager = CredentialManager.create(context)
    private var firebaseAuth: FirebaseAuth? = null
    private val firestoreSync = FirestoreSyncManager(context)

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _phoneAuthState = MutableStateFlow<PhoneAuthState>(PhoneAuthState.Idle)
    val phoneAuthState: StateFlow<PhoneAuthState> = _phoneAuthState.asStateFlow()

    private var pendingVerificationId: String? = null
    private var pendingResendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var pendingPhoneNumber: String? = null

    private val googleSignInMutex = Mutex()
    private var authStateListener: AuthStateListener? = null
    private val authIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        try {
            firebaseAuth = FirebaseAuth.getInstance()
            authStateListener = AuthStateListener { auth ->
                val fbUser = auth.currentUser
                if (fbUser != null && _authState.value !is AuthState.Loading) {
                    val profile = fbUser.toUserProfile()
                    if (_authState.value !is AuthState.Authenticated ||
                        (_authState.value as? AuthState.Authenticated)?.user?.uid != profile.uid
                    ) {
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            saveSession(profile)
                            _authState.value = AuthState.Authenticated(profile)
                        }
                    }
                } else if (fbUser == null && _authState.value is AuthState.Authenticated) {
                    _authState.value = AuthState.Idle
                }
            }.also { listener ->
                firebaseAuth?.addAuthStateListener(listener)
            }
        } catch (e: Exception) {
            Log.w("AuthManager", "Firebase Auth initialization: ${e.message}")
        }
        restoreFirebaseSession()
    }

    private fun restoreFirebaseSession() {
        val fbUser = firebaseAuth?.currentUser
        if (fbUser != null) {
            val profile = fbUser.toUserProfile()
            _authState.value = AuthState.Authenticated(profile)
            saveSession(profile)
        } else {
            _authState.value = AuthState.Idle
        }
    }

    private fun com.google.firebase.auth.FirebaseUser.toUserProfile(): UserProfile {
        return UserProfile(
            uid = uid,
            displayName = displayName ?: email?.substringBefore("@") ?: phoneNumber?.takeLast(4)?.let { "User $it" } ?: "Health User",
            email = email ?: "",
            photoUrl = photoUrl?.toString(),
            provider = providerData.firstOrNull()?.providerId ?: "firebase"
        )
    }

    private fun getWebClientId(): String? {
        return try {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId != 0) context.getString(resId) else null
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------
    // Phone number authentication (Firebase Phone Auth + OTP)
    // ------------------------------------------------------------------

    /** Starts Firebase phone verification. OTP is delivered by Firebase SMS — never faked. */
    fun startPhoneVerification(activity: Activity, phoneNumberE164: String) {
        val auth = firebaseAuth
        if (auth == null) {
            _phoneAuthState.value = PhoneAuthState.Failure(
                "Firebase Authentication is not initialized on this device."
            )
            return
        }
        if (!phoneNumberE164.startsWith("+") || phoneNumberE164.length < 8) {
            _phoneAuthState.value = PhoneAuthState.Failure("Enter a valid phone number including country code.")
            return
        }

        _phoneAuthState.value = PhoneAuthState.SendingCode
        pendingPhoneNumber = phoneNumberE164

        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumberE164)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    // Auto-retrieved SMS on the same device — complete sign-in directly.
                    signInWithPhoneCredential(credential, autoRetrieved = true)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    _phoneAuthState.value = PhoneAuthState.Failure(
                        e.message ?: "Phone verification failed. Check the number and try again."
                    )
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    pendingVerificationId = verificationId
                    pendingResendToken = token
                    _phoneAuthState.value = PhoneAuthState.CodeSent(phoneNumberE164)
                }
            })
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    fun resendPhoneVerification(activity: Activity) {
        val phone = pendingPhoneNumber
        val auth = firebaseAuth
        if (phone == null || auth == null) {
            _phoneAuthState.value = PhoneAuthState.Failure("No pending verification. Start again with your phone number.")
            return
        }
        _phoneAuthState.value = PhoneAuthState.SendingCode
        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    signInWithPhoneCredential(credential, autoRetrieved = true)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    _phoneAuthState.value = PhoneAuthState.Failure(
                        e.message ?: "Could not resend the code. Please wait and try again."
                    )
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    pendingVerificationId = verificationId
                    pendingResendToken = token
                    _phoneAuthState.value = PhoneAuthState.CodeSent(phone)
                }
            })
        pendingResendToken?.let { builder.setForceResendingToken(it) }
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    }

    /** Verifies the user-entered OTP against the pending Firebase session. */
    fun verifyPhoneOtp(code: String) {
        val verificationId = pendingVerificationId
        if (verificationId == null) {
            _phoneAuthState.value = PhoneAuthState.Failure("No verification in progress. Request a new code.")
            return
        }
        if (code.length < 6) {
            _phoneAuthState.value = PhoneAuthState.Failure("Enter the full 6-digit code from the SMS.")
            return
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, code)
        signInWithPhoneCredential(credential, autoRetrieved = false)
    }

    private fun signInWithPhoneCredential(credential: PhoneAuthCredential, autoRetrieved: Boolean) {
        val auth = firebaseAuth
        if (auth == null) {
            _phoneAuthState.value = PhoneAuthState.Failure("Firebase Authentication is not available.")
            return
        }
        _phoneAuthState.value = PhoneAuthState.VerifyingOtp
        auth.signInWithCredential(credential)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val fbUser = task.result?.user
                    if (fbUser != null) {
                        val profile = UserProfile(
                            uid = fbUser.uid,
                            displayName = fbUser.displayName
                                ?: fbUser.phoneNumber?.takeLast(4)?.let { "User $it" }
                                ?: "Health User",
                            email = fbUser.email ?: "",
                            photoUrl = fbUser.photoUrl?.toString(),
                            provider = "phone"
                        )
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            completeAuthentication(profile)
                            _phoneAuthState.value = PhoneAuthState.Idle
                        }
                    } else {
                        _phoneAuthState.value = PhoneAuthState.Failure("Verification succeeded but no user profile was returned.")
                    }
                } else {
                    val message = when {
                        task.exception?.message?.contains("invalid", ignoreCase = true) == true ->
                            "That code is invalid. Double-check the SMS and try again."
                        task.exception?.message?.contains("expired", ignoreCase = true) == true ->
                            "That code has expired. Request a new one."
                        else -> task.exception?.message ?: "Code verification failed."
                    }
                    _phoneAuthState.value = PhoneAuthState.Failure(message)
                }
            }
    }

    fun resetPhoneAuthState() {
        _phoneAuthState.value = PhoneAuthState.Idle
        pendingVerificationId = null
        pendingPhoneNumber = null
        pendingResendToken = null
    }

    /** Updates the authenticated user's display name (Firebase or local fallback). */
    suspend fun updateDisplayName(name: String): Result<UserProfile> = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return@withContext Result.failure(Exception("Name cannot be empty."))
        val current = (authState.value as? AuthState.Authenticated)?.user
            ?: return@withContext Result.failure(Exception("You are not signed in."))

        val fbUser = firebaseAuth?.currentUser
        if (fbUser != null) {
            try {
                fbUser.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(cleanName).build()
                ).await()
            } catch (e: Exception) {
                Log.w("AuthManager", "Could not update display name remotely: ${e.message}")
            }
        }
        val updated = current.copy(displayName = cleanName)
        saveSession(updated)
        _authState.value = AuthState.Authenticated(updated)
        Result.success(updated)
    }

    // ------------------------------------------------------------------
    // Google Sign-In
    // ------------------------------------------------------------------

    suspend fun signInWithGoogle(activity: Activity): Result<UserProfile> = googleSignInMutex.withLock {
        if (_authState.value is AuthState.Loading) {
            return Result.failure(Exception("Sign-in already in progress."))
        }
        _authState.value = AuthState.Loading
        try {
            val profile = withTimeout(45_000L) {
                val auth = firebaseAuth
                    ?: throw IllegalStateException("Firebase Authentication is not available on this device.")

                val webClientId = getWebClientId()
                    ?: throw IllegalStateException(
                        "Google Sign-In is not configured. Enable Google sign-in in Firebase, add this app's SHA-1, and refresh google-services.json."
                    )

                val rawNonce = UUID.randomUUID().toString()
                val hashedNonce = MessageDigest.getInstance("SHA-256")
                    .digest(rawNonce.toByteArray())
                    .joinToString("") { "%02x".format(it) }
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(
                        GetSignInWithGoogleOption.Builder(webClientId)
                            .setNonce(hashedNonce)
                            .build()
                    )
                    .build()

                val credentialResult: GetCredentialResponse = try {
                    withContext(Dispatchers.Main) {
                        credentialManager.getCredential(context = activity, request = request)
                    }
                } catch (e: GetCredentialCancellationException) {
                    throw IllegalStateException("Google Sign-In was cancelled.", e)
                }
                if (credentialResult.credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    throw IllegalStateException("Google returned an unexpected sign-in credential.")
                }

                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credentialResult.credential.data)
                val idToken = googleIdTokenCredential.idToken
                if (idToken.isBlank()) {
                    throw IllegalStateException("Google did not return a valid ID token. Check OAuth configuration.")
                }

                val fbUser = auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                    .await()
                    .user
                    ?: throw IllegalStateException("Firebase sign-in completed without a user profile.")
                fbUser.toUserProfile()
            }
            completeAuthentication(profile)
            Result.success(profile)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            val message = "Google sign-in took too long. Check the connection and Firebase Authentication setup, then retry."
            _authState.value = AuthState.Error(message)
            Result.failure(IllegalStateException(message, e))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AuthManager", "Google sign-in failed (${e.javaClass.simpleName}).")
            val rawMessage = e.message.orEmpty()
            val message = when {
                rawMessage.contains("network", ignoreCase = true) -> "Network error during sign-in. Check your connection and try again."
                rawMessage.contains("cancel", ignoreCase = true) -> "Google Sign-In was cancelled."
                rawMessage.contains("operation-not-allowed", ignoreCase = true) ||
                    rawMessage.contains("provider is disabled", ignoreCase = true) ->
                    "Google sign-in is disabled in Firebase Authentication. Enable the Google provider in Firebase Console and retry."
                rawMessage.contains("developer error", ignoreCase = true) || rawMessage.contains("10:", ignoreCase = true) ->
                    "Google sign-in configuration is incomplete. Check the app SHA-1, Google provider, and refreshed google-services.json."
                else -> rawMessage.takeIf { it.isNotBlank() } ?: "Google Sign-In failed. Check Firebase setup and retry."
            }
            _authState.value = AuthState.Error(message)
            Result.failure(IllegalStateException(message, e))
        } finally {
            if (_authState.value is AuthState.Loading) {
                _authState.value = AuthState.Idle
            }
        }
    }

    suspend fun createAccountWithEmailPassword(
        email: String,
        password: String,
        name: String
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        _authState.value = AuthState.Loading
        try {
            val cleanEmail = email.trim()
            val cleanName = name.trim().ifBlank {
                cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
            }
            val auth = firebaseAuth
                ?: throw IllegalStateException("Firebase Authentication is not initialized. Check google-services.json.")
            val authResult = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val fbUser = authResult.user ?: throw Exception("Account created, but no user profile was returned.")
            try {
                fbUser.updateProfile(
                    UserProfileChangeRequest.Builder()
                        .setDisplayName(cleanName)
                        .build()
                ).await()
            } catch (e: Exception) {
                Log.w("AuthManager", "Could not update Firebase display name: ${e.javaClass.simpleName}")
            }
            val profile = UserProfile(
                uid = fbUser.uid,
                displayName = cleanName,
                email = fbUser.email ?: cleanEmail,
                photoUrl = fbUser.photoUrl?.toString(),
                provider = "password"
            )

            completeAuthentication(profile)
        } catch (e: Exception) {
            val message = when {
                e.message?.contains("email address is already in use", ignoreCase = true) == true ||
                    e.message?.contains("email-already-in-use", ignoreCase = true) == true ->
                    "This email already has an account. Sign in, or use Google if that is how you registered."
                e.message?.contains("weak password", ignoreCase = true) == true ->
                    "Choose a password with at least 6 characters."
                else -> e.message ?: "Could not create account. Check your connection and try again."
            }
            _authState.value = AuthState.Error(message)
            Result.failure(IllegalStateException(message, e))
        }
    }

    suspend fun signInWithEmailPassword(
        email: String,
        password: String
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        _authState.value = AuthState.Loading
        try {
            val cleanEmail = email.trim()
            val auth = firebaseAuth
                ?: throw IllegalStateException("Firebase Authentication is not initialized. Check google-services.json.")
            val authResult = auth.signInWithEmailAndPassword(cleanEmail, password).await()
            val fbUser = authResult.user ?: throw Exception("No matching account was found.")
            val profile = UserProfile(
                uid = fbUser.uid,
                displayName = fbUser.displayName ?: fbUser.email?.substringBefore("@") ?: "Health User",
                email = fbUser.email ?: cleanEmail,
                photoUrl = fbUser.photoUrl?.toString(),
                provider = "password"
            )

            completeAuthentication(profile)
        } catch (e: Exception) {
            val message = when {
                e.message?.contains("invalid-credential", ignoreCase = true) == true ||
                    e.message?.contains("supplied auth credential", ignoreCase = true) == true ||
                    e.message?.contains("wrong-password", ignoreCase = true) == true ||
                    e.message?.contains("no user record", ignoreCase = true) == true ->
                    "Email or password did not match. If this account was created with Google, use Continue with Google."
                else -> e.message ?: "Sign in failed. Check your email and password."
            }
            _authState.value = AuthState.Error(message)
            Result.failure(IllegalStateException(message, e))
        }
    }

    private suspend fun completeAuthentication(profile: UserProfile): Result<UserProfile> {
        saveSession(profile)
        _authState.value = AuthState.Authenticated(profile)
        authIoScope.launch {
            try {
                withTimeout(5_000L) { firestoreSync.syncUserProfile(profile) }
            } catch (e: Exception) {
                Log.w("AuthManager", "Profile cloud sync failed (${e.javaClass.simpleName}); sign-in remains active.")
            }
        }
        return Result.success(profile)
    }

    fun clearAuthError() {
        if (_authState.value is AuthState.Error) _authState.value = AuthState.Idle
    }

    private fun saveSession(profile: UserProfile) {
        prefs.edit()
            .putString("user_uid", profile.uid)
            .putString("user_email", profile.email)
            .putString("user_name", profile.displayName)
            .putString("user_photo", profile.photoUrl)
            .apply()
    }

    fun signOut() {
        try {
            firebaseAuth?.signOut()
        } catch (e: Exception) {
            Log.w("AuthManager", "Sign out error: ${e.message}")
        }
        firestoreSync.removeListeners()
        prefs.edit().clear().apply()
        _authState.value = AuthState.Idle
    }
}
