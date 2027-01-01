package ai.sourcereader.app

import ai.sourcereader.app.ecosystem.EcoNotify
import ai.sourcereader.app.ui.AppViewModel
import ai.sourcereader.app.ui.SourceReaderScreen
import ai.sourcereader.app.widget.ReaderWidgets
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class MainActivity : FragmentActivity() {
    internal val model: AppViewModel by viewModels { viewModelFactory { initializer { AppViewModel(application) } } }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.light(0, 0), SystemBarStyle.light(0, 0))
        super.onCreate(savedInstanceState)
        setContent { SourceReaderScreen(model) }
        EcoNotify.askOnce(this) { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        if (savedInstanceState == null) receive(intent)
    }

    override fun onStart() {
        super.onStart()
        model.returned()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.left()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** Accepts text, links and files shared from other apps. */
    private fun receive(intent: Intent) {
        if (ReaderWidgets.dispatch(this, model, intent)) return
        if (intent.getBooleanExtra(EXTRA_OPEN_READER, false)) return model.showReader()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { model.importFile(it) }
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                when {
                    stream != null -> model.importFile(stream)
                    text.isNullOrBlank() -> Unit
                    text.matches(Regex("https?://\\S+")) -> model.importLink(text)
                    else -> model.compose(intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty(), text, play = false)
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_READER = "open_reader"
    }
}
