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
- Later: live listening/translation for supported playback setups, TV audio routing, and optional lip synchronization.

## MVP scope

The first practical milestone is **offline-capable audio translation from a user-provided media file**:

1. Import a supported local video/audio file.
2. Extract audio with FFmpeg.
3. Transcribe speech with a locally runnable Whisper implementation.
4. Translate segments into Turkish with a free/local translation model.
5. Generate Turkish speech with an open-source TTS engine.
6. Export a timestamped MP3/WAV track and subtitle/transcript file.

URL and title-based source discovery will be added through lawful, accessible sources. A title or platform name does not guarantee that NOVA can retrieve the film. Subscription services may use DRM and restrict extraction; NOVA will not bypass DRM, paywalls, access controls, or platform restrictions. In those cases, the user must provide media they are authorized to process, or NOVA can use a permitted source/track.

## Proposed technical direction

| Area | Candidate |
|---|---|
| Android app | Kotlin |
| Audio/video processing | FFmpeg |
| Speech recognition | whisper.cpp |
| Translation | Open-source/local translation models |
| Turkish speech | Piper or another compatible open-source TTS engine |
| Speaker separation | Evaluate open-source diarization options |
| Output | MP3, WAV, SRT/VTT |

These are candidate components, not claims that every feature is already implemented. Model size, Android compatibility, device performance, and licenses must be validated before integration.

## Cost and privacy rules

- No paid API, subscription, or credit-based service is required by design.
- No paid service may be enabled automatically.
- Prefer on-device processing where practical.
- If an optional hosted/free-tier service is ever proposed, disclose its limits and data handling first.
- Do not upload users' media without their clear consent.

## Development milestones

- [ ] Repository and Android project foundation
- [ ] Media import and FFmpeg audio extraction
- [ ] Speech recognition and timestamped segments
- [ ] Turkish translation
- [ ] Turkish TTS and audio export
- [ ] Speaker-aware voice assignment
- [ ] Legal source discovery by URL/title
- [ ] Live translation and supported TV audio workflows

## Current status

This repository is the project starting point. Features above are goals until implemented, tested, and documented. The first deliverable is a working Android MVP that imports a permitted media file and exports a Turkish audio track.

## License

No project license has been selected yet. Third-party models, runtimes, and codecs may have separate licenses; review and document them before distribution.
