# Android release signing

The upload keystore is a private credential. Never commit the `.jks` file, its password, or its Base64 contents to this repository.

## GitHub Actions secrets

In the repository, open **Settings → Secrets and variables → Actions** and add:

- `ANDROID_KEYSTORE_BASE64`: the complete one-line Base64 text from the private keystore bundle.
- `ANDROID_KEYSTORE_PASSWORD`: keystore password.
- `ANDROID_KEY_ALIAS`: `gpt-mobile-upload`.
- `ANDROID_KEY_PASSWORD`: key password.

Then open **Actions → Android APK → Run workflow**. When all four secrets are present, the workflow uploads both the debug APK and the persistently signed release APK (`GPT-Mobile-release-signed`).

Keep at least two secure backups of the original keystore. Losing it prevents future updates signed with the same application ID. Do not rotate or regenerate it after publishing the first release APK.

The debug APK is not suitable for stable over-the-top updates across separate CI runs. Use the signed release APK for installs that must be updatable by later signed releases.
