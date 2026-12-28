package ai.sourcereader.app.audio

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/** Mono audio in -1..1. */
class Pcm(val samples: FloatArray, val rate: Int) {
    val durationMs: Long get() = samples.size * 1000L / rate
    fun msToIndex(ms: Long): Int = (ms * rate / 1000).coerceIn(0, samples.size.toLong()).toInt()
    fun slice(from: Int, to: Int) = Pcm(samples.copyOfRange(from.coerceIn(0, samples.size), to.coerceIn(from.coerceIn(0, samples.size), samples.size)), rate)

    companion object {
        fun silence(ms: Int, rate: Int) = Pcm(FloatArray((ms.toLong() * rate / 1000).toInt().coerceAtLeast(0)), rate)

        fun concat(parts: List<Pcm>, rate: Int): Pcm {
            val out = FloatArray(parts.sumOf { it.samples.size })
            var at = 0
            for (part in parts) {
                require(part.rate == rate) { "Mixed sample rates." }
                part.samples.copyInto(out, at)
                at += part.samples.size
            }
            return Pcm(out, rate)
        }
    }
}

object Wav {
    private const val HEADER = 44

    fun header(sampleCount: Long, rate: Int): ByteArray {
        val dataBytes = (sampleCount * 2).coerceAtMost(0xFFFFFFFFL - HEADER)
        return ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt((dataBytes + 36).toInt()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataBytes.toInt())
        }.array()
    }

    fun toPcm16(samples: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buffer.putShort((s.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort())
        return buffer.array()
    }

    fun fromPcm16(bytes: ByteArray, rate: Int, channels: Int = 1, offset: Int = 0, length: Int = bytes.size - offset): Pcm {
        val shorts = ByteBuffer.wrap(bytes, offset, length - length % (2 * channels)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = shorts.remaining() / channels
        return Pcm(FloatArray(frames) { frame ->
            var sum = 0f
            for (c in 0 until channels) sum += shorts.get(frame * channels + c)
            sum / channels / 32768f
        }, rate)
    }

    fun write(file: File, pcm: Pcm) = file.outputStream().use { write(it, pcm) }

    fun write(stream: OutputStream, pcm: Pcm) {
        stream.write(header(pcm.samples.size.toLong(), pcm.rate))
        stream.write(toPcm16(pcm.samples))
    }

    fun isWav(bytes: ByteArray) = bytes.size > 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE"

    /** Tolerates the zero or 0xFFFFFFFF sizes that streaming servers write into their headers. */
    fun read(bytes: ByteArray): Pcm {
        require(isWav(bytes)) { "Not a WAV file." }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        var format = 1
        var channels = 1
        var rate = 24_000
        var bits = 16
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4, Charsets.US_ASCII)
            val declared = buffer.getInt(at + 4).toLong() and 0xFFFFFFFFL
            val start = at + 8
            if (id == "fmt ") {
                format = buffer.getShort(start).toInt() and 0xFFFF
                channels = buffer.getShort(start + 2).toInt().coerceAtLeast(1)
                rate = buffer.getInt(start + 4)
                bits = buffer.getShort(start + 14).toInt()
            } else if (id == "data") {
                val available = bytes.size - start
                val length = if (declared == 0L || declared > available) available else declared.toInt()
                return when {
                    bits == 16 -> fromPcm16(bytes, rate, channels, start, length)
                    bits == 32 && format == 3 -> {
                        val floats = ByteBuffer.wrap(bytes, start, length - length % (4 * channels)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                        Pcm(FloatArray(floats.remaining() / channels) { floats.get(it * channels) }, rate)
                    }
                    else -> error("Unsupported WAV encoding ($bits-bit).")
                }
            }
            at = (start + declared + (declared and 1)).coerceAtMost(bytes.size.toLong()).toInt()
        }
        error("This WAV file has no audio data.")
    }
}

fun FloatArray.peak(): Float = maxOfOrNull { abs(it) } ?: 0f
