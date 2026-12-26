package com.audioextractor.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.audioextractor.app.extract.OutputType
import com.audioextractor.app.transcribe.Settings
import com.audioextractor.app.ui.AudioExtractorTheme
import com.audioextractor.app.ui.ExtractorActions
import com.audioextractor.app.ui.ExtractorScreen
import com.audioextractor.app.ui.SettingsScreen
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val picker = registerForActivityResult(PickMultipleVisualMedia()) { addVideos(it) }
    private val notificationRequest = registerForActivityResult(RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On a rotation, or when reopened from recents, the shared videos were already handled.
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !reopened) addVideos(sharedVideos(intent))

        val settings = Settings(this)
        ExtractionStore.setFormat(ExtractionStore.state.value.format.copy(transcript = settings.transcript))
        setContent {
            var settingsOpen by rememberSaveable { mutableStateOf(false) }
            var keyWasMissing by rememberSaveable { mutableStateOf(false) }
            val state by ExtractionStore.state.collectAsStateWithLifecycle()
            val actions = ExtractorActions(
                choose = { picker.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) },
                extract = {
                    val format = ExtractionStore.state.value.format
                    if (format.type == OutputType.TXT && settings.missingKeys(format.transcript).isNotEmpty()) {
                        keyWasMissing = true
                        settingsOpen = true
                    } else {
                        extract()
                    }
                },
                cancel = { ExtractionService.cancel(this) },
                setFormat = {
                    ExtractionStore.setFormat(it)
                    settings.transcript = it.transcript
                },
                rename = ExtractionStore::rename,
                remove = ExtractionStore::remove,
                open = ::open,
                share = ::share,
                openSettings = {
                    keyWasMissing = false
                    settingsOpen = true
                },
            )
            AudioExtractorTheme {
                if (settingsOpen) {
                    val missing = if (keyWasMissing) settings.missingKeys(state.format.transcript) else emptySet()
                    SettingsScreen(settings, missing, onClose = { settingsOpen = false })
                } else {
                    ExtractorScreen(state, actions)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        addVideos(sharedVideos(intent))
    }

    private fun addVideos(videos: List<Uri>) {
        if (videos.isEmpty()) return
        lifecycleScope.launch { ExtractionStore.add(applicationContext, videos) }
    }

    private fun sharedVideos(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }

    private fun extract() {
        // Progress in the notification area only matters for jobs long enough to walk away from.
        // Transcripts always are, because the smoothing takes minutes.
        val state = ExtractionStore.state.value
        val waiting = state.items.filter { it.status == Status.Waiting }
        val long = state.format.type == OutputType.TXT ||
            waiting.sumOf { it.durationMs } > TimeUnit.MINUTES.toMillis(5)
        ExtractionService.start(this)
        if (long && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun open(file: Uri) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(file, contentResolver.getType(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_player, Toast.LENGTH_LONG).show()
        }
    }

    private fun share(file: Uri) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(contentResolver.getType(file))
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent, null))
    }
}
