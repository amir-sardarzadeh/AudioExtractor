package com.audioextractor.app.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.audioextractor.app.R
import com.audioextractor.app.transcribe.GoogleAccount
import com.audioextractor.app.transcribe.Settings
import com.audioextractor.app.transcribe.SpeechService
import com.audioextractor.app.transcribe.cleanKey
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, missing: Set<SpeechService>, onClose: () -> Unit) {
    val context = LocalContext.current
    var savedKey by remember { mutableStateOf(settings.openAiKey) }
    // Deliberately not saved across a rotation, which would write the key to disk unencrypted.
    var typedKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(settings.smoothingModel) }
    var project by remember { mutableStateOf(settings.googleKey?.let(GoogleAccount::parse)?.projectId) }
    var badFile by remember { mutableStateOf(false) }

    val chooseFile = rememberLauncherForActivityResult(OpenDocument()) { file ->
        if (file == null) return@rememberLauncherForActivityResult
        val json = readSmallFile(context, file)
        val account = json?.let(GoogleAccount::parse)
        badFile = account == null
        if (account != null) {
            settings.googleKey = json
            project = account.projectId
        }
    }
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconAction(R.drawable.ic_back, R.string.back, onClose) },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val stillMissing = missing.filter { (if (it == SpeechService.OPENAI) savedKey else project) == null }
            if (stillMissing.isNotEmpty()) {
                Text(
                    stringResource(R.string.key_needed, stillMissing.joinToString(" + ") { it.label }),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(SpeechService.OPENAI.label, style = MaterialTheme.typography.titleLarge)
            Note(stringResource(R.string.openai_note))
            OutlinedTextField(
                value = typedKey,
                onValueChange = { typedKey = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.openai_key)) },
                supportingText = {
                    Text(savedKey?.let { stringResource(R.string.key_saved, it.takeLast(4)) } ?: stringResource(R.string.key_none))
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                singleLine = true,
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.smoothing_model)) },
                supportingText = { Text(stringResource(R.string.smoothing_model_note)) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                singleLine = true,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        cleanKey(typedKey).takeIf { it.isNotEmpty() }?.let { settings.openAiKey = it }
                        settings.smoothingModel = cleanKey(model)
                        onClose()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.save))
                }
                if (savedKey != null) {
                    TextButton(onClick = { settings.openAiKey = null; savedKey = null }) {
                        Text(stringResource(R.string.remove_key))
                    }
                }
            }

            Text(
                SpeechService.GOOGLE.label,
                modifier = Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Note(stringResource(R.string.google_note))
            Text(
                when {
                    badFile -> stringResource(R.string.google_bad_file)
                    else -> project?.let { stringResource(R.string.google_saved, it) } ?: stringResource(R.string.key_none)
                },
                color = if (badFile) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Some file apps don't recognize JSON, so every file can be chosen and is checked afterwards.
                OutlinedButton(
                    onClick = { chooseFile.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.google_choose_file))
                }
                if (project != null) {
                    TextButton(onClick = { settings.googleKey = null; project = null }) {
                        Text(stringResource(R.string.remove_key))
                    }
                }
            }

            Note(stringResource(R.string.keys_privacy))
        }
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Key files are about 2 KB, so anything big is certainly the wrong file. */
private fun readSmallFile(context: Context, file: Uri): String? = try {
    context.contentResolver.openInputStream(file)?.use { input ->
        val buffer = ByteArray(64 * 1024)
        var size = 0
        while (size < buffer.size) {
            val count = input.read(buffer, size, buffer.size - size)
            if (count < 0) break
            size += count
        }
        String(buffer, 0, size)
    }
} catch (e: IOException) {
    null
} catch (e: SecurityException) {
    null
}
