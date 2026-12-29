package com.forge.nightforgefast.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import com.forge.nightforgefast.ui.components.ForgeChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.forge.nightforgefast.R
import com.forge.nightforgefast.conversion.ConversionState
import com.forge.nightforgefast.g2p.SpeechLanguage
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.di.UiLanguage
import com.forge.nightforgefast.tts.ParadeeVoices

@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val threads by container.settings.numThreads.collectAsState()
    val charging by container.settings.requireCharging.collectAsState()
    val uiLanguage by container.settings.uiLanguage.collectAsState()
    val defaultVoice by container.settings.defaultVoice.collectAsState()
    val conversion by container.conversion.state.collectAsState()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_language_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UiLanguage.entries.forEach { entry ->
                        ForgeChip(
                            selected = uiLanguage == entry,
                            onClick = {
                                container.settings.setUiLanguage(entry)
                                (context as? android.app.Activity)?.recreate()
                            },
                            label = entry.nativeName,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.settings_language_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        // ---- default audiobook language & voice (issue #4) ----
        // New imports use this, and books still on the stock English voice adopt
        // it when the library loads. Changing the default here also adopts it
        // immediately for those stock books so the change shows on next open.
        val selectedDefault = ParadeeVoices.byName(defaultVoice)
        val defaultLanguage = selectedDefault.language
        // A book forging right now already snapshotted its voice: don't relabel
        // it mid-render (its audio would disagree with the book page).
        val forgingBookId = (conversion as? ConversionState.Running)?.bookId
        var applyMessage by remember { mutableStateOf<String?>(null) }
        val changeDefault: (String) -> Unit = { name ->
            container.settings.setDefaultVoice(name)
            container.library.adoptDefaultVoice(name, skipBookId = forgingBookId)
            applyMessage = null
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_default_voice_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_default_voice_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.book_language_label), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpeechLanguage.entries.forEach { lang ->
                        ForgeChip(
                            selected = defaultLanguage == lang,
                            // Picking a language selects its first voice. Tapping
                            // the already-selected language is a no-op so it can't
                            // silently reset e.g. the fast English voice to af_heart.
                            onClick = {
                                if (defaultLanguage != lang) {
                                    changeDefault(ParadeeVoices.defaultFor(lang).name)
                                }
                            },
                            label = lang.nativeName,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.book_voice_label), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ParadeeVoices.forLanguage(defaultLanguage).forEach { v ->
                        ForgeChip(
                            selected = selectedDefault.name == v.name,
                            onClick = { changeDefault(v.name) },
                            label = v.name,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        R.string.book_voice_summary,
                        stringResource(selectedDefault.labelRes),
                        defaultLanguage.nativeName,
                        selectedDefault.modelLabel,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.settings_default_apply_all_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        val target = container.settings.defaultVoice.value
                        // The book being forged, if any, keeps its current voice
                        // for this run; tell the user when that leaves one out.
                        val skipped = forgingBookId?.takeIf { container.library.book(it)?.voice != target }
                        val changed = container.library.applyVoiceToAll(target, skipBookId = forgingBookId)
                        applyMessage = when {
                            changed == 0 && skipped == null ->
                                context.getString(R.string.settings_default_applied_none)
                            skipped != null ->
                                context.getString(R.string.settings_default_applied_skipped, changed)
                            else ->
                                context.getString(R.string.settings_default_applied, changed)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_default_apply_all))
                }
                applyMessage?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_engine_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_engine_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_system_voice_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.settings_synthesis_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.settings_threads_label, threads))
                Text(
                    stringResource(R.string.settings_threads_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = threads.toFloat(),
                    onValueChange = { container.settings.setNumThreads(it.toInt().coerceIn(1, 8)) },
                    valueRange = 1f..8f,
                    steps = 6,
                )

                val segLen by container.settings.segmentChars.collectAsState()
                Text(stringResource(R.string.settings_segment_label, segLen))
                Text(
                    stringResource(R.string.settings_segment_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = segLen.toFloat(),
                    onValueChange = { container.settings.setSegmentChars(it.toInt()) },
                    valueRange = 160f..720f,
                    steps = 13,
                )

                // Beta experiment from r/tts feedback: each sentence restarts the
                // model with a rising onset; lower the start by a semitone or two.
                val pitchEase by container.settings.prosodySemitones.collectAsState()
                Text(
                    if (pitchEase > 0f) stringResource(R.string.settings_prosody_on, pitchEase)
                    else stringResource(R.string.settings_prosody_off),
                )
                Text(
                    stringResource(R.string.settings_prosody_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = pitchEase,
                    onValueChange = {
                        container.settings.setProsodySemitones(kotlin.math.round(it * 2f) / 2f)
                    },
                    valueRange = 0f..3f,
                    steps = 5,
                )

                val pauseShaping by container.settings.pauseShaping.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = pauseShaping, onCheckedChange = { container.settings.setPauseShaping(it) })
                    Spacer(Modifier.padding(start = 8.dp))
                    Text(stringResource(R.string.settings_pauses_label))
                }
                Text(
                    stringResource(R.string.settings_pauses_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = charging, onCheckedChange = { container.settings.setRequireCharging(it) })
                    Spacer(Modifier.padding(start = 8.dp))
                    Text(stringResource(R.string.settings_require_charging))
                }
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.settings_forge_screen_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                val forgeScreen by container.settings.forgeScreen.collectAsState()
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ForgeChip(
                        selected = forgeScreen == "off",
                        onClick = { container.settings.setForgeScreen("off") },
                        label = stringResource(R.string.settings_forge_screen_off),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    ForgeChip(
                        selected = forgeScreen == "night",
                        onClick = { container.settings.setForgeScreen("night") },
                        label = stringResource(R.string.settings_forge_screen_night),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (forgeScreen) {
                        "night" -> stringResource(R.string.settings_forge_screen_night_desc)
                        else -> stringResource(R.string.settings_forge_screen_off_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val codec by container.settings.codec.collectAsState()
                Text(stringResource(R.string.settings_audio_format_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ForgeChip(
                        selected = codec == "opus",
                        onClick = { container.settings.setCodec("opus") },
                        label = stringResource(R.string.settings_codec_opus),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    ForgeChip(
                        selected = codec == "aac",
                        onClick = { container.settings.setCodec("aac") },
                        label = stringResource(R.string.settings_codec_aac),
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    ForgeChip(
                        selected = codec == "wav",
                        onClick = { container.settings.setCodec("wav") },
                        label = stringResource(R.string.settings_codec_wav),
                    )
                }
                Text(
                    when (codec) {
                        "opus" -> stringResource(R.string.settings_codec_opus_desc)
                        "wav" -> stringResource(R.string.settings_codec_wav_desc)
                        else -> stringResource(R.string.settings_codec_aac_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                val exportTree by container.settings.exportTreeUri.collectAsState()
                Text(stringResource(R.string.settings_export_folder_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                val exportCtx = androidx.compose.ui.platform.LocalContext.current
                val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                ) { uri: android.net.Uri? ->
                    if (uri != null) {
                        runCatching {
                            exportCtx.contentResolver.takePersistableUriPermission(
                                uri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        container.settings.setExportTreeUri(uri.toString())
                    }
                }
                Text(
                    stringResource(
                        if (exportTree != null) R.string.settings_export_folder_custom
                        else R.string.settings_export_folder_default
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    OutlinedButton(onClick = { folderPicker.launch(null) }) {
                        Text(stringResource(if (exportTree == null) R.string.settings_choose_folder else R.string.settings_change_folder))
                    }
                    if (exportTree != null) {
                        Spacer(Modifier.padding(start = 8.dp))
                        TextButton(onClick = { container.settings.setExportTreeUri(null) }) { Text(stringResource(R.string.settings_use_default_folder)) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                val ctx = LocalContext.current
                val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                Text(
                    stringResource(if (exempt) R.string.settings_battery_exempt else R.string.settings_battery_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (exempt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                if (!exempt) {
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    android.net.Uri.parse("package:${ctx.packageName}"),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text(stringResource(R.string.settings_allow_background)) }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        val crashCtx = LocalContext.current
        val crashFile = remember { com.forge.nightforgefast.CrashRecorder.lastCrashFile(crashCtx) }
        if (crashFile != null) {
            OutlinedButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, crashCtx.getString(R.string.settings_crash_subject))
                    putExtra(android.content.Intent.EXTRA_TEXT, runCatching { crashFile.readText() }.getOrDefault(""))
                }
                runCatching {
                    crashCtx.startActivity(
                        android.content.Intent.createChooser(send, crashCtx.getString(R.string.settings_share_crash))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) {
                Text(stringResource(R.string.settings_share_crash), color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.settings_about, com.forge.nightforgefast.BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
