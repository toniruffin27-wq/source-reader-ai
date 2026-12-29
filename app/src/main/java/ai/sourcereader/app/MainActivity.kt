package ai.sourcereader.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ai.sourcereader.app.ui.SourceReaderApp
import ai.sourcereader.app.widget.ReaderWidgets

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReaderWidgets.dispatchWidgetIntent(intent)
        setContent { SourceReaderApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ReaderWidgets.dispatchWidgetIntent(intent)
    }
}
