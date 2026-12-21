# Source Reader AI architecture

Source Reader AI is a Kotlin/Jetpack Compose Android application with a small optional Node.js API. It uses an original Deep Sunset Gold visual system and is free of paid tiers and proprietary voice-brand dependencies.

## Module layout

```text
app/src/main/java/ai/sourcereader/app/
  MainActivity.kt                  Compose entry point
  model/ReaderDocument.kt           Document, annotation, speech, and search models
  data/DocumentImporter.kt          SAF, PDF, EPUB, DOCX, HTML, URL, camera OCR
  data/DocumentCleaner.kt           Reader-mode cleanup, chapters, sentences, speech text
  data/ReaderStore.kt               Device-private library and settings persistence
  data/ReaderApi.kt                 Authenticated API client
  data/AudioCache.kt                Bounded, persistent audio cache
  data/SpeechChunker.kt             Chapter-sized TTS chunks and dialogue attribution
  voice/VoiceProvider.kt            Voice provider and voice-design interfaces
  voice/AndroidTtsProvider.kt       Offline-capable system TTS and range callbacks
  voice/OpenEndpointProvider.kt     Open/self-hosted TTS adapter
  playback/ReaderPlaybackService.kt Media3 session and background media notification
  ui/SourceReaderApp.kt             State, navigation, provider orchestration
  ui/ReaderScreens.kt               Library, discover, reader, and settings screens
  ui/ReaderDialogs.kt               Import, voice, character, and note dialogs
app/src/test/                       Cleaner and speech-chunking unit tests
server/
  index.mjs                        Token-authenticated API and search/TTS connectors
  .env.example                     Provider-key and quota schema
  voice-presets.example.json       Example narrator presets
  test/server.test.mjs              Node built-in test suite
```

## Data flow

1. A local file, pasted text, HTTPS URL, or camera image passes through `DocumentImporter`; cleanup normalizes line breaks and strips page chrome. Numeric citations can be kept or removed in Settings.
2. `ReaderStore` writes documents, bookmarks, annotations, speaker assignments, and user preferences to app-private storage. It never sends imported files to the server automatically.
3. Playback defaults to Android `TextToSpeech`. The app chunks long passages, applies local pronunciation aliases, and uses TTS range callbacks for word highlighting. Dialogue lines in `Name: text` form can use per-character local voices.
4. If configured, `OpenEndpointProvider` asks the server for timestamped audio. The server owns endpoint credentials, enforces bearer-token, request-size, per-minute, and daily-character limits, and returns audio plus alignment. Media3 plays/caches the audio and exposes background controls.
5. Discovery calls the server's fixed connectors for Crossref, OpenAlex, Semantic Scholar, arXiv, optional SerpAPI Google Scholar results, and optional Tavily web results. Search results retain source, citation, DOI, and abstract metadata. When structured Scholar search is not configured, a direct Scholar search result opens in a browser.

## Provider contract

`VoiceProvider` lists voices; `CloudSpeechProvider` additionally synthesizes text into audio/alignment; `VoiceDesignProvider` is an explicit capability hook. `VoiceRegistry` indexes providers by ID, so a future Piper/Kokoro/ONNX adapter can be added without changing document or screen models. Android TTS is the fallback when the cloud endpoint is absent, rate-limited, or unavailable. The MVP's voice-design button stays disabled until a provider implements a consent-aware creation endpoint.

## API contract

| Route | Auth | Purpose |
|---|---|---|
| `GET /health` | none | Minimal liveness check |
| `GET /api/voices` | bearer | Provider voices and server-configured presets |
| `POST /api/tts` | bearer | Timestamped audio; JSON includes `text`, `voiceId`, optional `presetId` |
| `GET /api/search?q=...` | bearer | Federated scholarly and optional web results |

No endpoint accepts an arbitrary server-side URL. User article URLs are fetched by the Android client over HTTPS, preventing the API from becoming an open URL-fetch/SSRF proxy.

## Configuration and quotas

Copy `server/.env.example` to `.env`. Important values:

- `READER_API_TOKEN`: random bearer token required when the server is reachable off-device. Keep it separate from provider credentials.
- `OPEN_TTS_ENDPOINT`, `OPEN_TTS_VOICES_ENDPOINT`, `OPEN_TTS_API_KEY`, `OPEN_TTS_MODEL_ID`, `OPEN_TTS_DEFAULT_VOICE_ID`: open/self-hosted synthesis configuration.
- `VOICE_PRESETS_FILE`: optional JSON file with unique `id`, `name`, provider `voiceId`, `modelId`, language, and 0–1 `stability`, `similarityBoost`, and `style` settings. Example: `cp voice-presets.example.json voice-presets.json`, replace voice IDs, and point the env variable to it.
- `SEMANTIC_SCHOLAR_API_KEY`, `SERPAPI_KEY`, `TAVILY_API_KEY`: optional connector credentials.
- `MAX_TTS_CHARS_PER_REQUEST`, `TTS_REQUESTS_PER_MINUTE`, `TTS_CHARACTERS_PER_DAY`, `SEARCH_REQUESTS_PER_MINUTE`, `MAX_SEARCH_RESULTS`, `MAX_TEXT_BYTES`: bounded request and usage controls.

The in-memory per-process quota is a guardrail, not billing-grade accounting. Deploy behind HTTPS and a trusted reverse proxy; use a persistent identity-aware rate limiter for a public multi-user service.

## MVP scope and follow-on plan

| Capability | MVP |
|---|---|
| PDF / EPUB / DOCX / TXT / Markdown / HTML import | Implemented |
| Camera page scan + OCR | Implemented using system camera picker and ML Kit |
| HTTPS reader-mode fetch | Implemented client-side |
| Crossref / OpenAlex / Semantic Scholar / arXiv | Implemented in API |
| Google Scholar / web search | SerpAPI/Tavily optional; Scholar browser fallback always available |
| Android offline TTS, cloud TTS, searchable voices, previews | Implemented |
| Voice prompt/design | Local profile prompt and compatible open-provider hook implemented |
| Character-attributed local voices | Implemented for `Speaker: line` text |
| Follow-along, speed, sentence/chapter skip, sleep timer | Implemented |
| Bookmarks, highlights, notes, sentence clips | Implemented locally |
| Background playback, notification, cached audio | Media3 service and bounded internal audio cache |
| Account sync, server-side library, user billing, model downloads | Deliberately not in this MVP |

Recommended next iterations: persist long-form reading position as playback advances; add an encrypted, syncable annotation database; add provider-specific voice-design consent and verification; add real-device accessibility and multi-window tests; and move public deployments to a persistent quota store with per-user accounts.

## Validation and release

`./gradlew testDebugUnitTest assembleDebug` builds the Android MVP. `node --test server/test/*.test.mjs` tests the API's pure logic and auth boundary. GitHub Actions runs both on pushes and pull requests; debug APKs are artifacts and are not signed for Play distribution.
