# Third-party terms

Source AI Reader's original application code is under the personal-use [LICENSE](../LICENSE). Third-party components keep their own licences; the project licence does not override them.

## Speech runtime

The app uses **sherpa-onnx** (Apache 2.0). It includes **espeak-ng**, which is GPL 3.0. If you distribute an APK, you must provide the corresponding source as required by GPL 3.0.

## Voices

The voice packs come from different projects with different terms. Each download shows its licence first, and the terms are listed in `VoicePacks.kt`.

- **Studio Eight** (bundled), **Studio Eight HD** and **Grand Narrators**: Apache 2.0.
- **MUI and KAY** (downloaded once): cloned with Pocket TTS by Kyutai, CC BY 4.0. Both reference recordings were supplied by their creator.
- **Hazel, Everett and Ryan**: CC BY-NC-SA 4.0, personal use. Remove these from `VoicePacks.kt` if you ever sell the app.
- The other English voices use public domain, CC BY, CC BY-SA, Apache or their listed free terms in `app/src/main/java/ai/sourcereader/app/voice/VoicePacks.kt`.

## Fonts and icons

- **Allura**, **Literata**, **Hanken Grotesk**, **Atkinson Hyperlegible** and **OpenDyslexic**: SIL Open Font License 1.1.
- **Phosphor Icons**: MIT License.

## Android libraries

The app uses AndroidX Compose, Media3, Lifecycle, Core, ExifInterface, kotlinx serialization and coroutines (Apache 2.0), jsoup (MIT), Apache Commons Compress (Apache 2.0), PDFBox-Android (Apache 2.0), Google ML Kit text recognition (Google APIs terms), and sherpa-onnx runtime (Apache 2.0). Test-only libraries keep their own licences.

## Research and optional services

OpenAlex, Crossref, Semantic Scholar, arXiv, Europe PMC, Wikipedia, GitHub and any voice server or language model you add are third-party services. Their terms and privacy policies apply when you use them.

## No warranty

Source AI Reader is a personal reading tool. It is not a certified accessibility, medical or legal device.
