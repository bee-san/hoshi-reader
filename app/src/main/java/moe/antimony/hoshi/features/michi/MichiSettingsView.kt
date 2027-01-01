package moe.antimony.hoshi.features.michi

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsActionRow
import moe.antimony.hoshi.features.settings.SettingsDetailScaffold
import moe.antimony.hoshi.features.settings.SettingsGroupSpacing
import moe.antimony.hoshi.features.settings.SettingsItem
import moe.antimony.hoshi.features.settings.SettingsPageMargin
import moe.antimony.hoshi.features.settings.SettingsPagePadding
import moe.antimony.hoshi.features.settings.SettingsSection
import moe.antimony.hoshi.features.settings.SettingsSwitchRow
import moe.antimony.hoshi.features.settings.settingsSegment
import moe.antimony.hoshi.ui.hoshiContentKeyboardOptions
import moe.antimony.hoshi.ui.hoshiOutlinedTextFieldColors

@Composable
internal fun MichiSettingsView(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MichiSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsDetailScaffold(
        state = state.loadState,
        title = stringResource(R.string.settings_michi),
        onClose = onClose,
        modifier = modifier,
    ) { padding, settings ->
        MichiSettingsContent(
            settings = settings,
            sending = state.sending,
            tested = state.tested,
            onSaveAddress = viewModel::saveAddress,
            onOnChange = viewModel::setOn,
            onSendNow = viewModel::sendNow,
            onTest = viewModel::test,
            contentPadding = padding,
        )
    }
}

@Composable
private fun MichiSettingsContent(
    settings: MichiSettings,
    sending: Boolean,
    tested: MichiTest?,
    onSaveAddress: (String) -> Boolean,
    onOnChange: (Boolean) -> Unit,
    onSendNow: () -> Unit,
    onTest: () -> Unit,
    contentPadding: PaddingValues,
) {
    // The saved address is the one kept; what is typed here is only written once it is saved.
    var draft by rememberSaveable(settings.address) { mutableStateOf(settings.address) }
    val checked = remember(draft) { MichiAddress.read(draft) }
    val changed = draft.trim() != settings.address
    val bad = (checked as? MichiAddress.Bad)?.why
    val invalid = changed && bad != null && draft.isNotBlank()
    val hasAddress = settings.address.isNotEmpty()

    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    val sentAt = settings.status.sentAt
    val sentAtText = remember(sentAt, locale, is24Hour) {
        if (sentAt <= 0) {
            ""
        } else {
            val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "MMMdHm" else "MMMdhm")
            Instant.ofEpochMilli(sentAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }
    val trouble = settings.status.trouble

    fun saveDraft() {
        if (onSaveAddress(draft)) {
            (MichiAddress.read(draft) as? MichiAddress.Good)?.let { draft = it.url }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = SettingsPagePadding,
        verticalArrangement = Arrangement.spacedBy(SettingsGroupSpacing),
    ) {
        item(key = "address") {
            SettingsSection(title = stringResource(R.string.michi_address)) {
                Box(Modifier.settingsSegment().padding(horizontal = SettingsPageMargin, vertical = 12.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.michi_address)) },
                        placeholder = { Text(stringResource(R.string.michi_address_placeholder)) },
                        supportingText = if (invalid) {
                            { Text(bad.orEmpty()) }
                        } else {
                            null
                        },
                        isError = invalid,
                        singleLine = true,
                        keyboardOptions = hoshiContentKeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { saveDraft() }),
                        colors = hoshiOutlinedTextFieldColors(),
                        trailingIcon = if (draft.isNotEmpty()) {
                            {
                                IconButton(onClick = { draft = "" }) {
                                    Icon(Icons.Rounded.Clear, stringResource(R.string.action_clear))
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
                SettingsActionRow(
                    label = stringResource(R.string.michi_save_address),
                    enabled = changed && checked is MichiAddress.Good,
                    onClick = ::saveDraft,
                )
            }
        }
        item(key = "switch") {
            SettingsSection(
                footer = stringResource(
                    if (hasAddress) R.string.michi_send_switch_hint else R.string.michi_send_switch_needs_address,
                ),
            ) {
                SettingsSwitchRow(
                    label = stringResource(R.string.michi_send_switch),
                    checked = settings.on,
                    enabled = hasAddress,
                    onCheckedChange = onOnChange,
                )
            }
        }
        item(key = "actions") {
            SettingsSection {
                SettingsActionRow(
                    label = stringResource(R.string.michi_send_now),
                    enabled = settings.on && !sending,
                    supportingContent = if (sending) {
                        { Text(stringResource(R.string.michi_sending)) }
                    } else {
                        null
                    },
                    onClick = onSendNow,
                )
                SettingsActionRow(
                    label = stringResource(R.string.michi_test_connection),
                    enabled = hasAddress && tested !is MichiTest.Asking,
                    supportingContent = tested?.let { current ->
                        { Text(michiTestText(current)) }
                    },
                    onClick = onTest,
                )
            }
        }
        item(key = "status") {
            SettingsSection(title = stringResource(R.string.michi_last_send)) {
                SettingsItem(
                    headlineContent = {
                        Text(
                            when {
                                trouble.isNotBlank() -> stringResource(R.string.michi_last_send_failed)
                                sentAt > 0 -> stringResource(R.string.michi_last_sent_at, sentAtText)
                                else -> stringResource(R.string.michi_nothing_sent)
                            },
                        )
                    },
                    supportingContent = if (trouble.isNotBlank()) {
                        {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(trouble)
                                Text(stringResource(R.string.michi_nothing_lost))
                            }
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun michiTestText(tested: MichiTest): String = when (tested) {
    MichiTest.Asking -> stringResource(R.string.michi_testing)
    is MichiTest.Result -> if (tested.ok) stringResource(R.string.michi_test_ok) else tested.said
}
