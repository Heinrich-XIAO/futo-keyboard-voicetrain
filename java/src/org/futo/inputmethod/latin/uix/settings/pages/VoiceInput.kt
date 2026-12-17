package org.futo.inputmethod.latin.uix.settings.pages

import android.text.format.Formatter
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.ANIMATE_BUBBLE
import org.futo.inputmethod.latin.uix.AUDIO_FOCUS
import org.futo.inputmethod.latin.uix.CAN_EXPAND_SPACE
import org.futo.inputmethod.latin.uix.DISALLOW_SYMBOLS
import org.futo.inputmethod.latin.uix.ENABLE_SOUND
import org.futo.inputmethod.latin.uix.PREFER_BLUETOOTH
import org.futo.inputmethod.latin.uix.SAVE_DICTATIONS_FOR_TRAINING
import org.futo.inputmethod.latin.uix.SYSTEM_VOICE_INPUT_PACKAGE
import org.futo.inputmethod.latin.uix.USE_PERSONAL_DICT
import org.futo.inputmethod.latin.uix.USE_SYSTEM_VOICE_INPUT
import org.futo.inputmethod.latin.uix.UNDERLINE_UNSURE_WORDS
import org.futo.inputmethod.latin.uix.USE_VAD_AUTOSTOP
import org.futo.inputmethod.latin.uix.VOICETRAIN_UPLOAD_URL
import org.futo.inputmethod.latin.uix.settings.DropDownPickerSettingItem
import org.futo.inputmethod.latin.uix.settings.NavigationItemStyle
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu
import org.futo.inputmethod.latin.uix.settings.useDataStore
import org.futo.inputmethod.latin.uix.settings.useDataStoreValue
import org.futo.inputmethod.latin.uix.settings.userSettingNavigationItem
import org.futo.inputmethod.latin.uix.settings.userSettingToggleDataStore
import org.futo.inputmethod.latin.voicetrain.VoiceTrainStats
import org.futo.inputmethod.latin.voicetrain.UploadReport
import org.futo.inputmethod.latin.voicetrain.VoiceTrainStore
import org.futo.inputmethod.latin.voicetrain.VoiceTrainUpload

private val visibilityCheckNotSystemVoiceInput = @Composable {
    useDataStoreValue(USE_SYSTEM_VOICE_INPUT) == false
}

private data class VoiceIMEInfo(
    val builtin: Boolean,
    val name: String,
    val packageName: String,
)

@Composable
fun usePackageReadableName(pkg: String): String? {
    val context = LocalContext.current
    return remember(pkg) {
        try {
            context.packageManager.getPackageInfo(pkg, 0)
        } catch(e: Exception) {
            null
        }?.applicationInfo?.let {
            context.packageManager.getApplicationLabel(it).toString()
        }
    }
}

val VoiceInputMenu = UserSettingsMenu(
    title = R.string.voice_input_settings_title,
    navPath = "voiceInput", registerNavPath = true,
    settings = listOf(
        UserSetting(
            name = R.string.voice_input_settings_backend_system,
            searchTagList = listOf(
                R.string.voice_input_settings_disable_builtin_voice_input,
                R.string.voice_input_settings_disable_builtin_voice_input_subtitle
            )
        ) {
            val useExternal = useDataStore(USE_SYSTEM_VOICE_INPUT)
            val externalPkg = useDataStore(SYSTEM_VOICE_INPUT_PACKAGE)

            val context = LocalContext.current
            val res = LocalResources.current
            val options = remember(externalPkg.value) {
                val imm = context.getSystemService<InputMethodManager>()!!
                buildList {
                    add(VoiceIMEInfo(true, "", ""))
                    addAll(imm.enabledInputMethodList.filter { im ->
                        im.packageName == externalPkg.value ||
                            (0 until im.subtypeCount).map { im.getSubtypeAt(it) }
                                .any { it.mode.lowercase() == "voice" }
                    }.map {
                        VoiceIMEInfo(false, it.loadLabel(context.packageManager)?.toString() ?: it.packageName, it.packageName)
                    })
                }
            }

            val currOption = remember(externalPkg.value) {
                if(externalPkg.value == "") options[0] else
                options.find { it.packageName == externalPkg.value }
            }


            DropDownPickerSettingItem(
                stringResource(R.string.voice_input_settings_backend_system),
                options,
                currOption,
                {
                    useExternal.setValue(!it.builtin)
                    externalPkg.setValue(it.packageName ?: "")
                },
                {
                    if(it.builtin) res.getString(R.string.voice_input_settings_backend_system_internal)
                    else it.name
                }
            )

            if(useExternal.value && externalPkg.value.isNotEmpty()) {
                val privacyWhitelist = listOf(
                    "org.futo.voiceinput",
                    "org.futo.voiceinput.dev",
                    "dev.notune.transcribe",
                    "dev.soupslurpr.transcribro"
                )

                if(!privacyWhitelist.contains(externalPkg.value))
                    Tip(stringResource(R.string.voice_input_settings_backend_system_external_warning,
                        currOption?.name ?: externalPkg.value))
            }
        },

        //if(!systemVoiceInput.value) {
        userSettingToggleDataStore(
            title = R.string.voice_input_settings_indication_sounds,
            subtitle = R.string.voice_input_settings_indication_sounds_subtitle,
            setting = ENABLE_SOUND
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        /*
        userSettingToggleDataStore(
            title = R.string.voice_input_settings_verbose_progress,
            subtitle = R.string.voice_input_settings_verbose_progress_subtitle,
            setting = VERBOSE_PROGRESS
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),
         */

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_use_personal_dict,
            subtitle = R.string.voice_input_settings_use_personal_dict_subtitle,
            setting = USE_PERSONAL_DICT
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_use_bluetooth_mic,
            subtitle = R.string.voice_input_settings_use_bluetooth_mic_subtitle,
            setting = PREFER_BLUETOOTH
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_audio_focus,
            subtitle = R.string.voice_input_settings_audio_focus_subtitle,
            setting = AUDIO_FOCUS
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_suppress_symbols,
            setting = DISALLOW_SYMBOLS
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_long_form,
            subtitle = R.string.voice_input_settings_long_form_subtitle,
            setting = CAN_EXPAND_SPACE
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_autostop_vad,
            subtitle = R.string.voice_input_settings_autostop_vad_subtitle,
            setting = USE_VAD_AUTOSTOP
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_animate_bubble,
            subtitle = R.string.voice_input_settings_animate_bubble_subtitle,
            setting = ANIMATE_BUBBLE
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_underline_unsure,
            subtitle = R.string.voice_input_settings_underline_unsure_subtitle,
            setting = UNDERLINE_UNSURE_WORDS
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        userSettingToggleDataStore(
            title = R.string.voice_input_settings_save_dictations,
            subtitle = R.string.voice_input_settings_save_dictations_subtitle,
            setting = SAVE_DICTATIONS_FOR_TRAINING
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),

        UserSetting(
            name = R.string.voice_input_settings_training_data,
            visibilityCheck = visibilityCheckNotSystemVoiceInput
        ) {
            TrainingDataSetting()
        },

        UserSetting(
            name = R.string.voice_input_settings_upload_url,
            visibilityCheck = visibilityCheckNotSystemVoiceInput
        ) {
            UploadUrlSetting()
        },

        userSettingNavigationItem(
            title = R.string.voice_input_settings_change_models,
            subtitle = R.string.voice_input_settings_change_models_subtitle,
            style = NavigationItemStyle.Misc,
            navigateTo = "languages"
        ).copy(visibilityCheck = visibilityCheckNotSystemVoiceInput),
        //}
    )
)
@Composable
private fun TrainingDataSetting() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<VoiceTrainStats?>(null) }
    var statsVersion by remember { mutableIntStateOf(0) }
    var confirmingDelete by remember { mutableStateOf(false) }

    LaunchedEffect(statsVersion) {
        stats = withContext(Dispatchers.IO) { VoiceTrainStore.stats(context) }
    }

    val nothingToExport = stringResource(R.string.voice_input_settings_training_data_nothing_to_export)
    val resources = LocalResources.current
    SettingItem(
        title = stringResource(R.string.voice_input_settings_training_data),
        subtitle = stats?.let {
            stringResource(
                R.string.voice_input_settings_training_data_summary,
                it.sampleCount,
                Formatter.formatShortFileSize(context, it.totalBytes),
                it.uploadedCount
            )
        }
    ) {
        Row {
            TextButton(onClick = {
                scope.launch {
                    val share = withContext(Dispatchers.IO) { VoiceTrainStore.export(context) }
                    if (share == null) {
                        Toast.makeText(context, nothingToExport, Toast.LENGTH_SHORT).show()
                    } else {
                        context.startActivity(share)
                    }
                }
            }) {
                Text(stringResource(R.string.voice_input_settings_training_data_export))
            }
            TextButton(onClick = {
                scope.launch {
                    val report = withContext(Dispatchers.IO) { VoiceTrainUpload.syncNow(context) }
                    Toast.makeText(context, report.message(resources), Toast.LENGTH_LONG).show()
                    statsVersion++
                }
            }) {
                Text(stringResource(R.string.voice_input_settings_training_data_upload))
            }
            TextButton(onClick = { confirmingDelete = true }) {
                Text(stringResource(R.string.voice_input_settings_training_data_delete))
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            text = { Text(stringResource(R.string.voice_input_settings_training_data_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { VoiceTrainStore.deleteAll(context) }
                        statsVersion++
                    }
                }) {
                    Text(stringResource(R.string.voice_input_settings_training_data_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.voice_input_settings_training_data_cancel))
                }
            }
        )
    }
}

private fun UploadReport.message(resources: android.content.res.Resources): String = when (this) {
    UploadReport.NotConfigured -> resources.getString(R.string.voice_input_settings_upload_not_configured)
    is UploadReport.Done -> resources.getString(R.string.voice_input_settings_upload_done, sent)
    is UploadReport.Failed -> resources.getString(R.string.voice_input_settings_upload_failed, sent, error)
}

@Composable
private fun UploadUrlSetting() {
    val stored = useDataStore(VOICETRAIN_UPLOAD_URL)
    var text by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.padding(16.dp, 8.dp)) {
        Text(stringResource(R.string.voice_input_settings_upload_url))
        Text(stringResource(R.string.voice_input_settings_upload_url_subtitle))
        TextField(
            value = text ?: stored.value,
            onValueChange = {
                text = it
                stored.setValue(it.trim())
            },
            placeholder = { Text("https://script.google.com/macros/s/.../exec?token=...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        )
    }
}
