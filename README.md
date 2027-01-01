# GPT Mobile

An independent Android client prototype using Kotlin and Jetpack Compose.

## Implemented

- Native Android chat interface with dark theme.
- OpenAI Sign in with ChatGPT for open-source clients.
- OAuth authorization in the system browser with PKCE, state and nonce.
- Loopback callback on `127.0.0.1` using the fixed `/auth/callback` path.
- After authorization the loopback page returns the browser straight into the app
  (HTTP 302 to an Android intent), so the sign-in Custom Tab does not linger on screen.
- Reauthorization sends `id_token_hint`/`login_hint`, so returning sign-ins skip
  account selection and consent per the SIWC spec.
- A pending sign-in can be cancelled from the app while waiting in the browser.
- ID-token signature, issuer, audience, expiry and nonce validation.
- Encrypted local storage for OAuth credentials.
- Rotating refresh-token support and remote session revocation on sign-out.
- Account connection status and account sign-out.
- Account-specific model discovery from `GET /v1/models`.
- Streaming text responses from `POST /v1/responses`.
- `store: false` and `stream: true` on inference requests.
- GitHub Actions debug APK build.

## Important limitations

This is not an official OpenAI app. Sign in with ChatGPT plan usage is available for eligible open-source/local apps and eligible Plus/Pro users who grant the separate plan-usage permission. It does not expose ChatGPT conversation history, memory, custom GPTs, or all features of the official ChatGPT app.

Current app supports text chat and model selection. Conversation persistence, multiple chat threads, image generation, file upload, voice/realtime, tools, and full multimodal support are not implemented yet.

## Build

Open in Android Studio or run:

```bash
gradle :app:assembleDebug
```

GitHub Actions uploads the debug APK as the `GPT-Mobile-debug` artifact after each push to `main`.

## Security

- OAuth uses fresh PKCE, state, and nonce values per authorization.
- Access, refresh and ID tokens are stored in AndroidX encrypted preferences.
- Refresh-token rotation is persisted after successful renewal.
- Sign-out attempts remote refresh-token revocation and clears local credentials.
- Tokens are never written to source control or app logs.
- Inference uses only the public Responses API endpoint with `store: false`.

## Official documentation

- [Open-source Sign in with ChatGPT overview](https://developers.openai.com/siwc/token-sharing-open-source)
- [Registration and sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
- [Accounts and sessions](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions)
- [Models and inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)
- [Native mobile sign-in guidance](https://developers.openai.com/siwc/native-mobile)
