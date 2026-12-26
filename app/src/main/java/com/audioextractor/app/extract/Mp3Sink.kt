package com.audioextractor.app.extract

import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

class Mp3Sink(
    private val file: FileOutputStream,
    sampleRate: Int,
    override val channels: Int,
    kbps: Int,
    outputRate: Int = mp3SampleRate(sampleRate),
) : PcmSink {
    private val out = BufferedOutputStream(file, 1 shl 16)
    private val encoder = Mp3Encoder(sampleRate, mp3SampleRate(outputRate), channels, kbps)

    override fun write(samples: ShortArray, frames: Int) {
        val size = encoder.encode(samples, frames)
        out.write(encoder.buffer, 0, size)
    }

    override fun finish() {
        out.write(encoder.buffer, 0, encoder.flush())
        out.flush()
        val infoSize = encoder.infoFrame()
        if (infoSize > 0) file.channel.write(ByteBuffer.wrap(encoder.buffer, 0, infoSize), 0)
    }

    override fun close() = encoder.close()
}

/** Thin wrapper around the LAME library. Each call leaves its result in [buffer]. */
internal class Mp3Encoder(sampleRate: Int, outputRate: Int, channels: Int, kbps: Int) {
    var buffer = ByteArray(MIN_BUFFER)
        private set
    private var handle = nativeOpen(sampleRate, outputRate, channels, kbps)

    init {
        check(handle != 0L) { "LAME rejected $sampleRate Hz, $channels channels, $kbps kbps" }
    }

    fun encode(samples: ShortArray, frames: Int): Int {
        // LAME's documented worst case is 1.25 bytes per frame plus 7200.
        val needed = frames * 2 + MIN_BUFFER
        if (buffer.size < needed) buffer = ByteArray(needed)
        return checked(nativeEncode(handle, samples, frames, buffer))
    }

    fun flush(): Int = checked(nativeFlush(handle, buffer))

    fun infoFrame(): Int = nativeInfoFrame(handle, buffer)

    fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0
    }

    private fun checked(size: Int): Int {
        check(size >= 0) { "LAME error $size" }
        return size
    }

    private companion object {
        const val MIN_BUFFER = 7200

        init {
            System.loadLibrary("mp3encoder")
        }

        @JvmStatic
        external fun nativeOpen(inRate: Int, outRate: Int, channels: Int, kbps: Int): Long

        @JvmStatic
        external fun nativeEncode(handle: Long, pcm: ShortArray, frames: Int, out: ByteArray): Int

        @JvmStatic
        external fun nativeFlush(handle: Long, out: ByteArray): Int

        @JvmStatic
        external fun nativeInfoFrame(handle: Long, out: ByteArray): Int

        @JvmStatic
        external fun nativeClose(handle: Long)
    }
}

/** MP3 only allows these sample rates; anything else is resampled to the next one up. */
internal fun mp3SampleRate(sampleRate: Int): Int =
    intArrayOf(8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000)
        .firstOrNull { it >= sampleRate } ?: 48000
