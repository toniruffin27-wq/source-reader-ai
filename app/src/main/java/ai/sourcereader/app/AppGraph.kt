package ai.sourcereader.app

import ai.sourcereader.app.clean.DocumentAssembler
import ai.sourcereader.app.clean.TextCleaner
import ai.sourcereader.app.data.AudioCache
import ai.sourcereader.app.data.LibraryStore
import ai.sourcereader.app.data.SecureSecrets
import ai.sourcereader.app.data.SettingsStore
import ai.sourcereader.app.ecosystem.EcoIssueReporter
import ai.sourcereader.app.ecosystem.EcoNotify
import ai.sourcereader.app.lock.LockStore
import ai.sourcereader.app.ingest.DocumentImporter
import ai.sourcereader.app.ingest.MarkdownReader
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.SourceKind
import ai.sourcereader.app.model.SpeechEndpoint
import ai.sourcereader.app.playback.AuditionPlayer
import ai.sourcereader.app.playback.ClipExporter
import ai.sourcereader.app.playback.NarrationRenderer
import ai.sourcereader.app.playback.PlayerController
import ai.sourcereader.app.research.ArxivConnector
import ai.sourcereader.app.research.CrossrefConnector
import ai.sourcereader.app.research.EuropePmcConnector
import ai.sourcereader.app.research.OpenAlexConnector
import ai.sourcereader.app.research.ResearchSearch
import ai.sourcereader.app.research.SemanticScholarConnector
import ai.sourcereader.app.research.WikipediaConnector
import ai.sourcereader.app.voice.DeviceVoiceProvider
import ai.sourcereader.app.voice.EndpointVoiceProvider
import ai.sourcereader.app.voice.NeuralVoiceProvider
import ai.sourcereader.app.voice.QuotaGuard
import ai.sourcereader.app.voice.SignatureVoices
import ai.sourcereader.app.voice.VoicePackManager
import ai.sourcereader.app.voice.VoicePacks
import ai.sourcereader.app.voice.VoiceRouter
import ai.sourcereader.app.widget.ReaderWidgets
import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Wires the modules together. One instance lives as long as the process, so narration outlives the screen. */
class AppGraph(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val notify = EcoNotify(context)
    val secrets = SecureSecrets(context)
    val issues = EcoIssueReporter(context, scope, { secrets.githubPat() }, BuildConfig.VERSION_NAME, notify = notify)
    val lock = LockStore(context, onLockout = { remaining -> notify.lockout(remaining) })
    val settings = SettingsStore(context, scope)
    val library = LibraryStore(context, scope)
    val importer = DocumentImporter(context) { settings.settings.value }
    val packs = VoicePackManager(context)
    val neural = NeuralVoiceProvider(packs)
    val router = VoiceRouter(listOf(neural, DeviceVoiceProvider(context)))
    val cache = AudioCache(File(context.filesDir, "audio")) { settings.settings.value.cacheLimitMb * 1024L * 1024L }
    private val renderer = NarrationRenderer(router, cache)
    val player = PlayerController(context, scope, library, settings, router, renderer)
    val auditions = AuditionPlayer(context, scope, renderer, player::pause)
    val exporter = ClipExporter(player, File(context.cacheDir, "exports"))
    val research = ResearchSearch(
        listOf(
            OpenAlexConnector { settings.settings.value.openAlexKey }, CrossrefConnector(), SemanticScholarConnector { settings.settings.value.semanticScholarKey }, ArxivConnector(), EuropePmcConnector(), WikipediaConnector(),
        ),
    )

    fun start() {
        scope.launch {
            library.load()
            if (!settings.settings.value.seededWelcome) {
                if (library.records.value.isEmpty()) addWelcome()
                settings.update { it.copy(seededWelcome = true) }
            }
            // Version 1.1 stored MUI and ZAY as designed voices; they are now a built-in pack.
            val old = mapOf("signature:mui" to SignatureVoices.MUI, "signature:zay" to SignatureVoices.KAY)
            if (settings.settings.value.designedVoices.any { it.id in old }) {
                settings.update { it.copy(designedVoices = it.designedVoices.filterNot { voice -> voice.id in old }, narratorId = old[it.narratorId] ?: it.narratorId) }
            }
        }
        scope.launch {
            router.refresh()
            // Unpacking takes a few seconds, so it starts before anyone presses play.
            runCatching { packs.install(VoicePacks.bundled) }
            router.refresh(NeuralVoiceProvider.ID)
            // MUI and KAY are downloaded on demand, so the installed APK stays small.
        }
        scope.launch {
            while (true) {
                runCatching { issues.flush() }
                delay(60_000)
            }
        }
        scope.launch { settings.settings.map { it.designedVoices }.distinctUntilChanged().collect(router::setDesignedVoices) }
        scope.launch {
            combine(player.state, library.records) { state, records -> state to records }.collect { (state, records) ->
                runCatching { ReaderWidgets.sync(context, state, records) }
            }
        }
        scope.launch {
            var active = emptyList<SpeechEndpoint>()
            settings.settings.map { it.endpoints }.distinctUntilChanged().collect { next ->
                active.filterNot { it in next }.forEach { router.unregister(EndpointVoiceProvider.PREFIX + it.id) }
                next.filterNot { it in active }.forEach { router.register(endpointProvider(it)) }
                active = next
            }
        }
    }

    fun endpointProvider(endpoint: SpeechEndpoint): EndpointVoiceProvider {
        val usage = context.getSharedPreferences("endpoint-usage", Context.MODE_PRIVATE)
        val quota = QuotaGuard(
            endpoint.requestsPerMinute, endpoint.charactersPerDay, day = usage.getLong("${endpoint.id}-day", 0), used = usage.getInt("${endpoint.id}-used", 0),
        ) { day, used -> usage.edit().putLong("${endpoint.id}-day", day).putInt("${endpoint.id}-used", used).apply() }
        return EndpointVoiceProvider(endpoint, context.cacheDir, quota)
    }

    private suspend fun addWelcome() {
        val (record, content) = withContext(Dispatchers.IO) {
            val source = MarkdownReader.read(context.assets.open("welcome.md").bufferedReader().use { it.readText() })
            val cleaned = TextCleaner.cleanBlocks(source.blocks, source.title)
            val content = DocumentAssembler.assemble(cleaned.blocks, parseMarkup = true)
            DocumentRecord(
                title = source.title, source = SourceKind.TEXT, excerpt = "A short story with three voices, a footnote, and a place to try every control.",
                wordCount = DocumentAssembler.countWords(content.text), chapterCount = content.chapters.size, addedAt = System.currentTimeMillis(), report = cleaned.report,
            ) to content
        }
        library.add(record, content)
    }
}
