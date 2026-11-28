package dev.counterproof.app.presentation.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** Desktop: one [SourceDataLine] opened on demand and closed after idle (no `Clip` handles to leak on Windows). */
actual fun createPlatformStudioSound(): StudioSoundEngine = DefaultStudioSound(sink = JvmAudioSink(), dispatcher = Dispatchers.IO.limitedParallelism(1), initiallyEnabled = false)

internal class JvmAudioSink : AudioSink {
    private var line: SourceDataLine? = null
    private var bytes = ByteArray(0)

    override fun open(sampleRate: Int, channels: Int): Boolean {
        if (line != null) return true
        return try {
            val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
            val l = AudioSystem.getSourceDataLine(format)
            // ≈ 40 ms of buffer: low latency, still safe against scheduler hiccups.
            l.open(format, sampleRate / 25 * channels * 2)
            l.start()
            line = l
            true
        } catch (_: Throwable) {
            close()
            false
        }
    }

    override fun write(pcm: ShortArray, frames: Int) {
        val l = line ?: return
        val samples = frames * 2
        if (bytes.size < samples * 2) bytes = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val s = pcm[i].toInt()
            bytes[2 * i] = s.toByte()
            bytes[2 * i + 1] = (s shr 8).toByte()
        }
        try {
            l.write(bytes, 0, samples * 2)
        } catch (_: Throwable) {
            close()
        }
    }

    override fun flush() {
        try {
            line?.flush()
        } catch (_: Throwable) {
        }
    }

    override fun close() {
        val l = line ?: return
        line = null
        try {
            l.stop()
            l.flush()
            l.close()
        } catch (_: Throwable) {
        }
    }
}
