package com.audioextractor.app.ui

import android.graphics.Bitmap
import android.net.Uri
import android.text.format.DateUtils
import android.util.Size
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audioextractor.app.ExtractionState
import com.audioextractor.app.R
import com.audioextractor.app.Stage
import com.audioextractor.app.Status
import com.audioextractor.app.VideoItem
import com.audioextractor.app.extract.ExtractionError
import com.audioextractor.app.extract.OutputFormat
import com.audioextractor.app.extract.OutputType
import com.audioextractor.app.transcribe.SpeechService
import com.audioextractor.app.transcribe.SpokenLanguage
import com.audioextractor.app.transcribe.TranscriptOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExtractorActions(
    val choose: () -> Unit,
    val extract: () -> Unit,
    val cancel: () -> Unit,
    val setFormat: (OutputFormat) -> Unit,
    val rename: (Long, String) -> Unit,
    val remove: (Long) -> Unit,
    val open: (Uri) -> Unit,
    val share: (Uri) -> Unit,
    val openSettings: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractorScreen(state: ExtractionState, actions: ExtractorActions) {
    if (state.items.isEmpty()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {},
                    actions = { IconAction(R.drawable.ic_settings, R.string.settings, actions.openSettings) },
                )
            },
        ) { padding -> EmptyScreen(actions.choose, Modifier.padding(padding)) }
        return
    }

    var renamingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    // A phone on its side is too short to fit the options below the list.
    val sideBySide = LocalConfiguration.current.screenHeightDp < 480
    // New videos go on top, but a list keeps its scroll position unless told otherwise.
    LaunchedEffect(state.items.first().id) { list.scrollToItem(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (!state.running && state.waiting > 0) {
                        IconAction(R.drawable.ic_add, R.string.add_videos, actions.choose)
                    }
                    IconAction(R.drawable.ic_settings, R.string.settings, actions.openSettings)
                },
            )
        },
        bottomBar = {
            // On a small phone the transcript options would otherwise push the list off the screen.
            val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
            if (!sideBySide) Controls(state, actions, Modifier.navigationBarsPadding().heightIn(max = maxHeight))
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                state = list,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    VideoRow(item, state.running, actions, onRename = { renamingId = item.id })
                }
            }
            if (sideBySide) {
                Controls(state, actions, Modifier.width(340.dp).fillMaxHeight())
            }
        }
    }

    val renaming = state.items.firstOrNull { it.id == renamingId }
    if (renaming != null) {
        RenameDialog(
            name = renaming.name,
            onSave = { actions.rename(renaming.id, it); renamingId = null },
            onDismiss = { renamingId = null },
        )
    }
}

@Composable
private fun EmptyScreen(onChoose: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(112.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_video),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.height(32.dp))
        Text(
            stringResource(R.string.empty_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.empty_body),
            modifier = Modifier.widthIn(max = 360.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onChoose, modifier = Modifier.widthIn(min = 220.dp).heightIn(min = 56.dp)) {
            Text(stringResource(R.string.choose_videos), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun VideoRow(item: VideoItem, running: Boolean, actions: ExtractorActions, onRename: () -> Unit) {
    val status = item.status
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(item.source)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                if (status is Status.Done) status.fileName else item.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                statusText(item),
                style = MaterialTheme.typography.bodyMedium,
                color = when (status) {
                    is Status.Failed -> MaterialTheme.colorScheme.error
                    is Status.Done ->
                        if (status.notSmoothed == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (status is Status.Running) {
                Spacer(Modifier.height(8.dp))
                if (status.stage == Stage.SMOOTHING && status.progress == 0f) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        when (status) {
            is Status.Done -> {
                if (status.type == OutputType.TXT) {
                    IconAction(R.drawable.ic_text, R.string.open) { actions.open(status.uri) }
                } else {
                    IconAction(R.drawable.ic_play, R.string.play) { actions.open(status.uri) }
                }
                IconAction(R.drawable.ic_share, R.string.share) { actions.share(status.uri) }
            }
            is Status.Failed -> IconAction(R.drawable.ic_close, R.string.remove) { actions.remove(item.id) }
            Status.Waiting -> if (!running) {
                IconAction(R.drawable.ic_edit, R.string.rename, onRename)
                IconAction(R.drawable.ic_close, R.string.remove) { actions.remove(item.id) }
            }
            is Status.Running -> Unit
        }
    }
}

@Composable
private fun statusText(item: VideoItem): String = when (val status = item.status) {
    Status.Waiting -> if (item.durationMs > 0) DateUtils.formatElapsedTime(item.durationMs / 1000) else ""
    is Status.Running ->
        if (status.stage == Stage.SMOOTHING && status.progress == 0f) {
            stringResource(R.string.smoothing_wait)
        } else {
            stringResource(R.string.progress_percent, stringResource(status.stage.title), (status.progress * 100).toInt())
        }
    is Status.Done ->
        if (status.notSmoothed == null) {
            stringResource(R.string.saved, status.type.folder)
        } else {
            stringResource(R.string.saved_not_smoothed, errorText(status.notSmoothed))
        }
    is Status.Failed -> errorText(status)
}

@Composable
private fun errorText(failure: Status.Failed): String = stringResource(
    when (failure.error) {
        ExtractionError.NO_AUDIO -> R.string.error_no_audio
        ExtractionError.UNREADABLE -> R.string.error_unreadable
        ExtractionError.UNSUPPORTED -> R.string.error_unsupported
        ExtractionError.TOO_LONG_FOR_WAV -> R.string.error_too_long_for_wav
        ExtractionError.CANNOT_SAVE -> R.string.error_cannot_save
        ExtractionError.NO_SPEECH -> R.string.error_no_speech
        ExtractionError.KEY_REJECTED -> R.string.error_key_rejected
        ExtractionError.NO_CREDIT -> R.string.error_no_credit
        ExtractionError.CONNECTION -> R.string.error_connection
        ExtractionError.SERVICE -> R.string.error_service
        ExtractionError.INCOMPLETE_ANSWER -> R.string.error_incomplete_answer
    },
    failure.detail.orEmpty(),
)

@Composable
private fun Thumbnail(video: Uri) {
    val resolver = LocalContext.current.contentResolver
    val bitmap by produceState<Bitmap?>(null, video) {
        value = withContext(Dispatchers.IO) {
            // Purely decorative, so any failure just leaves the placeholder icon.
            runCatching { resolver.loadThumbnail(video, Size(192, 192), null) }.getOrNull()
        }
    }
    Box(
        Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(loaded.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(painterResource(R.drawable.ic_video), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Controls(state: ExtractionState, actions: ExtractorActions, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Column(modifier.padding(16.dp)) {
            when {
                state.running -> OutlinedButton(actions.cancel, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.cancel), style = MaterialTheme.typography.titleMedium)
                }
                state.waiting > 0 -> {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        FormatOptions(state.format, actions.setFormat)
                    }
                    Spacer(Modifier.height(16.dp))
                    val label = if (state.format.type == OutputType.TXT) R.plurals.transcribe else R.plurals.extract
                    MainButton(pluralStringResource(label, state.waiting, state.waiting), actions.extract)
                }
                else -> MainButton(stringResource(R.string.choose_more), actions.choose)
            }
        }
    }
}

@Composable
private fun MainButton(text: String, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun FormatOptions(format: OutputFormat, onChange: (OutputFormat) -> Unit) {
    Choice(R.string.format_label, OutputType.entries, format.type, { it.name }) { onChange(format.copy(type = it)) }
    Spacer(Modifier.height(12.dp))
    when (format.type) {
        OutputType.MP3 -> {
            Choice(R.string.quality_label, listOf(128, 192, 320), format.kbps, { it.toString() }) {
                onChange(format.copy(kbps = it))
            }
            Spacer(Modifier.height(4.dp))
            Note(stringResource(R.string.mp3_note))
        }
        OutputType.WAV -> Note(stringResource(R.string.wav_note))
        OutputType.TXT -> TranscriptChoices(format.transcript) { onChange(format.copy(transcript = it)) }
    }
}

@Composable
private fun TranscriptChoices(options: TranscriptOptions, onChange: (TranscriptOptions) -> Unit) {
    Choice(R.string.language_label, SpokenLanguage.entries, options.language, { stringResource(languageName(it)) }) {
        onChange(options.copy(language = it))
    }
    Spacer(Modifier.height(12.dp))
    Choice(R.string.service_label, SpeechService.entries, options.service, { it.label }) {
        onChange(options.copy(service = it))
    }
    if (options.language == SpokenLanguage.KURDISH && options.service == SpeechService.OPENAI) {
        Spacer(Modifier.height(4.dp))
        Note(stringResource(R.string.kurdish_note))
    }
    Row(
        Modifier.fillMaxWidth()
            .toggleable(options.smooth, role = Role.Switch) { onChange(options.copy(smooth = it)) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.smooth_label), style = MaterialTheme.typography.labelLarge)
            Note(stringResource(R.string.smooth_note))
        }
        Switch(checked = options.smooth, onCheckedChange = null)
    }
    Note(stringResource(R.string.transcript_note, options.services.joinToString(" + ") { it.label }))
}

@StringRes
private fun languageName(language: SpokenLanguage): Int = when (language) {
    SpokenLanguage.PERSIAN -> R.string.persian
    SpokenLanguage.KURDISH -> R.string.kurdish
    SpokenLanguage.ARABIC -> R.string.arabic
    SpokenLanguage.AUTO -> R.string.auto_language
}

@Composable
private fun <T> Choice(
    @StringRes label: Int,
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(4.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                // Four options leave no room for the check mark next to the longer names.
                icon = { if (options.size < 4) SegmentedButtonDefaults.Icon(option == selected) },
            ) {
                Text(name(option), maxLines = 1)
            }
        }
    }
}

@Composable
private fun RenameDialog(name: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    // Opens with the old name selected, so typing replaces it.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.focusRequester(focus),
                label = { Text(stringResource(R.string.file_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(field.text.trim()) }, enabled = field.text.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun IconAction(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }
}
