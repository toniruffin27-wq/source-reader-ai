package ai.sourcereader.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ReaderApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
