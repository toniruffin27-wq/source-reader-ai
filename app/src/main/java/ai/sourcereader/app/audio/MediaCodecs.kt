package ai.sourcereader.app.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteOrder

object AudioDecoder {
    /** Decodes whatever a self-hosted endpoint returns (WAV, MP3, Opus, AAC, FLAC…). */
    fun decode(bytes: ByteArray, workDirectory: File): Pcm {
        if (Wav.isWav(bytes)) return Wav.read(bytes)
        val file = File.createTempFile("decode", ".bin", workDirectory)
        try {
            file.writeBytes(bytes)
            return decodeFile(file)
        } finally {
            file.delete()
        }
    }

    private fun decodeFile(file: File): Pcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
                ?: error("The voice endpoint returned no playable audio.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val out = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var sentEnd = false
            while (true) {
                if (!sentEnd) {
                    val input = codec.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEnd = true
                        } else {
                            codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (output >= 0) {
                    val chunk = ByteArray(info.size)
                    codec.getOutputBuffer(output)!!.apply { position(info.offset) }.get(chunk)
                    out.write(chunk)
                    codec.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return Wav.fromPcm16(out.toByteArray(), rate, channels)
        } finally {
            codec?.release()
            extractor.release()
        }
    }
}

/** Streams mono PCM into an AAC `.m4a`, so exporting a whole chapter never holds it in memory. */
class M4aWriter(file: File, private val rate: Int, bitRate: Int = 96_000) : AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var written = 0L

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    fun write(pcm: Pcm) {
        require(pcm.rate == rate)
        val bytes = Wav.toPcm16(pcm.samples)
        var at = 0
        while (at < bytes.size) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val buffer = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
                val size = minOf(buffer.remaining(), bytes.size - at) and 1.inv()
                buffer.put(bytes, at, size)
                codec.queueInputBuffer(index, 0, size, written * 1_000_000 / rate, 0)
                at += size
                written += size / 2
            }
            drain(false)
        }
    }

    override fun close() {
        try {
            var index = codec.dequeueInputBuffer(10_000)
            while (index < 0) {
                drain(false)
                index = codec.dequeueInputBuffer(10_000)
            }
            codec.queueInputBuffer(index, 0, 0, written * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            if (track >= 0) muxer.stop()
        } finally {
            codec.release()
            muxer.release()
        }
    }

    private fun drain(untilEnd: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && track >= 0) muxer.writeSampleData(track, buffer, info)
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                !untilEnd -> return
            }
        }
    }
}
