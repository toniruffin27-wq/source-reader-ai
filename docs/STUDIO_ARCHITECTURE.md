# Studio TTS architecture

## Audio and document pipeline

```mermaid
flowchart LR
    A[Paste / URL / PDF / EPUB / DOCX / OCR] --> B[Deterministic cleaner]
    B --> C[Stable block segmenter]
    C --> D[Character and dialogue attribution]
    D --> E[Pronunciation and prosody pass]
    E --> F[Voice router]
    F --> G[Open endpoint or local TTS]
    G --> H[Timestamp aligner]
    H --> I[Audio cache]
    I --> J[Media3 player and follow-along UI]
    J --> K[Bookmarks / queue / clips / sleep timer]
```

## Data schemas

```text
Document {
  id, title, source, text, language, url,
  blocks: Block[], characterMappings: CharacterMapping[],
  pronunciationRules: PronunciationRule[], bookmark, annotations
}

Block {
  id, kind, text, startOffset, endOffset,
  headingLevel, chapterId, sentenceId
}

VoiceProfile {
  id, name, language, accent, timbre, pace,
  emotionalRange, providerId, providerVoiceId, offline
}

CharacterMapping { characterName, voiceProfileId }
PronunciationRule { id, pattern, replacement, isRegex, scope }
PlaybackState {
  documentId, blockId, offset, speed, isPlaying,
  sleepMinutes, queueIndex
}
```

## Voice module contract

`VoiceProvider` exposes catalog metadata and synthesis. `CloudSpeechProvider` is provider-neutral; `OpenEndpointProvider` sends text and voice settings to a user-configured HTTP endpoint. Android TTS remains the local fallback. `VoiceRouter` can register, replace, or remove modules and falls back to an available provider.

## Starter implementation

- `model/StudioModels.kt`: document/block, voice, character, pronunciation, and playback schemas.
- `data/DocumentCleaner.kt`: deterministic reader cleanup and pronunciation normalization.
- `data/StableBlockSegmenter.kt`: stable paragraph, heading, footnote, and dialogue blocks.
- `voice/VoiceProvider.kt` and `voice/VoiceRouter.kt`: catalog, routing, and fallback.
- `playback/TimestampAligner.kt`: character timestamps into word spans.
- `playback/PlayerController.kt`: bounded 0.25x–4.0x speed, seek, skip, and state.
- `playback/ReaderPlaybackService.kt`: Media3 background session.

## Quotas and fallback

The API applies bearer authentication, request-size limits, per-minute limits, and optional daily character limits. All provider credentials remain server-side. Android TTS works without any endpoint. Open endpoints can be local, LAN, or HTTPS; HTTP is restricted to the Android emulator host.

The configured voice endpoint accepts JSON containing `text`, `model_id`, `voice_id`, and optional `voice_profile_prompt`; respond with JSON containing base64 `audio_base64`, optional character-level `alignment`, and `content_type`. The optional voice catalog endpoint returns `{ "voices": [{ "voice_id", "name", "labels": { "language", "accent", "timbre", "pace", "emotional_range" } }] }`. The default daily character limit is disabled; minute/request limits are abuse guardrails and can be configured.

## Test coverage

Unit tests cover messy PDF-style page numbering and line wraps, stable offsets, named dialogue, and scrubbing at 3x–4x. Real-device tests should verify 4x scrubbing, Media3 notifications, and Android TTS range callbacks.
