package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.playback.ExportFormat
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

enum class Breadth { COMPACT, MEDIUM, WIDE }

/** The ways text enters the app, shared by Home and Library. */
@Immutable
class ImportActions(val file: () -> Unit, val link: () -> Unit, val scan: () -> Unit, val photos: () -> Unit, val research: () -> Unit)

@Composable
fun SourceReaderScreen(model: AppViewModel) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var askLink by rememberSaveable { mutableStateOf(false) }
    var cameraTarget by rememberSaveable { mutableStateOf<Uri?>(null) }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importFile) }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) { model.importPhotos(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved -> if (saved) cameraTarget?.let(model::addScanPage) }

    fun takePhoto() {
        val folder = File(context.cacheDir, "scans").apply { mkdirs() }
        val target = FileProvider.getUriForFile(context, "${context.packageName}.files", File(folder, "page-${System.currentTimeMillis()}.jpg"))
        cameraTarget = target
        runCatching { camera.launch(target) }.onFailure { model.say("No camera app was found. Use Photos to read a picture instead.") }
    }

    val actions = ImportActions(
        file = { pickFile.launch(arrayOf("application/pdf", "application/epub+zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/*", "image/*", "application/octet-stream")) },
        link = { askLink = true },
        scan = ::takePhoto,
        photos = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        research = { model.sheet(Sheet.SEARCH) },
    )

    var unlocked by rememberSaveable { mutableStateOf(false) }
    SourceTheme(settings.highContrast, settings.reduceMotion) {
        if (!unlocked) {
            LockScreen { unlocked = true }
            return@SourceTheme
        }
        SunsetBackdrop(if (ui.readerOpen) 0.42f else 1f) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val breadth = when { maxWidth >= 1000.dp -> Breadth.WIDE; maxWidth >= 640.dp -> Breadth.MEDIUM; else -> Breadth.COMPACT }
                val fade = if (settings.reduceMotion) snap<Float>() else tween(220)
                Crossfade(ui.readerOpen, animationSpec = fade, label = "reader") { reading ->
                    if (reading) ReaderScreen(model, breadth) else Browse(model, ui, breadth, actions)
                }
                SideSheet(ui.sheet == Sheet.SEARCH, { model.sheet(null) }, "Research", breadth != Breadth.COMPACT) { SearchPanel(model) }
                SideSheet(ui.sheet == Sheet.QUEUE, { model.sheet(null) }, "Listening queue", breadth != Breadth.COMPACT) { QueuePanel(model) }
                Notices(model, ui, Modifier.align(Alignment.TopCenter))
            }
        }
        if (askLink) LinkDialog({ askLink = false }) {
            askLink = false
            model.importLink(it)
        }
        if (ui.scanPages.isNotEmpty() && ui.working == null) ScanDialog(ui.scanPages.size, ::takePhoto, model::finishScan, model::discardScan)
        ExportDialogs(model, ui)
    }

    BackHandler(ui.readerOpen || ui.sheet != null || ui.screen != Screen.HOME) {
        when {
            ui.sheet != null -> model.sheet(null)
            ui.readerOpen -> model.closeReader()
            else -> model.show(Screen.HOME)
        }
    }
}

@Composable
private fun Browse(model: AppViewModel, ui: UiState, breadth: Breadth, actions: ImportActions) {
    val body: @Composable (Modifier) -> Unit = { modifier ->
        Crossfade(ui.screen, modifier, if (LocalReduceMotion.current) snap() else tween(180), label = "screen") { screen ->
            when (screen) {
                Screen.HOME -> HomeScreen(model, breadth, actions)
                Screen.LIBRARY -> LibraryScreen(model, breadth, actions)
                Screen.VOICES -> VoicesScreen(model, breadth)
                Screen.DICTIONARY -> DictionaryScreen(model, breadth)
                Screen.SETTINGS -> SettingsScreen(model, breadth)
            }
        }
    }
    if (breadth == Breadth.COMPACT) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            body(Modifier.weight(1f).fillMaxWidth())
            MiniPlayer(model, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xE6F0D4C0), Color(0xF2E0B898)))).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                Arrangement.SpaceEvenly,
            ) { Destinations(model, ui, small = true) }
        }
    } else {
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(
                Modifier.fillMaxHeight().padding(start = 14.dp, top = 14.dp, bottom = 14.dp).width(118.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xFFF6E4D4), Color(0xFFE4BCA4), Color(0xFFD4A48C))), RoundedCornerShape(32.dp))
                    .border(2.dp, Metal.Rim, RoundedCornerShape(32.dp)).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally,
            ) {
                Image(painterResource(R.drawable.app_emblem), null, Modifier.size(62.dp))
                Spacer(Modifier.height(2.dp))
                Destinations(model, ui, small = false)
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                body(Modifier.weight(1f).fillMaxWidth())
                MiniPlayer(model, Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            }
        }
    }
}

@Composable
private fun Destinations(model: AppViewModel, ui: UiState, small: Boolean) {
    val icons = mapOf(Screen.HOME to R.drawable.ic_house, Screen.LIBRARY to R.drawable.ic_library, Screen.VOICES to R.drawable.ic_voices, Screen.DICTIONARY to R.drawable.ic_dictionary, Screen.SETTINGS to R.drawable.ic_settings)
    @Composable
    fun Item(label: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
        Column(Modifier.widthIn(min = if (small) 54.dp else 88.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
            GoldIconButton(icon, label, onClick, size = if (small) 42.dp else 50.dp, finish = if (selected) Finish.POLISHED else Finish.BURNISHED)
            Text(label, style = Type.Small.copy(fontSize = Type.Small.fontSize * if (small) 0.86f else 1f), color = Sunset.Ink, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
    Screen.entries.forEach { screen ->
        Item(screen.label, icons.getValue(screen), ui.screen == screen && ui.sheet == null) { model.show(screen) }
        if (screen == Screen.LIBRARY) Item("Research", R.drawable.ic_search, ui.sheet == Sheet.SEARCH) { model.sheet(Sheet.SEARCH) }
    }
}

@Composable
private fun MiniPlayer(model: AppViewModel, modifier: Modifier) {
    val state by model.player.state.collectAsStateWithLifecycle()
    AnimatedVisibility(state.documentId != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
        GlassCard(modifier.fillMaxWidth(), corner = 26.dp, onClick = model::showReader, padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 6.dp), Arrangement.spacedBy(6.dp)) {
                    Text(state.title, style = Type.Subheading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GoldProgress(if (state.totalMs == 0L) 0f else state.elapsedMs.toFloat() / state.totalMs, "Listened", Modifier.fillMaxWidth(), 5.dp)
                }
                GoldIconButton(R.drawable.ic_skip_back, "Previous sentence", { model.player.skipSentence(-1) }, size = 42.dp)
                GoldIconButton(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play, if (state.playing) "Pause" else "Play", model.player::toggle, size = 52.dp, finish = Finish.POLISHED)
                GoldIconButton(R.drawable.ic_close, "Close player", model.player::close, size = 42.dp)
            }
        }
    }
}

@Composable
private fun Notices(model: AppViewModel, ui: UiState, modifier: Modifier) {
    val toast by model.toast.collectAsStateWithLifecycle()
    Column(modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp).widthIn(max = 640.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        AnimatedVisibility(ui.working != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            Pill {
                Text(ui.working ?: "Finishing", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                GoldButton("Cancel", model::cancelImport, finish = Finish.BURNISHED, compact = true)
            }
        }
        AnimatedVisibility(toast != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            val shown = remember { mutableStateOf(toast) }.also { if (toast != null) it.value = toast }.value
            if (shown != null) Pill(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(shown.text, Modifier.weight(1f, fill = false))
                if (shown.action != null) GoldButton(shown.action, {
                    shown.onAction()
                    model.dismissToast()
                }, compact = true)
            }
        }
    }
}

@Composable
private fun Pill(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier.background(Brush.verticalGradient(listOf(Color(0xF2F8EBDD), Color(0xF2E8C8B0))), RoundedCornerShape(26.dp)).border(1.dp, Metal.Rim, RoundedCornerShape(26.dp)).padding(horizontal = 20.dp, vertical = 10.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically, content,
    )
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    GoldDialog("Read a web page", onDismiss, actions = {
        GoldButton("Cancel", onDismiss, finish = Finish.BURNISHED)
        GoldButton("Read it", { onOpen(address) }, icon = R.drawable.ic_web, enabled = address.contains('.'))
    }) {
        GoldField(address, { address = it.trim() }, "Web address", placeholder = "https://example.com/article", onDone = { if (address.contains('.')) onOpen(address) },
            keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Go))
        Text("Menus, ads, sharing buttons and comments are removed. Links to PDF and EPUB files work too.", style = Type.Small, color = LocalPalette.current.sand)
    }
}

@Composable
private fun ScanDialog(pages: Int, onAdd: () -> Unit, onFinish: () -> Unit, onDiscard: () -> Unit) {
    GoldDialog(if (pages == 1) "1 page captured" else "$pages pages captured", onDiscard, actions = {
        GoldButton("Discard", onDiscard, finish = Finish.BURNISHED)
        GoldButton("Add a page", onAdd, icon = R.drawable.ic_camera, finish = Finish.BURNISHED)
        GoldButton("Read them", onFinish, icon = R.drawable.ic_scan)
    }) { Text("Keep going for a longer document, or read what you have. Recognition happens on this tablet.") }
}

@Composable
private fun ExportDialogs(model: AppViewModel, ui: UiState) {
    val context = LocalContext.current
    ui.export?.let { progress ->
        GoldDialog("Making your audio file", model::cancelExport, actions = { GoldButton("Cancel", model::cancelExport, finish = Finish.BURNISHED) }) {
            GoldProgress(progress, "Exported", Modifier.fillMaxWidth(), 10.dp)
            Text("${(progress * 100).toInt()}%", style = Type.Small, color = LocalPalette.current.sand)
        }
    }
    val finished = ui.finishedExport ?: return
    val (file, format) = finished
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { model.saveExport(it) }
    GoldDialog("Your audio is ready", model::dismissExport, actions = {
        GoldButton("Done", model::dismissExport, finish = Finish.BURNISHED)
        GoldButton("Share", {
            val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, file.name))
        }, icon = R.drawable.ic_share, finish = Finish.BURNISHED)
        GoldButton("Save to tablet", { save.launch(file.name) }, icon = R.drawable.ic_save)
    }) { Text("${file.name} · ${if (file.length() > 1_000_000) "%.1f MB".format(file.length() / 1_000_000f) else "${file.length() / 1000} KB"}${if (format == ExportFormat.WAV) " · lossless" else ""}") }
}
