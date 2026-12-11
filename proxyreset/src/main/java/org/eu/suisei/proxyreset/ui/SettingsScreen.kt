package org.eu.suisei.proxyreset.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.eu.suisei.proxyreset.R
import org.eu.suisei.proxyreset.XrayConfig

private const val GRANT_COMMAND =
    "adb shell pm grant org.eu.suisei.proxyreset android.permission.WRITE_SECURE_SETTINGS"

@Composable
fun SettingsScreen(
    root: Boolean?,
    hasPermission: Boolean,
    config: XrayConfig,
    bootReset: Boolean,
    enabled: Boolean,
    onRecheckRoot: () -> Unit,
    onSaveConfig: (XrayConfig) -> Boolean,
    onBootResetChange: (Boolean) -> Unit,
) {
    var start by remember(config) { mutableStateOf(config.startCommand) }
    var stop by remember(config) { mutableStateOf(config.stopCommand) }
    var state by remember(config) { mutableStateOf(config.stateCommand) }
    var process by remember(config) { mutableStateOf(config.processName) }
    var saveMessage by remember(config) { mutableStateOf<Int?>(null) }
    val edited = XrayConfig(start, stop, state, process)
    val processValid = XrayConfig.isValidProcessName(process)
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
        )

        Section(stringResource(R.string.section_root)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        when (root) {
                            true -> R.string.root_available
                            false -> R.string.root_unavailable
                            null -> R.string.root_checking
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRecheckRoot, enabled = enabled && root != null) { Text(stringResource(R.string.action_recheck)) }
            }
        }

        Section(stringResource(R.string.section_xray)) {
            OutlinedTextField(
                value = start,
                onValueChange = { start = it },
                label = { Text(stringResource(R.string.field_start)) },
                supportingText = { Text(stringResource(R.string.field_start_help)) },
                textStyle = mono,
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = stop,
                onValueChange = { stop = it },
                label = { Text(stringResource(R.string.field_stop)) },
                supportingText = { Text(stringResource(R.string.field_stop_help)) },
                textStyle = mono,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state,
                onValueChange = { state = it },
                label = { Text(stringResource(R.string.field_state)) },
                supportingText = {
                    Text(stringResource(R.string.field_state_help))
                },
                textStyle = mono,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = process,
                onValueChange = { process = it },
                label = { Text(stringResource(R.string.field_process)) },
                isError = !processValid,
                supportingText = {
                    Text(stringResource(if (processValid) R.string.field_process_help else R.string.field_process_invalid))
                },
                singleLine = true,
                textStyle = mono,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        val d = XrayConfig()
                        start = d.startCommand; stop = d.stopCommand; state = d.stateCommand; process = d.processName
                    },
                    enabled = enabled,
                ) { Text(stringResource(R.string.action_defaults)) }
                Spacer(Modifier.weight(1f))
                saveMessage?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                }
                Button(
                    onClick = { saveMessage = if (onSaveConfig(edited)) R.string.msg_saved else R.string.msg_save_failed },
                    enabled = enabled && processValid && edited != config && start.isNotBlank(),
                ) { Text(stringResource(R.string.action_save)) }
            }
        }

        Section(stringResource(R.string.section_boot)) {
            Row(
                Modifier.fillMaxWidth().clickable { onBootResetChange(!bootReset) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.boot_reset), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.boot_reset_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = bootReset, onCheckedChange = onBootResetChange)
            }
        }

        Section(stringResource(R.string.section_permission)) {
            Text(
                stringResource(if (hasPermission) R.string.permission_granted else R.string.permission_not_granted),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.permission_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SelectionContainer { Text(GRANT_COMMAND, style = mono) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}
