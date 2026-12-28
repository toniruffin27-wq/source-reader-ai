# Source AI Reader architecture

One Android app does everything on the device. The network is used only to open a link, search, download a voice, or reach a server the reader added.

## System diagram

```mermaid
flowchart TB
  subgraph Ingestion
    IN["Pasted text · link · camera · photos · PDF · EPUB · DOCX · TXT · Markdown · HTML"] --> IMP[DocumentImporter]
    RS["ResearchSearch<br/>OpenAlex · Crossref · Semantic Scholar · arXiv · Europe PMC · Wikipedia"] -->|full text and citation| IMP
  end

  subgraph Cleaner
    IMP -->|lines with position and size, or blocks| TC[TextCleaner]
    TC -.->|optional: point at clutter| LLM[CleanupModelClient]
    LLM -.->|block numbers only| TC
    TC --> DA["DocumentAssembler<br/>chapters · blocks · sentences · stable ids · offsets"]
  end

  DA --> LIB[(LibraryStore)]

  subgraph Narration
    LIB --> ATT[DialogueAttributor]
    ATT --> CAST[AutoCast and manual cast]
    CAST --> PLAN[NarrationPlan]
    DICT[Pronunciation rules and marks] --> PLAN
    PLAN --> REN[NarrationRenderer]
    REN --> VR{VoiceRouter}
    VR --> N["NeuralVoiceProvider<br/>on-device open-weight models"]
    VR --> E["EndpointVoiceProvider<br/>your own server"]
    VR --> D["DeviceVoiceProvider<br/>Android system voices"]
    N & E & D --> DSP[Dsp]
    DSP --> AL[TimestampAligner]
    AL --> CACHE[("AudioCache<br/>WAV and word timings")]
  end

  subgraph Playback
    CACHE --> SRC[NarrationDataSource]
    SRC --> PC["PlayerController<br/>window · speed · sleep · queue"]
    PC --> ST[/PlayerState/]
    PC --> PS["PlaybackService<br/>notification · lock screen · headset"]
    ST --> UI[Reader interface]
    CACHE -->|word timings| UI
    PC -->|PlaybackState| LIB
    CACHE --> EX["ClipExporter<br/>M4A · WAV"]
  end
```

### One sentence, from tap to highlight

```mermaid
sequenceDiagram
  participant P as Media3 loader
  participant C as PlayerController
  participant R as NarrationRenderer
  participant V as VoiceRouter
  participant K as AudioCache
  participant U as Reader
  P->>C: open narration://sentence/generation/index
  C->>R: render(utterance)
  R->>K: find(key)
  alt already rendered
    K-->>R: clip and timings
  else
    loop each voice in the sentence
      R->>V: synthesize(text, voice)
      V-->>R: audio, or a stand-in voice and the reason
      R->>R: condition, align, shape emphasis and pauses
    end
    R->>K: store(audio, word timings)
  end
  C-->>P: WAV
  C-->>U: sentence, and the word at the player's position
```

## Folder layout

```text
app/src/main/java/ai/sourcereader/app/
  AppGraph.kt        Builds and connects everything below
  model/             Data schemas and settings
  ingest/            Importers for each format, reader mode, OCR, language guess
  clean/             TextCleaner, SentenceSplitter, DocumentAssembler, optional model client
  research/          Search connectors and result merging
  speech/            Attribution, markup, normalising, pronunciation, NarrationPlan
  voice/             VoiceProvider, VoiceRouter, three modules, voice packs, design, casting
  audio/             PCM and WAV, signal processing, aligner, encoder and decoder
  playback/          Renderer, timeline, player, media service, export, auditions
  data/              Library, settings, audio cache, HTTP
  ui/                Rose-gold tokens, wallpaper, lock screen, components, screens
app/src/main/assets/voices/      Reference recordings for MUI and KAY
app/src/main/assets/auditions/   A recorded sample of every catalogue voice
assets/reference/                The icon, lock screen and home page references
assets/source-ai-reader-icon.png The emblem
server/                          Optional voice bridge
tools/                           Icon generator, audition recorder, alignment checker
```

## Data schemas

These are the serialised types, shortened. The source is in [`model/`](../app/src/main/java/ai/sourcereader/app/model). Offsets are UTF-16 positions in `DocumentContent.text` and exclude the end. Blocks also carry UTF-8 byte offsets.

```kotlin
// Document: a small record that changes often, and a large text that never does.
DocumentRecord(id, title, source, url, citation?, language, excerpt, wordCount, chapterCount, addedAt,
    report: CleaningReport, narratorId?, readFootnotes?, multiVoice,
    characters: List<CharacterMapping>, speakerOverrides: Map<SentenceId, Speaker>,
    rules: List<PronunciationRule>, marks: List<ProsodyMark>, annotations: List<Annotation>, playback: PlaybackState?)
DocumentContent(text, blocks: List<Block>, chapters: List<Chapter>, marks: List<ProsodyMark>)

Block(id, kind, start, end, byteStart, byteEnd, level, chapter, sentences: List<Sentence>)
    // kind: TITLE, HEADING, PARAGRAPH, LIST_ITEM, QUOTE, CODE, FOOTNOTE
Sentence(id, start, end)
Chapter(id, title, start, end, firstBlock, lastBlock)

VoiceProfile(id, providerId, name, language, accent, register, timbre, pace, emotionalRange, description,
    offline, installed, packId, wordsPerMinute, baseVoiceId?, tone: VoiceTone, prompt)
VoiceTone(rate, pitchSemitones, warmth, brightness, room, intimacy, pauseScale)

CharacterMapping(name, voiceId?, register, lines, automatic)
PronunciationRule(id, pattern, replacement, kind, scope, enabled)
    // kind: WORD, PROPER_NOUN, ACRONYM, REGEX    scope: GLOBAL, DOCUMENT
ProsodyMark(id, kind, start, end, value, text)
    // kind: PAUSE, EMPHASIS, RATE, PITCH, VOLUME, SPELL, SUBSTITUTE

PlaybackState(documentId, sentenceId, offset, positionMs, speed, progress, updatedAt)
ReadingQueue(documentIds, autoAdvance)
```

Block and sentence ids are hashes of their content, with a counter for repeats. A bookmark or a corrected speaker therefore stays with its sentence when text elsewhere changes.

## How the main parts work

### Cleaner

PDF and OCR lines arrive with their page position and type size. `TextCleaner` removes:

- text that repeats at page edges, and numbers that count up page by page
- adverts, navigation and duplicate titles
- loose labels from figures

It then joins wrapped lines, repairs broken hyphens, and carries a paragraph across a page break while keeping footnotes separate. Every removal is recorded in `CleaningReport`, which the reader can inspect.

The optional language model receives numbered blocks and returns numbers. It has no way to return text, and an answer that would remove too much is ignored.

### Attribution

`DialogueAttributor` reads the text twice. The first pass collects names, line counts and pronouns. The second assigns each quotation from script labels, speech tags, pronouns or turn-taking. A chapter named for its narrator is read in that character's voice. A manual correction always wins.

### Voice router

`VoiceProvider` has two required functions, `catalog` and `synthesize`. Everything else is shared, so a new engine is one class passed to `VoiceRouter.register`, which can happen while the app is running.

When a voice fails, the router tries one matching offline voice from each module, preferring the same language and register. A server that fails twice rests for 45 seconds. The reader sees which voice stood in and why.

### MUI and KAY

`SignatureVoices` defines the two built-in narrators. Both reference recordings were supplied by their creator. Pocket TTS, bundled in the APK, clones each one on the device. `SignatureVoices.prepare` removes quotation marks and spells out numbers, and `pieces` breaks long sentences into shorter clauses. `NeuralVoiceProvider` caps the length of each generation, retries with another seed when a take is silent, too short, too long or has a long gap, shortens long internal pauses, and applies speed afterwards. If cloning fails, the router falls back to another offline voice. `AutoCast.duet` casts a whole document with only these two.

### Aligner

Engine timings are used when they exist. Otherwise `TimestampAligner` finds pauses in the audio, matches them to phrase boundaries with dynamic programming, and lays words between them by estimated spoken length. `MappedText` remembers where each spoken character came from, so a respelled word still lights up the original on the page.

### Player

Each sentence is one item in a sliding window of 60. The player asks for a sentence shortly before it is needed, and it is rendered then. Speed is applied at playback, so changing it never re-renders audio, and word timings stay valid from 0.25× to 4×.

`DocumentTimeline` estimates the length of sentences not yet rendered and corrects itself as real lengths arrive. `SessionPlayer` presents the whole document to the notification and lock screen as one track.

## Quotas and failures

| Limit or failure | What happens |
|---|---|
| Endpoint requests per minute, characters per day | `QuotaGuard` refuses locally and an offline voice continues |
| Server unreachable or returning errors | Stand-in voice, then a 45-second rest |
| Damaged or incomplete voice pack | File sizes are checked before loading; the pack is offered again |
| Audio cache full (1 GB by default) | Least recently played sentences are removed |
| A search source is busy | The others still answer, and the busy one is named |
| A pronunciation pattern that runs too long | Abandoned after 60 ms and the text is read as written |
| Plain HTTP to a public address | Refused |

## Configuration

The app needs none. Everything adjustable is in Settings and stored in `ReaderSettings`. The optional bridge reads [`server/.env.example`](../server/.env.example), and presets follow [`voice-presets.example.json`](../server/voice-presets.example.json). A preset's `settings` object is sent to your engine unchanged when `OPEN_TTS_DIALECT=aligned`.

| Bridge route | Token | Purpose |
|---|---|---|
| `GET /health` | no | Is it running |
| `GET /api/voices` | yes | Voices and presets |
| `POST /api/tts` | yes | `text`, `voiceId` or `presetId`, `speed`. Returns audio and any timings |

The token may be left out only for requests from the same machine.

## Visual system

Tokens are in [`ui/Theme.kt`](../app/src/main/java/ai/sourcereader/app/ui/Theme.kt).

| Role | Tokens |
|---|---|
| Wallpaper | Champagne `#E2C581`, Peach `#F0CAA6`, Copper `#DC936A`, Terracotta `#B6592E` |
| Metal | Specular `#FFF6EF`, Blush `#F8E2D5`, Petal `#EFCFBE`, Dust `#DDAF9C`, Metal `#C98F7C`, Antique `#A86C5A`, Bronze `#7A4334` |
| Text | Ink `#3E1B12`, Muted `#5E3125` |

Every rail, card, field and control is drawn by `stamp` in `ui/Theme.kt`, which layers an ambient shadow, the rose-gold body, brushed vertical grain, a bevel and specular trim. A dark bronze outline marks the current choice. `ui/Wallpaper.kt` draws the fixed champagne-to-terracotta field with its mineral speckles and sacred geometry. Allura is used for the name and screen titles, Literata for headings and reading, Hanken Grotesk for controls. `tools/make_icon.py` cuts the emblem from the reference and writes the Android icon layers.

## Tests

| Requirement | Test |
|---|---|
| Messy PDFs | `TextCleanerTest`, `ReadersTest` |
| Multi-character dialogue | `SpeechTest`, `VoiceTest` |
| Scrubbing at 3× and 4× | `PlaybackTest` |
| Speed without pitch change, alignment | `AudioTest` |
| Fallback, quotas, hot swapping | `VoiceTest`, `EndpointTest` |
| Every screen opens and works | `InterfaceTest` |

`RealVoiceTest` speaks a story with the real models. It needs the desktop speech runtime, so it is skipped unless `REAL_VOICE_LIB` is set. `tools/check_alignment.py` then compares the highlights with what a speech recogniser hears.

## Adding to it

- **A voice pack:** add an entry to `VoicePacks.kt` with its checksum and licence, then run `tools/make_auditions.py`.
- **A voice engine:** implement `VoiceProvider` and register it in `AppGraph`.
- **A search source:** implement `ResearchConnector` and add it in `AppGraph`.
- **A file format:** return `RawBlock`s, or `PageLine`s if it has pages, from a reader in `ingest/`.
