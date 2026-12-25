# NOVA

**NOVA — AI Video Translation & Voice Engine**

NOVA is an Android-first project that helps users understand video content in Turkish by generating a Turkish voice track from media they are legally able to access.

> Project principle: prioritize free and open-source components. Never call a paid API or incur usage charges without explicit user approval.

## Product goals

- Accept a video URL, a film/series title plus platform, or a user-selected media file.
- Identify accessible source media and available Turkish audio/subtitle tracks.
- Transcribe speech, preserve timestamps, and translate dialogue into Turkish.
- Detect and track speakers so different characters can receive distinct Turkish voices.
- Generate synchronized Turkish audio as MP3/WAV.

## MVP scope

Import permitted media, extract audio, transcribe, translate to Turkish, generate speech, and export synchronized audio/subtitles. Subscription services may use DRM and restrict extraction; NOVA will not bypass DRM, paywalls, access controls, or platform restrictions.

## Stable Android identity and updates

- Application ID is permanently com.nova.translator. Do not change it for normal updates.
- All installable releases must be signed with the same private release keystore.
- Never commit the keystore, passwords, API keys, or signing material to this repository.
- Internet APK and update.json are published to the fixed nova-android-latest GitHub release tag using the manual main workflow publish flag.
- The in-app updater checks the fixed channel, validates APK SHA-256, package, signing certificate and strictly higher versionCode before offering Android installation. Play builds (-PNOVA_PLAY_BUILD=true) must update through Play instead.
- Increase NOVA_VERSION_CODE for every release; it must always be higher than the previous release.

### One-time GitHub signing setup

Create one private Android release keystore, keep a secure offline backup, and configure these repository Actions secrets under Settings → Secrets and variables → Actions:

- NOVA_KEYSTORE_BASE64: Base64-encoded keystore file contents
- NOVA_KEYSTORE_PASSWORD: keystore password
- NOVA_KEY_ALIAS: key alias
- NOVA_KEY_PASSWORD: key password

Optional Actions variable:
- NOVA_VERSION_CODE: monotonically increasing integer; default is 12

Do not regenerate or replace this keystore for future updates. If it is lost, existing installations cannot receive normally signed in-place updates.

### First-install compatibility warning

Earlier GitHub Actions debug APKs were signed with temporary runner debug keys. A release signed with the permanent key will not update those debug installs in place. For the first transition only, uninstall the old debug build and install the first permanent-key release. Back up app data first; uninstalling may erase it. After that transition, future releases signed with the same keystore can update in place.

## Cost and privacy rules

- No paid API, subscription, or credit-based service is required by design.
- No paid service may be enabled automatically.
- Prefer on-device processing where practical.
- Do not upload users' media without their clear consent.

## Current implementation status

The repository contains the Android project foundation, local media picker, file metadata display, and an initial GitHub Releases update-checking screen. Speech recognition, translation, speaker separation, Turkish TTS, and synchronized export remain to be implemented and tested.

## License

No project license has been selected yet. Third-party models, runtimes, and codecs may have separate licenses; review and document them before distribution.
