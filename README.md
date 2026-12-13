<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/02c9eb44-5cb6-4ca0-a717-e4098e45b2af

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Run the app on an emulator or physical device
5. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.

## Configure the free AI features

HealthMind uses Firebase AI Logic with the Gemini Developer API. The Android app does not call Google AI Studio directly and does not need a Gemini API key in `.env`.

1. In Firebase Console, open **AI Logic** and enable **Gemini Developer API** for the same Firebase project used by `app/google-services.json`. The `gemini-3.8-flash` model supports the Gemini Developer API free tier.
2. Debug builds use Firebase App Check's debug provider. In the debug APK, open **Profile → App Check debug token**, tap **Generate / refresh token**, then copy and register it under **App Check → Apps → Manage debug tokens** in Firebase Console. Do not share or commit this token. Android Studio Logcat can also show it.
3. For a production build, use the Play Integrity provider and register the production app in Firebase App Check. Do not distribute a debug APK as a production app.

Firebase AI Logic requests use the Firebase project configuration and App Check. Putting a Google AI Studio key in `.env` does not configure this Firebase SDK.
