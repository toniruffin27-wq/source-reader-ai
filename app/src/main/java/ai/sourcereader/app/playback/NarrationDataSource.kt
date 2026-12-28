package ai.sourcereader.app.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import ai.sourcereader.app.data.CachedClip
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Lets the media player treat unsynthesised sentences as ordinary files. Opening a sentence renders
 * it, so the player's own look-ahead decides how far to work in advance.
 */
class NarrationDataSource(private val render: suspend (Uri) -> CachedClip) : BaseDataSource(false) {
    private val file = FileDataSource()
    private var address: Uri? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        address = dataSpec.uri
        transferInitializing(dataSpec)
        val clip = try {
            runBlocking { render(dataSpec.uri) }
        } catch (interrupted: InterruptedException) {
            throw InterruptedIOException()
        } catch (cancelled: CancellationException) {
            throw InterruptedIOException()
        } catch (failure: Exception) {
            throw IOException(failure.message ?: "This sentence could not be spoken.", failure)
        }
        val length = file.open(dataSpec.buildUpon().setUri(Uri.fromFile(clip.file)).build())
        opened = true
        transferStarted(dataSpec)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = file.read(buffer, offset, length)
        if (read != C.RESULT_END_OF_INPUT) bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = address

    override fun close() {
        file.close()
        address = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val render: suspend (Uri) -> CachedClip) : DataSource.Factory {
        override fun createDataSource() = NarrationDataSource(render)
    }
}
