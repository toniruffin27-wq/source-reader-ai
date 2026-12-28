package ai.sourcereader.app.audio

import ai.sourcereader.app.model.VoiceTone
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Signal processing shared by every voice module, so prosody works even on engines without SSML. */
object Dsp {
    const val STUDIO_RATE = 24_000
    private const val FRAME_MS = 10

    /** Pitch-preserving time stretch and duration-preserving pitch shift. */
    fun stretch(input: Pcm, speed: Float = 1f, pitchSemitones: Float = 0f): Pcm {
        val pitch = 2f.pow(pitchSemitones / 12f)
        if (abs(speed - 1f) < 0.01f && abs(pitch - 1f) < 0.003f || input.samples.size < input.rate / 20) return input
        val sonic = SonicAudioProcessor()
        sonic.setSpeed(speed)
        sonic.setPitch(pitch)
        return Wav.fromPcm16(run(sonic, input), input.rate)
    }

    fun resample(input: Pcm, rate: Int = STUDIO_RATE): Pcm {
        if (input.rate == rate || input.samples.isEmpty()) return Pcm(input.samples, rate)
        val sonic = SonicAudioProcessor()
        sonic.setOutputSampleRateHz(rate)
        return Wav.fromPcm16(run(sonic, input), rate)
    }

    private fun run(sonic: SonicAudioProcessor, input: Pcm): ByteArray {
        sonic.configure(AudioProcessor.AudioFormat(input.rate, 1, C.ENCODING_PCM_16BIT))
        sonic.flush()
        val source = Wav.toPcm16(input.samples)
        val out = java.io.ByteArrayOutputStream(source.size)
        fun drain() {
            while (true) {
                val chunk = sonic.output
                if (!chunk.hasRemaining()) return
                val bytes = ByteArray(chunk.remaining())
                chunk.get(bytes)
                out.write(bytes)
            }
        }
        var at = 0
        while (at < source.size) {
            val length = minOf(16_384, source.size - at)
            val buffer = ByteBuffer.allocateDirect(length).order(ByteOrder.nativeOrder())
            buffer.put(source, at, length).flip()
            sonic.queueInput(buffer)
            drain()
            at += length
        }
        sonic.queueEndOfStream()
        drain()
        return out.toByteArray()
    }

    /** Frame energies, one per [FRAME_MS]. */
    fun envelope(pcm: Pcm): FloatArray {
        val frame = pcm.rate * FRAME_MS / 1000
        return FloatArray((pcm.samples.size + frame - 1) / frame) { f ->
            var sum = 0f
            val from = f * frame
            val to = minOf(from + frame, pcm.samples.size)
            for (i in from until to) sum += pcm.samples[i] * pcm.samples[i]
            sqrt(sum / (to - from).coerceAtLeast(1))
        }
    }

    fun trimSilence(pcm: Pcm, keepMs: Int = 25): Pcm {
        val energy = envelope(pcm)
        val threshold = (energy.maxOrNull() ?: 0f) * 0.02f
        val first = energy.indexOfFirst { it > threshold }
        if (first < 0) return pcm
        val last = energy.indexOfLast { it > threshold }
        val frame = pcm.rate * FRAME_MS / 1000
        val keep = pcm.rate * keepMs / 1000
        return fadeEdges(pcm.slice(first * frame - keep, (last + 1) * frame + keep * 2))
    }

    fun fadeEdges(pcm: Pcm, ms: Int = 6): Pcm {
        val n = minOf(pcm.rate * ms / 1000, pcm.samples.size / 2)
        for (i in 0 until n) {
            val g = i.toFloat() / n
            pcm.samples[i] *= g
            pcm.samples[pcm.samples.size - 1 - i] *= g
        }
        return pcm
    }

    /** Brings every voice to the same speech loudness, then catches peaks smoothly. */
    fun level(pcm: Pcm, targetDb: Float = -20f): Pcm {
        val energy = envelope(pcm)
        val gate = (energy.maxOrNull() ?: 0f) * 0.1f
        val voiced = energy.filter { it > gate }
        if (voiced.isEmpty()) return pcm
        val rms = sqrt(voiced.sumOf { (it * it).toDouble() } / voiced.size).toFloat()
        return limit(gain(pcm, (targetDb - 20 * log10(rms.coerceAtLeast(1e-5f))).coerceIn(-18f, 18f)))
    }

    fun gain(pcm: Pcm, db: Float): Pcm {
        val g = 10f.pow(db / 20f)
        return Pcm(FloatArray(pcm.samples.size) { pcm.samples[it] * g }, pcm.rate)
    }

    fun limit(pcm: Pcm, knee: Float = 0.82f): Pcm {
        for (i in pcm.samples.indices) {
            val x = pcm.samples[i]
            val a = abs(x)
            if (a > knee) pcm.samples[i] = (if (x < 0) -1 else 1) * (knee + (1 - knee) * tanh((a - knee) / (1 - knee))) * 0.985f
        }
        return pcm
    }

    /** Turns down audible inhalations: quiet, sustained frames that sit between phrases. */
    fun softenBreaths(pcm: Pcm, reductionDb: Float = 11f): Pcm {
        val energy = envelope(pcm)
        val peak = energy.maxOrNull() ?: return pcm
        val quiet = BooleanArray(energy.size) { energy[it] < peak * 0.085f }
        val target = 10f.pow(-reductionDb / 20f)
        val gains = FloatArray(energy.size) { 1f }
        var i = 0
        while (i < quiet.size) {
            if (!quiet[i]) {
                i++
                continue
            }
            var j = i
            while (j < quiet.size && quiet[j]) j++
            // An "s" or "f" is just as quiet as a breath, but shorter and pressed against a vowel, so
            // only long gaps inside the clip qualify and their edges are left alone.
            if (i > 0 && j < quiet.size && j - i >= 16) for (f in i + 5 until j - 6) gains[f] = target
            i = j
        }
        val frame = pcm.rate * FRAME_MS / 1000
        var current = 1f
        val out = FloatArray(pcm.samples.size) { s ->
            current += (gains[s / frame] - current) * 0.004f
            pcm.samples[s] * current
        }
        return Pcm(out, pcm.rate)
    }

    /** Applies a designed narrator's colour. Rate and pauses are handled by the renderer. */
    fun colour(input: Pcm, tone: VoiceTone): Pcm {
        if (tone.isNeutral) return input
        var pcm = stretch(input, 1f, tone.pitchSemitones)
        if (tone.warmth != 0f) {
            pcm = shelf(pcm, 240f, tone.warmth * 6f, low = true)
            if (tone.warmth > 0) pcm = shelf(pcm, 4200f, tone.warmth * -2.5f, low = false)
        }
        if (tone.brightness != 0f) pcm = shelf(pcm, 3600f, tone.brightness * 7f, low = false)
        if (tone.intimacy > 0f) pcm = compress(pcm, tone.intimacy)
        if (tone.room > 0f) pcm = room(pcm, tone.room)
        return limit(pcm)
    }

    private fun shelf(pcm: Pcm, frequency: Float, db: Float, low: Boolean): Pcm {
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * frequency / pcm.rate
        val alpha = sin(w) / 2 * sqrt(2.0)
        val c = cos(w)
        val k = 2 * sqrt(a) * alpha
        val s = if (low) 1.0 else -1.0
        val b0 = a * ((a + 1) - s * (a - 1) * c + k)
        val b1 = s * 2 * a * ((a - 1) - s * (a + 1) * c)
        val b2 = a * ((a + 1) - s * (a - 1) * c - k)
        val a0 = (a + 1) + s * (a - 1) * c + k
        val a1 = s * -2 * ((a - 1) + s * (a + 1) * c)
        val a2 = (a + 1) + s * (a - 1) * c - k
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        return Pcm(FloatArray(pcm.samples.size) {
            val x = pcm.samples[it].toDouble()
            val y = (b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x; y2 = y1; y1 = y
            y.toFloat()
        }, pcm.rate)
    }

    /** Close-mic feel: gentle compression that lifts quiet detail. */
    private fun compress(pcm: Pcm, amount: Float): Pcm {
        var envelope = 0f
        val threshold = 0.08f
        val ratio = 1f + amount * 2.2f
        val makeup = 1f + amount * 0.45f
        return Pcm(FloatArray(pcm.samples.size) {
            val x = pcm.samples[it]
            val level = abs(x)
            envelope += (level - envelope) * if (level > envelope) 0.02f else 0.0006f
            val g = if (envelope > threshold) (threshold * (envelope / threshold).pow(1 / ratio)) / envelope else 1f
            x * g * makeup
        }, pcm.rate)
    }

    /** Small diffuse room (four combs into two all-passes). The tail extends the clip slightly. */
    private fun room(pcm: Pcm, amount: Float): Pcm {
        val scale = pcm.rate / 44_100f
        val tail = (pcm.rate * 0.18f * (0.5f + amount)).toInt()
        val length = pcm.samples.size + tail
        val wet = FloatArray(length)
        val decay = 0.62f + amount * 0.2f
        for (delay in intArrayOf(1116, 1277, 1422, 1617)) {
            val line = FloatArray((delay * scale).toInt())
            var at = 0
            var damp = 0f
            for (i in 0 until length) {
                val x = if (i < pcm.samples.size) pcm.samples[i] else 0f
                val y = line[at]
                damp += (y - damp) * 0.55f
                line[at] = x + damp * decay
                at = (at + 1) % line.size
                wet[i] += y * 0.25f
            }
        }
        for (delay in intArrayOf(556, 225)) {
            val line = FloatArray((delay * scale).toInt())
            var at = 0
            for (i in 0 until length) {
                val delayed = line[at]
                val y = delayed - wet[i] * 0.5f
                line[at] = wet[i] + delayed * 0.5f
                wet[i] = y
                at = (at + 1) % line.size
            }
        }
        val mix = amount * 0.42f
        val fade = tail / 2
        return Pcm(FloatArray(length) {
            val dry = if (it < pcm.samples.size) pcm.samples[it] else 0f
            val g = if (it > length - fade) (length - it).toFloat() / fade else 1f
            dry * (1 - mix * 0.3f) + wet[it] * mix * g
        }, pcm.rate)
    }
}
