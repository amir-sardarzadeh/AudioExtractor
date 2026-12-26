package com.audioextractor.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.audioextractor.app.extract.ExtractionError
import com.audioextractor.app.extract.ExtractionException
import com.audioextractor.app.extract.Mp3Sink
import com.audioextractor.app.extract.OutputFile
import com.audioextractor.app.extract.OutputFormat
import com.audioextractor.app.extract.OutputType
import com.audioextractor.app.extract.WavSink
import com.audioextractor.app.extract.extractAudio
import com.audioextractor.app.transcribe.GoogleAccount
import com.audioextractor.app.transcribe.GoogleSpeech
import com.audioextractor.app.transcribe.OpenAiSpeech
import com.audioextractor.app.transcribe.Settings
import com.audioextractor.app.transcribe.SpeechChunkSink
import com.audioextractor.app.transcribe.SpeechService
import com.audioextractor.app.transcribe.TextSmoother
import com.audioextractor.app.transcribe.TranscriptOptions
import com.audioextractor.app.transcribe.inParallel
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Works through the waiting videos one by one, even while the app is in the background. */
class ExtractionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var job: Job? = null
    private var lastStartId = 0
    private var lastNotified = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel() ?: stopSelf(startId)
            return START_NOT_STICKY
        }
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val transcribing = ExtractionStore.state.value.format.type == OutputType.TXT
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && !transcribing) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        startForeground(NOTIFICATION_ID, notification(null, Stage.PREPARING, 0f), type)
        if (job == null) job = scope.launch { extractAll() }
        return START_NOT_STICKY
    }

    /** Android limits background work to a few hours a day and calls this when time is up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun extractAll() {
        val wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioExtractor:extraction")
        wakeLock.acquire(TimeUnit.HOURS.toMillis(6))
        try {
            while (currentCoroutineContext().isActive) {
                val item = ExtractionStore.state.value.items.firstOrNull { it.status == Status.Waiting } ?: break
                extract(item)
            }
        } finally {
            wakeLock.release()
            job = null
            ExtractionStore.setRunning(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStartId)
        }
    }

    private suspend fun extract(item: VideoItem) {
        val format = ExtractionStore.state.value.format
        val status = try {
            withContext(Dispatchers.IO) {
                if (format.type == OutputType.TXT) transcribe(item, format.transcript) else saveAudio(item, format)
            }
        } catch (e: CancellationException) {
            Status.Waiting
        } catch (e: Exception) {
            Log.e(TAG, "Could not extract ${item.source}", e)
            failure(e)
        }
        ExtractionStore.setStatus(item.id, status)
    }

    private suspend fun saveAudio(item: VideoItem, format: OutputFormat): Status {
        report(item, Stage.EXTRACTING, 0f)
        return save(item.name, format.type) { stream ->
            val openSink = { sampleRate: Int, channels: Int ->
                if (format.type == OutputType.WAV) {
                    WavSink(stream, sampleRate, channels)
                } else {
                    Mp3Sink(stream, sampleRate, channels, format.kbps)
                }
            }
            extractAudio(this, item.source, openSink, inSteps { report(item, Stage.EXTRACTING, it) })
        }
    }

    private suspend fun transcribe(item: VideoItem, options: TranscriptOptions): Status {
        val settings = Settings(this)
        val openAiKey = settings.openAiKey
        val speech = when (options.service) {
            SpeechService.OPENAI -> openAiKey?.let { OpenAiSpeech(it, options.language) }
            SpeechService.GOOGLE -> settings.googleKey?.let(GoogleAccount::parse)?.let { GoogleSpeech(it, options.language) }
        } ?: return Status.Failed(ExtractionError.KEY_REJECTED, options.service.label)

        val folder = File(cacheDir, "speech")
        val raw = try {
            folder.deleteRecursively()
            folder.mkdirs()
            report(item, Stage.PREPARING, 0f)
            lateinit var chunks: SpeechChunkSink
            val openSink = { sampleRate: Int, _: Int ->
                SpeechChunkSink(folder, sampleRate, options.service.chunkSeconds).also { chunks = it }
            }
            extractAudio(this, item.source, openSink, inSteps { report(item, Stage.PREPARING, it) })

            report(item, Stage.TRANSCRIBING, 0f)
            inParallel(chunks.files, { report(item, Stage.TRANSCRIBING, it) }, speech::transcribe)
                .map(String::trim).filter(String::isNotEmpty).joinToString("\n")
        } finally {
            folder.deleteRecursively()
        }
        if (raw.isEmpty()) return Status.Failed(ExtractionError.NO_SPEECH)
        if (!options.smooth) return saveText(item.name, raw)

        // Saved first: it is already paid for, and shows what was really heard if the smoothing guesses wrong.
        val original = saveText("${item.name} - original", raw)
        report(item, Stage.SMOOTHING, 0f)
        return try {
            val smoother = TextSmoother(openAiKey.orEmpty(), settings.smoothingModel, options.language)
            saveText(item.name, smoother.smooth(raw) { report(item, Stage.SMOOTHING, it) })
        } catch (e: ExtractionException) {
            Log.e(TAG, "Could not smooth ${item.source}", e)
            original.copy(notSmoothed = failure(e))
        }
    }

    private suspend fun saveText(name: String, text: String): Status.Done =
        save(name, OutputType.TXT) { it.write(text.toByteArray()) }

    /** Creates a file that only appears on the phone once [write] has finished without problems. */
    private suspend fun save(name: String, type: OutputType, write: suspend (FileOutputStream) -> Unit): Status.Done {
        val file = OutputFile.create(contentResolver, name, type)
        var saved = false
        try {
            file.write(write)
            return Status.Done(file.uri, file.publish(), type).also { saved = true }
        } finally {
            if (!saved) discard(file)
        }
    }

    private fun discard(output: OutputFile) {
        try {
            output.discard()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not remove unfinished file", e)
        }
    }

    private fun failure(e: Exception): Status.Failed {
        val known = e as? ExtractionException
        return Status.Failed(known?.error ?: ExtractionError.CANNOT_SAVE, known?.detail)
    }

    /** Passes on only every full percent, because decoding reports progress hundreds of times a second. */
    private fun inSteps(report: (Float) -> Unit): (Float) -> Unit {
        var reported = 0f
        return { progress ->
            if (progress - reported >= 0.01f) {
                reported = progress
                report(progress)
            }
        }
    }

    private fun report(item: VideoItem, stage: Stage, progress: Float) {
        ExtractionStore.setStatus(item.id, Status.Running(stage, progress))
        // Android drops notification updates that come too quickly.
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotified < 500) return
        lastNotified = now
        notifications.notify(NOTIFICATION_ID, notification(item.name, stage, progress))
    }

    private fun notification(text: String?, stage: Stage, progress: Float): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(this, 0, cancelIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(stage.title))
            .setContentText(text)
            .setProgress(100, (progress * 100).toInt(), text == null || (stage == Stage.SMOOTHING && progress == 0f))
            .setContentIntent(open)
            .addAction(0, getString(R.string.cancel), cancel)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val TAG = "ExtractionService"
        private const val CHANNEL = "extraction"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_CANCEL = "cancel"

        fun start(context: Context) {
            ExtractionStore.setRunning(true)
            ContextCompat.startForegroundService(context, Intent(context, ExtractionService::class.java))
        }

        fun cancel(context: Context) {
            context.startService(cancelIntent(context))
        }

        private fun cancelIntent(context: Context) =
            Intent(context, ExtractionService::class.java).setAction(ACTION_CANCEL)
    }
}
