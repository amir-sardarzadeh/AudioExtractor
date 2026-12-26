package com.audioextractor.app.extract

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmTest {
    private fun shorts(vararg values: Int) = ShortArray(values.size) { values[it].toShort() }

    private fun mixed(input: ShortArray, from: Int, to: Int): ShortArray {
        val frames = input.size / from
        return ShortArray(frames * to).also { mix(input, from, it, to, frames) }
    }

    @Test
    fun surroundKeepsLeftAndRightApartAndDropsSubwoofer() {
        val leftOnly = mixed(shorts(10000, 0, 0, 0, 0, 0), 6, 2)
        assertEquals(0, leftOnly[1].toInt())
        assertEquals(true, leftOnly[0] > 4000)
        assertArrayEquals(shorts(0, 0), mixed(shorts(0, 0, 0, 10000, 0, 0), 6, 2))
        val center = mixed(shorts(0, 0, 10000, 0, 0, 0), 6, 2)
        assertEquals(center[0], center[1])
    }

    @Test
    fun surroundAtFullVolumeDoesNotWrapAround() {
        for (channels in 3..8) {
            val loud = mixed(ShortArray(channels) { Short.MAX_VALUE }, channels, 2)
            assertEquals("$channels channels", true, loud.all { it > 32000 })
        }
    }

    @Test
    fun monoAndStereoConvertBothWays() {
        assertArrayEquals(shorts(5, 5, -7, -7), mixed(shorts(5, -7), 1, 2))
        assertArrayEquals(shorts(200, -200), mixed(shorts(100, 300, -100, -300), 2, 1))
    }

    @Test
    fun converterReadsFloatAnd24Bit() {
        val converter = PcmConverter()
        val floats = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(0.5f).putFloat(-1f).putFloat(2f).flip() as ByteBuffer
        assertEquals(3, converter.convert(floats, 4, 1, 1)) // ENCODING_PCM_FLOAT
        assertArrayEquals(shorts(16384, -32768, 32767), converter.samples.copyOf(3))

        val packed = ByteBuffer.wrap(byteArrayOf(0x11, 0x34, 0x12, 0x00, 0x00, 0x80.toByte()))
        assertEquals(2, converter.convert(packed, 21, 1, 1)) // ENCODING_PCM_24BIT_PACKED
        assertArrayEquals(shorts(0x1234, -32768), converter.samples.copyOf(2))
    }

    @Test
    fun wavHeaderDescribesTheAudio() {
        val header = ByteBuffer.wrap(wavHeader(44100, 2, 1000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1036, header.getInt(4))
        assertEquals(2, header.getShort(22).toInt())
        assertEquals(44100, header.getInt(24))
        assertEquals(176400, header.getInt(28))
        assertEquals(1000, header.getInt(40))
    }

    @Test
    fun mp3RatesAreAlwaysAllowedOnes() {
        assertEquals(44100, mp3SampleRate(44100))
        assertEquals(48000, mp3SampleRate(96000))
        assertEquals(8000, mp3SampleRate(7350))
    }

    @Test
    fun fileNamesAreMadeSafe() {
        assertEquals("a_b_c", safeFileName("a/b:c"))
        assertEquals("hidden", safeFileName(" .hidden. "))
        assertEquals("Audio", safeFileName("..."))
        assertEquals("تولد ۱۴۰۵", safeFileName("تولد ۱۴۰۵"))
    }
}
