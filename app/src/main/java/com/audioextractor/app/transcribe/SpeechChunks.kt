package com.audioextractor.app.transcribe

import com.audioextractor.app.extract.Mp3Sink
import com.audioextractor.app.extract.PcmSink
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** Cuts the sound into small MP3 files in [folder], in pauses where it can, ready to upload. */
class SpeechChunkSink(
    private val folder: File,
    private val sampleRate: Int,
    maxSeconds: Int,
) : PcmSink {
    override val channels = 1
    val files = mutableListOf<File>()

    private val pending = ShortArray(sampleRate * maxSeconds)
    private var filled = 0

    override fun write(samples: ShortArray, frames: Int) {
        var taken = 0
        while (taken < frames) {
            val count = minOf(frames - taken, pending.size - filled)
            samples.copyInto(pending, filled, taken, taken + count)
            filled += count
            taken += count
            if (filled == pending.size) saveFirst(quietestCut(pending, sampleRate))
        }
    }

    override fun finish() = saveFirst(filled)

    override fun close() = Unit

    private fun saveFirst(count: Int) {
        // Speech services make up words for silence and refuse very short files.
        val worthSending = count > sampleRate / 3 && (0 until count).any { abs(pending[it].toInt()) > SILENCE }
        if (worthSending) {
            val file = File(folder, "part-%04d.mp3".format(files.size + 1))
            FileOutputStream(file).use { out ->
                Mp3Sink(out, sampleRate, 1, UPLOAD_KBPS, minOf(sampleRate, UPLOAD_RATE)).use { mp3 ->
                    for (start in 0 until count step sampleRate) {
                        val end = minOf(start + sampleRate, count)
                        mp3.write(pending.copyOfRange(start, end), end - start)
                    }
                    mp3.finish()
                }
            }
            files += file
        }
        pending.copyInto(pending, 0, count, filled)
        filled -= count
    }

    private companion object {
        const val SILENCE = 60 // of 32768, about -55 dB

        // What speech models listen at, and enough bits to keep it clear: about 0.5 MB per minute.
        const val UPLOAD_RATE = 16000
        const val UPLOAD_KBPS = 64
    }
}

/** The middle of the quietest moment in the last quarter of [samples], where a cut is least likely to split a word. */
internal fun quietestCut(samples: ShortArray, sampleRate: Int): Int {
    val window = sampleRate * 3 / 10
    var best = samples.size
    var bestLoudness = Long.MAX_VALUE
    var start = samples.size * 3 / 4
    while (start + window <= samples.size) {
        var loudness = 0L
        for (i in start until start + window) loudness += abs(samples[i].toInt())
        if (loudness < bestLoudness) {
            bestLoudness = loudness
            best = start + window / 2
        }
        start += window / 3
    }
    return best
}
