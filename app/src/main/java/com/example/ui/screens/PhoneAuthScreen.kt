package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.PhoneAuthState
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.delay

data class CountryCode(val name: String, val code: String)

val SUPPORTED_COUNTRIES = listOf(
    CountryCode("India", "+91"),
    CountryCode("United States", "+1"),
    CountryCode("United Kingdom", "+44"),
    CountryCode("Australia", "+61"),
    CountryCode("United Arab Emirates", "+971"),
    CountryCode("Singapore", "+65"),
    CountryCode("Germany", "+49"),
    CountryCode("Canada", "+1"),
    CountryCode("South Africa", "+27"),
    CountryCode("Nepal", "+977")
)

@Composable
fun findActivity(): Activity? {
    var context = LocalContext.current
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/**
 * Phone-number sign-up/login flow:
 * Step 1: country code + number entry, formatted preview, Send OTP.
 * Step 2: 6-digit OTP entry, paste-friendly, resend countdown, change number.
 * All delivery/verification outcomes come from Firebase Phone Auth — never faked.
 */
@Composable
fun PhoneAuthScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    val phoneState by viewModel.authManager.phoneAuthState.collectAsState()
    val activity = findActivity()

    var selectedCountry by remember { mutableStateOf(SUPPORTED_COUNTRIES.first()) }
    var countryMenuOpen by remember { mutableStateOf(false) }
    var phoneNumber by remember { mutableStateOf("") }
    var otpValues by remember { mutableStateOf(List(6) { "" }) }
    var resendCountdown by remember { mutableIntStateOf(0) }

    // Countdown for resend availability
    LaunchedEffect(phoneState) {
        if (phoneState is PhoneAuthState.CodeSent) {
            resendCountdown = 60
            while (resendCountdown > 0) {
                delay(1000L)
                resendCountdown--
            }
        }
    }

    val digitsOnly = phoneNumber.filter { it.isDigit() }
    val fullNumber = "${selectedCountry.code}$digitsOnly"
    val isPhoneValid = digitsOnly.length in 7..12

    fun backToNumberEntry() {
        viewModel.resetPhoneAuthState()
        otpValues = List(6) { "" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (phoneState is PhoneAuthState.CodeSent) backToNumberEntry() else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Continue with Phone",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        when (val state = phoneState) {
            is PhoneAuthState.CodeSent -> {
                Text(
                    text = "Enter verification code",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "We sent a 6-digit code via SMS to ${state.phoneNumberE164}. Standard message rates may apply.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val focusRequesters = remember { List(6) { FocusRequester() } }
                    otpValues.forEachIndexed { index, value ->
                        OutlinedTextField(
                            value = value,
                            onValueChange = { input ->
                                val digit = input.filter { it.isDigit() }.takeLast(1)
                                val newOtp = otpValues.toMutableList()
                                newOtp[index] = digit
                                otpValues = newOtp
                                if (digit.isNotEmpty() && index < 5) {
                                    focusRequesters[index + 1].requestFocus()
                                }
                                // Auto-verify when all six digits are present
                                if (newOtp.all { it.isNotEmpty() }) {
                                    viewModel.verifyPhoneOtp(newOtp.joinToString(""))
                                }
                            },
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            ),
                            singleLine = true,
                            enabled = state !is PhoneAuthState.VerifyingOtp,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequesters[index])
                                .testTag("otp_box_$index")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = { viewModel.verifyPhoneOtp(otpValues.joinToString("")) },
                    enabled = otpValues.all { it.isNotEmpty() } && phoneState !is PhoneAuthState.VerifyingOtp,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("verify_otp_button")
                ) {
                    if (phoneState is PhoneAuthState.VerifyingOtp) {
                        CircularProgressIndicator(color = WarmSurface, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else {
                        Text("Verify and Continue", fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { backToNumberEntry() }) {
                        Text("Change number", color = PrimaryTerracotta)
                    }
                    if (resendCountdown > 0) {
                        Text(
                            text = "Resend code in ${resendCountdown}s",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextTertiary
                        )
                    } else {
                        TextButton(onClick = { activity?.let { viewModel.resendPhoneVerification(it) } }) {
                            Text("Resend code", color = PrimaryTerracotta, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            else -> {
                Text(
                    text = "Enter your phone number",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "We will send a one-time verification code by SMS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Country code selector
                Box {
                    OutlinedButton(
                        onClick = { countryMenuOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${selectedCountry.name} (${selectedCountry.code})",
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text("▾", color = TextSecondary)
                    }
                    DropdownMenu(expanded = countryMenuOpen, onDismissRequest = { countryMenuOpen = false }) {
                        SUPPORTED_COUNTRIES.forEach { country ->
                            DropdownMenuItem(
                                text = { Text("${country.name} (${country.code})") },
                                onClick = {
                                    selectedCountry = country
                                    countryMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = phoneNumber,
                    onValueChange = { input ->
                        phoneNumber = input.filter { it.isDigit() }.take(12)
                    },
                    label = { Text("Phone number") },
                    prefix = { Text("${selectedCountry.code} ", color = TextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phone_number_input")
                )

                if (digitsOnly.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "We will verify: $fullNumber",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isPhoneValid) HealthSuccess else HealthDanger
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = { activity?.let { viewModel.startPhoneVerification(it, fullNumber) } },
                    enabled = isPhoneValid && phoneState !is PhoneAuthState.SendingCode,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("send_otp_button")
                ) {
                    if (phoneState is PhoneAuthState.SendingCode) {
                        CircularProgressIndicator(color = WarmSurface, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else {
                        Text("Send verification code", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (phoneState is PhoneAuthState.Failure) {
            Spacer(modifier = Modifier.height(16.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = HealthDanger.copy(alpha = 0.08f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = (phoneState as PhoneAuthState.Failure).message,
                    style = MaterialTheme.typography.bodySmall,
                    color = HealthDanger,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Verification is handled by Firebase Authentication. If no SMS arrives, check the number, your network signal, and try resending after the countdown.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}