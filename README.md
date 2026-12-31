# GPT Mobile

An independent Android client prototype built with Kotlin and Jetpack Compose.

## Current implementation

- Native Android chat shell (dark theme).
- Open-source **Sign in with ChatGPT** authorization flow.
- OAuth authorization is opened in the system browser, not an embedded WebView.
- Loopback callback on `127.0.0.1`, PKCE S256, state and nonce checks.
- ID-token signature and claims validation against OpenAI's published JWKS.
- Encrypted local storage for account tokens using AndroidX Security Crypto.
- Android APK debug build via GitHub Actions.

## Important scope and limitations

This app is not an official OpenAI app. Sign in with ChatGPT is separate from signing in to the ChatGPT website inside a WebView. The open-source plan-usage flow authorizes eligible Responses API requests; it does **not** expose ChatGPT conversation history, memory, custom GPTs, or every feature of the official ChatGPT app.

The current commit implements the sign-in foundation only. Sending prompts, model discovery, token refresh, conversation persistence, voice, file uploads, and image generation are not yet implemented. Do not treat the current build as a finished ChatGPT client.

## Build

Open the repository in Android Studio or run:

```bash
gradle :app:assembleDebug
```

GitHub Actions uploads the debug APK as the `GPT-Mobile-debug` artifact after each push to `main`.

## Security notes

- OAuth uses a fresh state, nonce, and PKCE verifier for each attempt.
- The app stores the issued dynamic client ID and credentials locally using encrypted preferences.
- Tokens must never be logged, committed, or sent to a third party.
- The app requests the ChatGPT plan-use scopes explicitly; the user can decline them.
- Use only the public Responses API endpoint for plan-authorized inference.

## Official documentation

- [Sign in with ChatGPT — open-source usage](https://developers.openai.com/siwc/token-sharing-open-source)
- [Registration and sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
- [Models and inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)
- [Android/iOS OAuth guidance](https://developers.openai.com/siwc/native-mobile)
