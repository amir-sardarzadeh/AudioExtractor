package com.audioextractor.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.StringRes
import com.audioextractor.app.extract.ExtractionError
import com.audioextractor.app.extract.OutputFormat
import com.audioextractor.app.extract.OutputType
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

sealed interface Status {
    data object Waiting : Status
    data class Running(val stage: Stage, val progress: Float) : Status

    /** [notSmoothed] is why a transcript was saved without the smoothing that was asked for. */
    data class Done(
        val uri: Uri,
        val fileName: String,
        val type: OutputType,
        val notSmoothed: Failed? = null,
    ) : Status

    data class Failed(val error: ExtractionError, val detail: String? = null) : Status
}

enum class Stage(@StringRes val title: Int) {
    EXTRACTING(R.string.stage_extracting),
    PREPARING(R.string.stage_preparing),
    TRANSCRIBING(R.string.stage_transcribing),
    SMOOTHING(R.string.stage_smoothing),
}

data class VideoItem(
    val id: Long,
    val source: Uri,
    val name: String,
    val durationMs: Long,
    val status: Status = Status.Waiting,
)

data class ExtractionState(
    val items: List<VideoItem> = emptyList(),
    val format: OutputFormat = OutputFormat(),
    val running: Boolean = false,
) {
    val waiting: Int get() = items.count { it.status == Status.Waiting }
}

/** The list shown on screen. Shared so that the service can keep updating it without the screen. */
object ExtractionStore {
    private val mutableState = MutableStateFlow(ExtractionState())
    private val nextId = AtomicLong()

    val state = mutableState.asStateFlow()

    suspend fun add(context: Context, videos: List<Uri>) {
        val items = withContext(Dispatchers.IO) { videos.map { describe(context, it) } }
        mutableState.update { it.copy(items = items + it.items) }
    }

    fun remove(id: Long) = mutableState.update { state ->
        state.copy(items = state.items.filterNot { it.id == id })
    }

    fun rename(id: Long, name: String) = updateItem(id) { it.copy(name = name) }

    fun setStatus(id: Long, status: Status) = updateItem(id) { it.copy(status = status) }

    fun setFormat(format: OutputFormat) = mutableState.update { it.copy(format = format) }

    fun setRunning(running: Boolean) = mutableState.update { it.copy(running = running) }

    private fun updateItem(id: Long, change: (VideoItem) -> VideoItem) = mutableState.update { state ->
        state.copy(items = state.items.map { if (it.id == id) change(it) else it })
    }

    private fun describe(context: Context, video: Uri): VideoItem {
        var durationMs = 0L
        var recorded: String? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, video)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            recorded = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
        } catch (e: RuntimeException) {
            // Not fatal here: extraction reports a proper error if the video really is unreadable.
            Log.w(TAG, "No metadata for $video", e)
        } finally {
            retriever.release()
        }

        val fileName = displayName(context, video)?.substringBeforeLast('.').orEmpty()
        // Android's photo picker hides real file names and reports an internal number instead.
        val name = if (fileName.isEmpty() || fileName.all(Char::isDigit)) {
            context.getString(R.string.video_from_date, NAME_DATE.format(parseRecordingDate(recorded) ?: LocalDateTime.now()))
        } else {
            fileName
        }
        return VideoItem(nextId.incrementAndGet(), video, name, durationMs)
    }

    private fun displayName(context: Context, video: Uri): String? = try {
        context.contentResolver.query(video, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: RuntimeException) {
        Log.w(TAG, "No name for $video", e)
        null
    }

    private const val TAG = "ExtractionStore"
    private val NAME_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")
}

private val METADATA_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSS'Z'")

/** Parses the UTC date stored in a video. Files without one report 1904 or 1970. */
internal fun parseRecordingDate(value: String?, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? = try {
    value?.let { LocalDateTime.parse(it, METADATA_DATE) }
        ?.takeIf { it.year > 1970 }
        ?.atOffset(ZoneOffset.UTC)?.atZoneSameInstant(zone)?.toLocalDateTime()
} catch (e: DateTimeParseException) {
    null
}
