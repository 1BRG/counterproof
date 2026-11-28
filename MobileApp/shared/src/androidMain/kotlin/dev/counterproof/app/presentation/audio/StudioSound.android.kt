package dev.counterproof.app.presentation.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/**
 * Android: one [AudioTrack] in `MODE_STREAM`, opened on demand and released after idle. `USAGE_GAME` routes it to the
 * Media volume slider, so cues follow the media volume and still play when the ringer is on Vibrate.
 */
actual fun createPlatformStudioSound(): StudioSoundEngine = DefaultStudioSound(sink = AndroidAudioSink(), dispatcher = Dispatchers.IO.limitedParallelism(1), initiallyEnabled = false)

internal class AndroidAudioSink : AudioSink {
    private var track: AudioTrack? = null

    override fun open(sampleRate: Int, channels: Int): Boolean {
        if (track != null) return true
        return try {
            val mask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val min = AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return false
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(mask)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, sampleRate / 25 * channels * 2))
                .build()
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                t.release()
                return false
            }
            t.play()
            track = t
            true
        } catch (_: Throwable) {
            close()
            false
        }
    }

    override fun write(pcm: ShortArray, frames: Int) {
        val t = track ?: return
        try {
            if (t.write(pcm, 0, frames * 2, AudioTrack.WRITE_BLOCKING) < 0) close()
        } catch (_: Throwable) {
            close()
        }
    }

    override fun flush() {
        try {
            track?.let {
                it.pause()
                it.flush()
                it.play()
            }
        } catch (_: Throwable) {
        }
    }

    override fun close() {
        val t = track ?: return
        track = null
        try {
            t.pause()
            t.flush()
            t.stop()
        } catch (_: Throwable) {
        } finally {
            t.release()
        }
    }
}
