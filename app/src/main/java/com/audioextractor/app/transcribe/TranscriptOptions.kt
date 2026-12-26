package com.audioextractor.app.transcribe

/** [chunkSeconds] is how much sound goes into one request. Google refuses more than a minute. */
enum class SpeechService(val label: String, val chunkSeconds: Int) {
    OPENAI("OpenAI", 120),
    GOOGLE("Google", 55),
}

/** [description] is what the smoothing model is told about the recording. */
enum class SpokenLanguage(val description: String?) {
    PERSIAN("Persian (Farsi)"),
    KURDISH("Central Kurdish (Sorani)"),
    ARABIC("Arabic"),
    AUTO(null),
}

data class TranscriptOptions(
    val language: SpokenLanguage = SpokenLanguage.PERSIAN,
    val service: SpeechService = SpeechService.OPENAI,
    val smooth: Boolean = true,
) {
    /** Every service this job sends something to. */
    val services: Set<SpeechService>
        get() = if (smooth) setOf(service, SpeechService.OPENAI) else setOf(service)
}
