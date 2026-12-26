package com.audioextractor.app.extract

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import java.io.FileOutputStream
import java.io.IOException

/** A new file in one of the phone's shared folders, hidden from other apps until [publish] is called. */
class OutputFile private constructor(private val resolver: ContentResolver, val uri: Uri) {

    suspend fun write(block: suspend (FileOutputStream) -> Unit) {
        val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Cannot open $uri")
        descriptor.use { FileOutputStream(it.fileDescriptor).use { stream -> block(stream) } }
    }

    /** Returns the final file name, which differs from the requested one if that was taken. */
    fun publish(): String {
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            .orEmpty()
    }

    fun discard() {
        resolver.delete(uri, null, null)
    }

    companion object {
        fun create(resolver: ContentResolver, name: String, type: OutputType): OutputFile {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "${safeFileName(name)}.${type.extension}")
                put(MediaStore.MediaColumns.MIME_TYPE, type.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, type.folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = when (type) {
                OutputType.MP3, OutputType.WAV ->
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                OutputType.TXT -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val uri = resolver.insert(collection, values) ?: throw IOException("Cannot create $name")
            return OutputFile(resolver, uri)
        }
    }
}

internal fun safeFileName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        .trim { it.isWhitespace() || it == '.' }
        .take(100)
        .ifEmpty { "Audio" }
