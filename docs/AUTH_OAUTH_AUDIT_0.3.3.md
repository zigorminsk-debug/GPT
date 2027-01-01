# GPT Mobile 0.3.3 — OAuth repair and audit notes

Date: 2027-01-01

## Scope

This change is isolated on `fix/oauth-single-callback-0.3.3`. The existing `main` branch is intentionally not overwritten; it remains the rollback baseline until the new branch has passed CI and real-device acceptance.

## Confirmed defects in the previous main branch

1. The Android package metadata still declared `versionName = 0.3.1` and `versionCode = 4`, so a new APK could look like the old installation.
2. The loopback OAuth listener returned a normal HTML `200 OK` response after receiving the callback. That left Chrome Custom Tab visible and did not explicitly route the user back to the app.
3. The previous PR branch attempted an `intent://` redirect but its HTTP header string contained escaped backslash characters instead of actual CRLF delimiters. Such a response is not a valid HTTP header block.
4. The manifest on main had no VIEW intent filter for the OAuth return URI.
5. The emulator step used `continue-on-error: true`, so a failed emulator launch could still leave the overall workflow green. That suppression has been removed.

## Changes in this branch

- Bumped app metadata to versionName `0.3.3`, versionCode `6`.
- Registered the explicit `gptmobile://auth-complete` destination in AndroidManifest.xml.
- Changed MainActivity launch mode to `singleTask` so the OAuth return is delivered to the existing task instead of creating a second activity stack.
- Changed the loopback callback response to HTTP 302 with actual CRLF separators and a no-store cache policy. The Location header uses an explicit Android intent URI targeting package `app.gptmobile`.
- Kept the callback listener filtering browser resource requests; only `/auth/callback` completes the OAuth wait.
- Kept the existing OAuth state, PKCE verifier/challenge, nonce, token exchange, and ID-token signature/issuer/audience/expiry validation.
- Added comments beside the non-obvious callback/redirect behavior.
- Made emulator launch failures fail the workflow and added an assertion for versionCode/versionName.

## Security and behavior notes

- The callback listener remains bound to `127.0.0.1` on an ephemeral port and is active only during an explicit sign-in.
- The OAuth `state` check still occurs before token exchange. The ID token is still validated before credentials are persisted.
- The intent filter is deliberately limited to scheme `gptmobile` and host `auth-complete`.
- No secrets, signing material, access tokens, or refresh tokens are added to source control by this change.
- The project uses an existing app-specific OAuth registration/client ID flow. This patch does not change the provider's registration policy or guarantee that the provider grants every requested scope.

## Verification status

Automated CI is required to verify Kotlin compilation, APK packaging, emulator installation, app launch, and the declared version. A successful emulator smoke test does **not** prove that an actual OpenAI sign-in completes: that requires a real account, browser, network route, and device.

Real-device acceptance checklist:

1. Install the signed 0.3.3 APK over the prior signed build; confirm Android accepts the update without uninstalling.
2. Tap “Продолжить с ChatGPT” once.
3. Complete the provider login and consent once.
4. Confirm the browser returns to GPT Mobile automatically and the browser toolbar is no longer left in front.
5. Confirm the account appears once and models load without another login.
6. Force-stop and reopen the app; confirm the saved account is still present and no login starts automatically.
7. Repeat with the user's normal network/VPN route and confirm no callback timeout or duplicate authorization.

## Rollback

Do not merge this branch until CI and the real-device checklist pass. The original `main` branch is preserved and can be used to rebuild the previous baseline. If the redirect behavior fails on a target browser, revert the OAuth callback/manifest changes together rather than shipping a partial fix.
