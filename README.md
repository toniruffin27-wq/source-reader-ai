# Source AI Reader

<img src="assets/source-ai-reader-icon.png" width="120" alt="Rose-gold geometric emblem around an open book">

A tablet-first Android app that reads English text aloud with expressive neural voices that run on the device. Every reading feature is unlocked. There are no accounts, prices, ads, trials or required servers.

Status: **v1.4.1 (versionCode 7)**, package `ai.sourcereader.app`, Android 8.0+ (API 26), compile/target SDK 35. JVM tests, Node bridge tests, lint and the debug build pass locally. **Not yet signed off on physical tablets** — use [HARDWARE-TEST-CHECKLIST.md](HARDWARE-TEST-CHECKLIST.md).

The shared manual for the four Source apps is [SOURCE-APPS-MANUAL.md](SOURCE-APPS-MANUAL.md). It covers what each app can do and how to build, test, sign, and install each app by hand. A PDF copy is attached to the [latest release](../../releases/latest).

## Install

On the device, open the [latest release](../../releases/latest) and tap `source-ai-reader.apk`. If Android says it is not compatible, use `source-ai-reader-universal.apk`.

Pushing a tag such as `v1.4.1` runs the tests and builds release APKs signed with the shared Source ecosystem key (certificate SHA-256 `74e8ddb4…0683`, the same key as Source-Hub, SourceBots, Great Source AI and Source Music). Other [Actions runs](../../actions/workflows/android.yml) keep a debug APK plus the test reports. A signed release contains:

| File | For |
|---|---|
| `app-arm64-v8a-release.apk` | Almost every current tablet and phone |
| `app-armeabi-v7a-release.apk` | Older 32-bit devices |
| `app-x86_64-release.apk` | Emulators and Chromebooks |
| `app-universal-release.apk` | Any of them |

Needs Android 8.0 or later. Studio Eight (eight English narrators) is bundled, so the app speaks with no network from the first launch. MUI, KAY and the other English packs download on demand with SHA-256 verification, progress, cancel and delete. There is no language selector: every voice reads English.

For a direct debug install, build `app/build/outputs/apk/debug/app-universal-debug.apk` or use the CI debug artifact. Copy it to the tablet and allow "Install unknown apps". This APK uses the Android debug key; it is not a Play Store build and not a signed release.

The app opens on a lock screen. New PINs must have 6 to 12 digits and are checked with PBKDF2-HMAC-SHA256 and a per-install salt. Existing 4-digit installs can still unlock with `0110`; after that the app prompts for a 6+ digit upgrade. Failed attempts and escalating lockout deadlines (5 tries → 30 seconds, then longer) persist across restarts. When the device has an enrolled fingerprint or face and the auth library is present, the lock screen shows **USE BIOMETRICS**; biometrics are also blocked during a PIN lockout. This keeps casual hands out; it does not encrypt the library.

## Build

Needs JDK 17 and Android SDK Platform 35.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-universal-debug.apk
```

The first build downloads the speech runtime and the bundled Studio Eight pack, and checks the pack against a pinned SHA-256.

Release APKs require the shared release keystore. There is no debug-key fallback: `assembleRelease` fails when the signing secrets are missing. See [docs/release-signing.md](docs/release-signing.md).

```sh
export SIGNING_KEYSTORE=/absolute/path/to/shared-release.jks
export SIGNING_STORE_PASSWORD=...
export SIGNING_KEY_ALIAS=...
export SIGNING_KEY_PASSWORD=...
./gradlew assembleRelease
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
| Choose MUI or KAY, the cloned signature narrators (download once) | Voices, or the listening queue |
| Filter English voices by accent, timbre, pace and range; hear each one before downloading | Voices |
| Describe a narrator in words, then fine-tune it with sliders | Voices, Voice design |
| Give each character, footnotes and headings their own voice, or cast a MUI and KAY duet | Reader, Cast |
| Correct who says a line, change its delivery, or fix a pronunciation | Reader, touch and hold text |
| Bookmarks, highlights, notes and saved clips | Reader, Marks |
| 0.25× to 4× speed, sentence and chapter skip, sleep timer | Reader, player bar |
| Prepare for offline, or export as M4A or WAV | Reader, Contents |
| Words, names, acronyms and patterns, everywhere or in one document | Dictionary |
| Pauses, cadence, breaths, loudness, type, contrast, motion, storage, voice servers | Settings |
| Encrypted GitHub token, issue reports, notification permission | Settings → Ecosystem |
| 6+ digit PIN, current lockout state, library backup before uninstall | Settings → App lock / Before you uninstall |

## Issue reports and alerts

Source AI Reader can send `IssueEvent` reports to the Source Hub queue through GitHub Issues. It needs an optional fine-grained GitHub PAT for `toniruffin27-wq/Source-Hub` with **Issues: Read and write**. The PAT is stored with an Android Keystore key (`AES/GCM/NoPadding`), masked in Settings, and never logged. Reports never contain document text.

With no PAT or no network, reports wait in a local outbox and retry after 1 minute, 5 minutes, 15 minutes and then 1 hour. One warning notification is shown per fingerprint. The shared event contract is in [docs/ecosystem/schemas.json](docs/ecosystem/schemas.json), and token setup is in [docs/ecosystem/github-pat.md](docs/ecosystem/github-pat.md).

Notification channels follow the ecosystem contract: `source_status` (default), `ecosystem_issues` (high) and `playback` (low). Android 13+ asks once for notification permission; saying no does not block any reading feature.

Uninstalling deletes your library, notes, saved audio and downloaded voices. Export a library backup from Home or Settings before uninstalling.

## Privacy and data

The app has no accounts, ads, analytics or tracking. Documents, notes, audio cache, voice packs and lock state stay on the tablet. Network access is optional and is used only for links, research, voice downloads, a server you add, or GitHub issue reports. Review the full [privacy policy](legal/PRIVACY_POLICY.md).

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

Plain HTTP is allowed only for loopback (`127.0.0.1`, `localhost` and `::1`) for local Ollama/Termux and tests. All remote traffic must be HTTPS. LAN and public HTTP addresses are refused.

## Licence and third-party terms

The original Source AI Reader code is under the personal-use [LICENSE](LICENSE), copyright 2026 Kate (KATE The Great / KETIATEKIAH). Third-party components keep their own licences; the project licence does not override them. See [legal/THIRD_PARTY_TERMS.md](legal/THIRD_PARTY_TERMS.md) for the full list, including fonts, icons, Android libraries and optional services.

### Voices

The voices are free to use, but they come from different projects with different terms. Each download shows its licence first.

- Studio Eight (bundled), Studio Eight HD and Grand Narrators: Apache 2.0.
- MUI and KAY (download once): cloned with Pocket TTS by Kyutai, CC BY 4.0. Both reference recordings were supplied by their creator.
- Hazel, Everett and Ryan: CC BY-NC-SA 4.0, personal use. Remove these from `VoicePacks.kt` if you ever sell the app.
- The other English voices are public domain, CC BY, CC BY-SA, Apache or their listed free terms in [`VoicePacks.kt`](app/src/main/java/ai/sourcereader/app/voice/VoicePacks.kt).

### Runtime

The speech runtime, sherpa-onnx, is Apache 2.0 but includes espeak-ng, which is GPL 3.0. Publish your source code if you distribute the APK, as required by GPL 3.0.

## Docs

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — design, data formats and extension points
- [HARDWARE-TEST-CHECKLIST.md](HARDWARE-TEST-CHECKLIST.md) — tablet sign-off list
- [docs/release-signing.md](docs/release-signing.md) — shared release keystore and CI secrets
- [docs/ecosystem/schemas.json](docs/ecosystem/schemas.json) and [docs/ecosystem/github-pat.md](docs/ecosystem/github-pat.md) — issue contract and token setup
- [LICENSE](LICENSE), [legal/PRIVACY_POLICY.md](legal/PRIVACY_POLICY.md), [legal/THIRD_PARTY_TERMS.md](legal/THIRD_PARTY_TERMS.md) — project licence, privacy and third-party terms
