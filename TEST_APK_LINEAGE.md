# NOVA permanent Test APK
- Package: `com.nova.translator.test`.
- Certificate SHA-256: `4155d6f5b6880f54afd436fdb61c9bb8cc767b2b3915366cf1187d51667bf5ee`.
- Retain existing owned signing key in the existing GitHub Actions secrets. Never generate a new key for an update or expose the key.
- Launcher: NOVA Test. Feed: `nova-test-latest`; fixed asset `NOVA-Test.apk` plus signed-package SHA-256 metadata `update.json`.
- Every Test update must increment versionCode, preserve package and cert, and use a versioned immutable prerelease link; keep canonical feed synchronized after verification.
- Play/normal package `com.nova.translator` and existing `nova-android-latest` release are untouched. A fresh Test install can coexist; local data is separate.
- Do not submit Play changes without separate explicit user authorization.
