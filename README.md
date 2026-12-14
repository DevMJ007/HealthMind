# HealthMind AI

HealthMind AI is an Android health and wellness companion that brings personal health records, activity trends, AI-supported guidance, medical report insights, and emergency messaging together in one app.

The app is designed to help people understand their own wellness information over time. It is an informational tool and does not diagnose conditions or replace professional medical care.

## What the project does

- **Health dashboard and trends:** View activity and health metrics across daily, weekly, and monthly periods.
- **Health data integration:** Read supported records from Android Health Connect when the user grants permission. Available data depends on the connected device and the apps that write to Health Connect.
- **Manual health logging:** Add personal measurements and wellness entries to build a more complete health history.
- **AI health assistant:** Ask general wellness questions and get responses informed by health information recorded in the app.
- **Medical report insights:** Select a report or image for AI-assisted analysis and review extracted health information in the app.
- **Emergency contacts and SOS:** Prepare an emergency alert with the user's location for SMS. The user reviews and sends the message in their SMS app.
- **Personal health history:** Keep records and chat history available on the device, with account-based cloud sync where configured and connected.

## How it works

The Android interface sends user actions to app state and repository layers. Health data can come from manual entries or Health Connect. The app stores data locally and synchronizes account data with Firebase when available. AI requests use Firebase AI Logic, while SOS uses Android location and messaging features.

```mermaid
flowchart LR
    U[User] --> UI[Jetpack Compose screens]
    UI --> VM[ViewModels]
    VM --> R[Repositories and domain logic]
    R --> DB[(Room local database)]
    R <--> HC[Android Health Connect]
    R <--> FB[Firebase Auth and Firestore]
    VM --> AI[Firebase AI Logic]
    VM --> SOS[Android location and SMS composer]
```

## Technology

- **Platform:** Android
- **Language:** Kotlin
- **UI:** Jetpack Compose and Material 3
- **Architecture:** MVVM with repositories, coroutines, and `StateFlow`
- **Local storage:** Room
- **Health records:** Android Health Connect
- **Cloud services:** Firebase Authentication and Cloud Firestore
- **AI:** Firebase AI Logic with Gemini
- **Emergency features:** Android location services and SMS intents
