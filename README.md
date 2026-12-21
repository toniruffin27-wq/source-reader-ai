# Source Reader AI

An original Android research and read-aloud reader for phones and tablets. It combines local document ingestion and Android TTS with an optional self-hosted/open endpoint adapter and research search connectors. The interface uses a free, open Deep Sunset Gold design system.

## Stack

- Android: Kotlin, Jetpack Compose, Material 3, Media3, Android TextToSpeech
- Optional API: Node.js 20+ (built-in modules only), with open/self-hosted TTS and research provider credentials kept server-side
- Storage: app-private files and SharedPreferences for the MVP; no account or cloud sync required

## Build and run

Install JDK 17 and Android SDK Platform 35, then:

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

In Android Studio, open this folder and run the `app` configuration. The app works without the optional server using Android's installed TTS voices.

### Optional voice/search server

```sh
cd server
cp .env.example .env
# Generate a token and place it in READER_API_TOKEN in .env.
openssl rand -hex 32
# Add provider keys and, optionally, VOICE_PRESETS_FILE. Never commit .env.
node --test
node --env-file=.env index.mjs
```

For Android emulator development, set `HOST=0.0.0.0`, use the generated token in the app, and set the API URL to `http://10.0.2.2:8787`. The app accepts HTTP only for that emulator host. Use HTTPS for physical devices and deployments. The server refuses to bind to a non-loopback address without `READER_API_TOKEN`. Provider API keys belong only in the server environment, never in the APK.

### Termux (optional)

Termux can build the APK only if an Android SDK/platform 35 is already installed and configured:

```sh
pkg install git openjdk-17
git clone https://github.com/toniruffin27-wq/source-reader-ai.git
cd source-reader-ai
export JAVA_HOME="$PREFIX/lib/jvm/java-17-openjdk"
export ANDROID_HOME="$HOME/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew testDebugUnitTest assembleDebug
```

For a tablet-only setup without a local Android SDK, use Android Studio or the GitHub Actions build. On a successful workflow run, download `source-reader-ai-debug-apk` from the run's **Artifacts** section and install the APK.

## MVP features

- Import PDF, EPUB, DOCX, TXT, Markdown, and HTML with page/line cleanup; scan a page image with OCR; import a URL using reader-mode extraction.
- Compose or paste text, keep a local library, search free Crossref/OpenAlex/Semantic Scholar/arXiv connectors, and open Google Scholar or web search in a browser.
- Switch between Android's installed offline voices and optional open/self-hosted voices; preview voices, save a document narrator, use pronunciation replacements, and fall back to local TTS if an endpoint is unavailable.
- Read-along highlighting, speed 0.25×–4×, chapter skip, bookmarks, notes, highlights, sleep timer, high contrast, dyslexia-friendly type, cached cloud audio, and Media3 background playback/notification.
- Search results preserve title, authors, date, DOI, abstract, and source URL. Search providers that require keys are proxied by the optional server.

The MVP does not bundle proprietary voice models or provider keys. Local voice design profiles are saved on-device; compatible open/self-hosted endpoints can consume the profile prompt.

## Configuration

See [`server/.env.example`](server/.env.example) for the API-key schema and quotas, and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for module layout, trust boundaries, feature architecture, and follow-on implementation plan.
