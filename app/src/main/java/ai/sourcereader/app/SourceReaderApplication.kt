package ai.sourcereader.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class SourceReaderApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        graph = AppGraph(this).also { it.start() }
    }
}
