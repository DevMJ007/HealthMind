package com.example.ui

import android.app.Application
import android.content.Context
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.AuthManager
import com.example.auth.AuthState
import com.example.data.repository.HealthRepository
import com.example.domain.model.EmergencyContact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class AuthMode {
    SIGN_IN,
    SIGN_UP
}

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val name: String = "",
    val password: String = "",
    val selectedGoals: Set<String> = setOf("Heart & Vitals", "Sleep & Recovery"),
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val emergencyContactRelation: String = "Family",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

class AuthViewModel(
    application: Application,
    val authManager: AuthManager = AuthManager(application),
    val repository: HealthRepository = HealthRepository(application)
) : AndroidViewModel(application) {

    private val setupPrefs =
        application.getSharedPreferences("healthmind_user_setup_prefs", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    val authState: StateFlow<AuthState> = authManager.authState

    fun setMode(mode: AuthMode) {
        _uiState.update { it.copy(mode = mode, errorMessage = null) }
    }

    fun onEmailChange(email: String) {
        _uiState.update { it.copy(email = email, errorMessage = null) }
    }

    fun onNameChange(name: String) {
        _uiState.update { it.copy(name = name, errorMessage = null) }
    }

    fun onPasswordChange(password: String) {
        _uiState.update { it.copy(password = password, errorMessage = null) }
    }

    fun onEmergencyContactNameChange(name: String) {
        _uiState.update { it.copy(emergencyContactName = name) }
    }

    fun onEmergencyContactPhoneChange(phone: String) {
        _uiState.update { it.copy(emergencyContactPhone = phone) }
    }

    fun onEmergencyContactRelationChange(relation: String) {
        _uiState.update { it.copy(emergencyContactRelation = relation) }
    }

    fun toggleHealthGoal(goal: String) {
        val current = _uiState.value.selectedGoals
        val updated = if (current.contains(goal)) current - goal else current + goal
        _uiState.update { it.copy(selectedGoals = updated) }
    }

    fun signInWithGoogle(activity: android.app.Activity) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authManager.signInWithGoogle(activity)
            if (result.isSuccess) {
                val profile = result.getOrNull()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = "Signed in as ${profile?.displayName}"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message ?: "Google Sign-In failed"
                    )
                }
            }
        }
    }

    fun submitEmailForm() {
        val state = _uiState.value
        val cleanEmail = state.email.trim()
        if (cleanEmail.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter an email address.") }
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid email address.") }
            return
        }
        if (state.password.length < 6) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.") }
            return
        }
        if (state.mode == AuthMode.SIGN_UP && state.name.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your name to create an account.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            val result = if (state.mode == AuthMode.SIGN_UP) {
                authManager.createAccountWithEmailPassword(
                    email = cleanEmail,
                    password = state.password,
                    name = state.name
                )
            } else {
                authManager.signInWithEmailPassword(
                    email = cleanEmail,
                    password = state.password
                )
            }

            if (result.isSuccess) {
                if (state.mode == AuthMode.SIGN_UP) {
                    saveSignupSetup(state)
                }

                if (
                    state.mode == AuthMode.SIGN_UP &&
                    state.emergencyContactName.isNotBlank() &&
                    state.emergencyContactPhone.isNotBlank()
                ) {
                    repository.addContact(
                        EmergencyContact(
                            id = UUID.randomUUID().toString(),
                            name = state.emergencyContactName.trim(),
                            phone = state.emergencyContactPhone.trim(),
                            relationship = state.emergencyContactRelation,
                            isPrimary = true
                        )
                    )
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = if (state.mode == AuthMode.SIGN_UP) "Account created successfully!" else "Signed in successfully!"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message ?: "Authentication failed."
                    )
                }
            }
        }
    }

    private fun saveSignupSetup(state: AuthUiState) {
        setupPrefs.edit()
            .putStringSet("health_goals", state.selectedGoals)
            .putString("emergency_contact_name", state.emergencyContactName.trim())
            .putString("emergency_contact_phone", state.emergencyContactPhone.trim())
            .putString("emergency_contact_relation", state.emergencyContactRelation.trim())
            .apply()
    }

    fun signOut() {
        authManager.signOut()
        _uiState.value = AuthUiState()
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissSuccess() {
        _uiState.update { it.copy(successMessage = null) }
    }
}
