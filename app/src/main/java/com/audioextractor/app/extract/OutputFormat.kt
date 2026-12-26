package com.audioextractor.app.extract

import com.audioextractor.app.transcribe.TranscriptOptions

/** [folder] is where Android lets apps save that kind of file. */
enum class OutputType(val extension: String, val mimeType: String, val folder: String) {
    MP3("mp3", "audio/mpeg", "Music/Audio Extractor"),
    WAV("wav", "audio/x-wav", "Music/Audio Extractor"),
    TXT("txt", "text/plain", "Documents/Audio Extractor"),
}

data class OutputFormat(
    val type: OutputType = OutputType.MP3,
    val kbps: Int = 192,
    val transcript: TranscriptOptions = TranscriptOptions(),
)
