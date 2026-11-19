package com.example.ui.screens

import androidx.compose.runtime.*
import com.example.healthconnect.OnboardingStep
import com.example.healthconnect.PermissionStepStatus
import com.example.ui.HealthMindViewModel

@Composable
fun HealthConnectOnboardingScreen(
    viewModel: HealthMindViewModel,
    onComplete: () -> Unit,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier
) {
    val bridge = viewModel.healthConnectBridge
    val onboardingStep by bridge.onboardingStep.collectAsState()

    fun finishFlow() {
        bridge.completeOnboarding()
        onComplete()
    }

    when (onboardingStep) {
        OnboardingStep.WELCOME -> WelcomeOnboardingScreen(
            onContinue = {
                bridge.recordStepStatus(OnboardingStep.WELCOME, PermissionStepStatus.GRANTED)
                bridge.advanceOnboardingStep()
            },
            onSkip = {
                bridge.recordStepStatus(OnboardingStep.WELCOME, PermissionStepStatus.SKIPPED)
                finishFlow()
            }
        )

        OnboardingStep.HEALTH_CONNECT -> HealthConnectOnboardingStep(
            bridge = bridge,
            viewModel = viewModel,
            onContinue = {
                bridge.recordStepStatus(OnboardingStep.HEALTH_CONNECT, PermissionStepStatus.GRANTED)
                bridge.advanceOnboardingStep()
            },
            onSkip = {
                bridge.recordStepStatus(OnboardingStep.HEALTH_CONNECT, PermissionStepStatus.SKIPPED)
                bridge.advanceOnboardingStep()
            }
        )

        OnboardingStep.NOTIFICATIONS -> NotificationsOnboardingStep(
            onContinue = {
                bridge.recordStepStatus(OnboardingStep.NOTIFICATIONS, PermissionStepStatus.GRANTED)
                bridge.advanceOnboardingStep()
            },
            onSkip = {
                bridge.recordStepStatus(OnboardingStep.NOTIFICATIONS, PermissionStepStatus.SKIPPED)
                bridge.advanceOnboardingStep()
            }
        )

        OnboardingStep.LOCATION -> LocationOnboardingStep(
            onContinue = {
                bridge.recordStepStatus(OnboardingStep.LOCATION, PermissionStepStatus.GRANTED)
                finishFlow()
            },
            onSkip = {
                bridge.recordStepStatus(OnboardingStep.LOCATION, PermissionStepStatus.SKIPPED)
                finishFlow()
            }
        )

        OnboardingStep.FINISHED -> OnboardingFinishedScreen(onComplete = onComplete)
    }
}
