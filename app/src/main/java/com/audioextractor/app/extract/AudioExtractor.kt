package com.audioextractor.app.extract

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class ExtractionError {
    NO_AUDIO, UNREADABLE, UNSUPPORTED, TOO_LONG_FOR_WAV, CANNOT_SAVE,

    // Only when making a transcript
    NO_SPEECH, KEY_REJECTED, NO_CREDIT, CONNECTION, SERVICE, INCOMPLETE_ANSWER,
}

/** [detail] fills the gap in the message shown for [error]: the name of a service, or what it said. */
open class ExtractionException(val error: ExtractionError, cause: Throwable? = null, val detail: String? = null) :
    Exception(listOfNotNull(error.name, detail).joinToString(": "), cause)

/** Decodes the first audio track of [source] and writes it to the sink that [openSink] returns. */
suspend fun extractAudio(
    context: Context,
    source: Uri,
    openSink: (sampleRate: Int, channels: Int) -> PcmSink,
    onProgress: (Float) -> Unit,
) {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    var sink: PcmSink? = null
    try {
        try {
            extractor.setDataSource(context, source, null)
        } catch (e: IOException) {
            throw ExtractionException(ExtractionError.UNREADABLE, e)
        } catch (e: SecurityException) {
            throw ExtractionException(ExtractionError.UNREADABLE, e)
        }

        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
        } ?: throw ExtractionException(ExtractionError.NO_AUDIO)
        extractor.selectTrack(track)
        val trackFormat = extractor.getTrackFormat(track)
        val durationUs = trackFormat.getLongOr(MediaFormat.KEY_DURATION, 0)

        val decoder = openDecoder(trackFormat)
        codec = decoder

        val info = MediaCodec.BufferInfo()
        val converter = PcmConverter()
        var sampleRate = 0
        var channels = 0
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var inputDone = false
        var outputDone = false

        while (!outputDone) {
            currentCoroutineContext().ensureActive()

            while (!inputDone) {
                val index = decoder.dequeueInputBuffer(0)
                if (index < 0) break
                val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                if (size < 0) {
                    decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }

            val index = decoder.dequeueOutputBuffer(info, OUTPUT_TIMEOUT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // Trust the decoder over the file here: HE-AAC files often declare half the real rate.
                val output = decoder.outputFormat
                val newRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (sink != null && newRate != sampleRate) {
                    throw ExtractionException(ExtractionError.UNSUPPORTED)
                }
                sampleRate = newRate
                channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                encoding = output.getIntOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            } else if (index >= 0) {
                if (info.size > 0) {
                    val buffer = decoder.getOutputBuffer(index)!!
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val target = sink ?: openSink(sampleRate, minOf(channels, 2)).also { sink = it }
                    val frames = converter.convert(buffer, encoding, channels, target.channels)
                    target.write(converter.samples, frames)
                    if (durationUs > 0) {
                        onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                    }
                }
                decoder.releaseOutputBuffer(index, false)
                outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            }
        }

        val finished = sink ?: throw ExtractionException(ExtractionError.NO_AUDIO)
        finished.finish()
    } catch (e: MediaCodec.CodecException) {
        throw ExtractionException(ExtractionError.UNSUPPORTED, e)
    } catch (e: IOException) {
        throw ExtractionException(ExtractionError.CANNOT_SAVE, e)
    } finally {
        sink?.close()
        codec?.release()
        extractor.release()
    }
}

private fun openDecoder(format: MediaFormat): MediaCodec {
    var decoder: MediaCodec? = null
    try {
        decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(format, null, null, 0)
        decoder.start()
        return decoder
    } catch (e: Exception) {
        // Thrown as several unrelated types when the phone has no decoder for this audio.
        decoder?.release()
        throw ExtractionException(ExtractionError.UNSUPPORTED, e)
    }
}

private fun MediaFormat.getLongOr(key: String, default: Long) = if (containsKey(key)) getLong(key) else default

private fun MediaFormat.getIntOr(key: String, default: Int) = if (containsKey(key)) getInteger(key) else default

private const val OUTPUT_TIMEOUT_US = 10_000L
