package com.audioextractor.app.extract

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Turns decoder output into interleaved 16-bit mono or stereo. The result is in [samples]. */
internal class PcmConverter {
    var samples = ShortArray(0)
        private set
    private var raw = ShortArray(0)

    /** Returns the number of frames now in [samples]. */
    fun convert(buffer: ByteBuffer, encoding: Int, inChannels: Int, outChannels: Int): Int {
        val count = readShorts(buffer.order(ByteOrder.LITTLE_ENDIAN), encoding)
        val frames = count / inChannels
        if (inChannels == outChannels) {
            samples = raw
            return frames
        }
        if (samples === raw || samples.size < frames * outChannels) {
            samples = ShortArray(frames * outChannels)
        }
        mix(raw, inChannels, samples, outChannels, frames)
        return frames
    }

    private fun readShorts(buffer: ByteBuffer, encoding: Int): Int {
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw ExtractionException(ExtractionError.UNSUPPORTED)
        }
        val start = buffer.position()
        val count = buffer.remaining() / bytesPerSample
        if (raw.size < count) raw = ShortArray(count)
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> buffer.asShortBuffer().get(raw, 0, count)
            AudioFormat.ENCODING_PCM_8BIT ->
                for (i in 0 until count) raw[i] = (((buffer.get(start + i).toInt() and 0xFF) - 128) shl 8).toShort()
            // For wider integers the top 16 bits are the sample.
            AudioFormat.ENCODING_PCM_24BIT_PACKED ->
                for (i in 0 until count) raw[i] = buffer.getShort(start + i * 3 + 1)
            AudioFormat.ENCODING_PCM_32BIT ->
                for (i in 0 until count) raw[i] = buffer.getShort(start + i * 4 + 2)
            AudioFormat.ENCODING_PCM_FLOAT ->
                for (i in 0 until count) raw[i] = toShort(buffer.getFloat(start + i * 4) * 32768f)
        }
        return count
    }
}

private const val SIDE = 0.7071f

/** Left-channel share of each input channel, in Android's channel order. Right mirrors it. */
private fun downmixGains(inChannels: Int): Pair<FloatArray, FloatArray> {
    val (left, right) = when (inChannels) {
        // front L, front R, center
        3 -> floatArrayOf(1f, 0f, SIDE) to floatArrayOf(0f, 1f, SIDE)
        // front L, front R, back L, back R
        4 -> floatArrayOf(1f, 0f, SIDE, 0f) to floatArrayOf(0f, 1f, 0f, SIDE)
        // front L, front R, center, back L, back R
        5 -> floatArrayOf(1f, 0f, SIDE, SIDE, 0f) to floatArrayOf(0f, 1f, SIDE, 0f, SIDE)
        // 5.1, 6.1 and 7.1: the fourth channel is the subwoofer, which stereo mixes leave out
        6 -> floatArrayOf(1f, 0f, SIDE, 0f, SIDE, 0f) to floatArrayOf(0f, 1f, SIDE, 0f, 0f, SIDE)
        // 6.1 has a single back channel, then side L and side R
        7 -> floatArrayOf(1f, 0f, SIDE, 0f, SIDE, SIDE, 0f) to floatArrayOf(0f, 1f, SIDE, 0f, SIDE, 0f, SIDE)
        8 -> floatArrayOf(1f, 0f, SIDE, 0f, SIDE, 0f, SIDE, 0f) to
            floatArrayOf(0f, 1f, SIDE, 0f, 0f, SIDE, 0f, SIDE)
        else -> FloatArray(inChannels) { if (it % 2 == 0) 1f else 0f } to
            FloatArray(inChannels) { if (it % 2 == 1) 1f else 0f }
    }
    // Scale so that full volume on every channel at once still cannot clip.
    val total = left.sum()
    return FloatArray(inChannels) { left[it] / total } to FloatArray(inChannels) { right[it] / total }
}

internal fun mix(input: ShortArray, inChannels: Int, output: ShortArray, outChannels: Int, frames: Int) {
    if (inChannels == 1) {
        for (frame in 0 until frames) {
            for (channel in 0 until outChannels) output[frame * outChannels + channel] = input[frame]
        }
        return
    }
    val (leftGains, rightGains) = if (inChannels == 2) {
        floatArrayOf(1f, 0f) to floatArrayOf(0f, 1f)
    } else {
        downmixGains(inChannels)
    }
    for (frame in 0 until frames) {
        var left = 0f
        var right = 0f
        val base = frame * inChannels
        for (channel in 0 until inChannels) {
            left += input[base + channel] * leftGains[channel]
            right += input[base + channel] * rightGains[channel]
        }
        if (outChannels == 2) {
            output[frame * 2] = toShort(left)
            output[frame * 2 + 1] = toShort(right)
        } else {
            output[frame] = toShort((left + right) / 2)
        }
    }
}

private fun toShort(value: Float): Short =
    if (value.isNaN()) 0 else value.roundToInt().coerceIn(-32768, 32767).toShort()
