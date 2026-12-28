# Source AI Reader

<img src="assets/source-ai-reader-icon.png" width="120" alt="Rose-gold geometric emblem around an open book">

A tablet-first Android app that reads anything aloud with expressive neural voices that run on the device. Every feature is unlocked. There are no accounts, prices, ads, trials or required servers.

## Install

On the device, open the [latest release](../../releases/latest) and tap `source-ai-reader.apk`. If Android says it is not compatible, use `source-ai-reader-universal.apk`.

Pushing a tag such as `v1.0.0` builds, tests and publishes a release. Every [Actions run](../../actions/workflows/android.yml) also keeps all four builds in a zip:

| File | For |
|---|---|
| `app-arm64-v8a-release.apk` | Almost every current tablet and phone (about 79 MB) |
| `app-armeabi-v7a-release.apk` | Older 32-bit devices |
| `app-x86_64-release.apk` | Emulators and Chromebooks |
| `app-universal-release.apk` | Any of them, at about twice the size |

Needs Android 8.0 or later. Ten voices, including MUI and ZAY, are inside the APK, so it speaks with no network from the first launch.

The app opens on a lock screen. Its PIN is checked against a salted hash in `ui/LockScreen.kt`. This keeps casual hands out of the app; it does not encrypt the library.

## Build

Needs JDK 17 and Android SDK Platform 35.

```sh
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

The first build downloads the speech runtime and the two built-in voice packs, and checks each against a pinned SHA-256.

Release APKs use the local debug key so they can be sideloaded. Android only accepts an update signed with the same key, so set your own before you hand the app to anyone:

```sh
export SOURCE_READER_KEYSTORE=/path/to/release.jks
export SOURCE_READER_KEYSTORE_PASSWORD=...
export SOURCE_READER_KEY_ALIAS=...
export SOURCE_READER_KEY_PASSWORD=...
```

### Termux

Google publishes Android build tools for desktop processors only. On an ARM tablet you must supply an ARM build of `aapt2` and an installed SDK Platform 35. This route has not been tested here; the Actions artifact is the dependable way to get the app onto a tablet without a computer.

```sh
pkg install git openjdk-17 aapt2
export ANDROID_HOME="$HOME/android-sdk"
./gradlew assembleRelease -Pandroid.aapt2FromMavenOverride="$PREFIX/bin/aapt2"
```

## Test

```sh
./gradlew testDebugUnitTest lintDebug
node --test server/test/*.test.mjs
```

Set `SCREENSHOTS=/some/folder` on the first command to save a picture of every screen.

## What it does

| Area | Where to find it |
|---|---|
| Paste or write, with pause, emphasis, slow and soft buttons | Home |
| Open PDF, EPUB, DOCX, TXT, Markdown or HTML; paste a link; scan pages; read photos | Home, or share to the app |
| Search OpenAlex, Crossref, Semantic Scholar, arXiv, Europe PMC and Wikipedia; queue a result with its citation | Research |
| See exactly what cleaning removed from a document | Library, document details |
| Choose MUI or ZAY, the cloned signature narrators | Voices, or the listening queue |
| Filter voices by accent, timbre, pace, language and range; hear each one before downloading | Voices |
| Describe a narrator in words, then fine-tune it with sliders | Voices, Voice design |
| Give each character, footnotes and headings their own voice, or cast a MUI and ZAY duet | Reader, Cast |
| Correct who says a line, change its delivery, or fix a pronunciation | Reader, touch and hold text |
| Bookmarks, highlights, notes and saved clips | Reader, Marks |
| 0.25× to 4× speed, sentence and chapter skip, sleep timer | Reader, player bar |
| Prepare for offline, or export as M4A or WAV | Reader, Contents |
| Words, names, acronyms and patterns, everywhere or in one document | Dictionary |
| Pauses, cadence, breaths, loudness, type, contrast, motion, storage, voice servers | Settings |

## Optional: your own servers

Nothing here is needed. In Settings you can add:

- **A voice server** that offers `POST /v1/audio/speech` and `GET /v1/audio/voices`. Many open-weight speech servers do.
- **The bridge in [`server/`](server/)**, which puts a token, quotas and named presets in front of such a server. It needs only Node.js 20 or later:

```sh
cd server
cp .env.example .env
node --env-file=.env index.mjs
```

- **A language model** with `/v1/chat/completions`. It may only point at leftover clutter; it cannot change a word of the text.

Plain HTTP is accepted for addresses on your own network. Anything else must be HTTPS.

## Licences

The voices are free to use, but they come from different projects with different terms. Each download shows its licence first.

- MUI and ZAY (built in): cloned with Pocket TTS by Kyutai, CC BY 4.0. Their reference recordings are synthetic voices designed with Qwen3-TTS (Apache 2.0).
- Studio Eight (built in), Studio Eight HD and Grand Narrators: Apache 2.0.
- Hazel, Everett, Ryan and Priyamvada: CC BY-NC-SA 4.0. Remove these from `VoicePacks.kt` if you ever sell the app.
- The others are public domain, CC0, CC BY, CC BY-SA, Apache or AGPL, as listed in [`VoicePacks.kt`](app/src/main/java/ai/sourcereader/app/voice/VoicePacks.kt).

The speech runtime, sherpa-onnx, is Apache 2.0 but includes espeak-ng, which is GPL 3.0. Publish your source code if you distribute the APK.

The design, data formats and extension points are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
