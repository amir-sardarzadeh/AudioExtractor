package com.audioextractor.app.extract

import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavSink(
    private val file: FileOutputStream,
    private val sampleRate: Int,
    override val channels: Int,
) : PcmSink {
    private val out = BufferedOutputStream(file, 1 shl 16)
    private var dataBytes = 0L
    private var scratch = ByteBuffer.allocate(0)

    init {
        out.write(wavHeader(sampleRate, channels, 0))
    }

    override fun write(samples: ShortArray, frames: Int) {
        val count = frames * channels
        val bytes = count * 2
        // The sizes in a WAV header are 32-bit, so the format stops at 4 GB.
        if (dataBytes + bytes > MAX_DATA_BYTES) throw ExtractionException(ExtractionError.TOO_LONG_FOR_WAV)
        if (scratch.capacity() < bytes) {
            scratch = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        }
        scratch.clear()
        scratch.asShortBuffer().put(samples, 0, count)
        out.write(scratch.array(), 0, bytes)
        dataBytes += bytes
    }

    override fun finish() {
        out.flush()
        file.channel.write(ByteBuffer.wrap(wavHeader(sampleRate, channels, dataBytes)), 0)
    }

    override fun close() = Unit

    private companion object {
        const val MAX_DATA_BYTES = 0xFFFFFFFFL - WAV_HEADER_BYTES
    }
}

internal const val WAV_HEADER_BYTES = 44

internal fun wavHeader(sampleRate: Int, channels: Int, dataBytes: Long): ByteArray {
    val frameBytes = channels * 2
    return ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt((dataBytes + WAV_HEADER_BYTES - 8).toInt())
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1) // PCM
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(sampleRate * frameBytes)
        putShort(frameBytes.toShort())
        putShort(16)
        put("data".toByteArray())
        putInt(dataBytes.toInt())
    }.array()
}
