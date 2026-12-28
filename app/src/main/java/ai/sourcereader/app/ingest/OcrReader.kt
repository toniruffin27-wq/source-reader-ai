package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.PageLine
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** On-device text recognition for camera pages, photos, and PDFs that are only pictures. */
class OcrReader(private val context: Context) {
    suspend fun images(uris: List<Uri>, onProgress: (Int) -> Unit): List<List<PageLine>> = withContext(Dispatchers.IO) {
        uris.mapIndexed { index, uri ->
            ensureActive()
            onProgress(index)
            recognize(load(uri))
        }
    }

    suspend fun pdf(bytes: ByteArray, onProgress: (Int, Int) -> Unit): List<List<PageLine>> = withContext(Dispatchers.IO) {
        val file = File.createTempFile("scan", ".pdf", context.cacheDir)
        try {
            file.writeBytes(bytes)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    (0 until minOf(renderer.pageCount, MAX_PAGES)).map { index ->
                        ensureActive()
                        onProgress(index + 1, renderer.pageCount)
                        renderer.openPage(index).use { page ->
                            val scale = 2000f / maxOf(page.width, page.height)
                            val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }.let { recognize(it) }
                    }
                }
            }
        } finally {
            file.delete()
        }
    }

    private fun load(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0) { "That image could not be opened." }
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (inSampleSize * 2) >= 2400) inSampleSize *= 2
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("That image could not be opened.")
        val degrees = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        if (degrees == 0) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }

    private suspend fun recognize(bitmap: Bitmap): List<PageLine> {
        val result = suspendCancellableCoroutine { continuation ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
                .addOnCompleteListener { recognizer.close() }
        }
        val height = bitmap.height.toFloat()
        bitmap.recycle()
        return result.textBlocks.flatMap { block ->
            block.lines.mapIndexed { index, line ->
                val box = line.boundingBox
                // Line boxes vary with ascenders, so sizes are rounded to keep them from looking like headings.
                val size = box?.height()?.let { (it / height * 100).coerceAtLeast(0.5f) } ?: 0f
                PageLine(line.text, (box?.exactCenterY() ?: 0f) / height, Math.round(size * 1.4f) / 1.4f, if (index == 0) 2f else 1.2f, 0f)
            }
        }
    }

    private companion object {
        const val MAX_PAGES = 400
    }
}
