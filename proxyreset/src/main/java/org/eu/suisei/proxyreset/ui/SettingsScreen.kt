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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    var saveMessage by remember(config) { mutableStateOf<String?>(null) }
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
            "Settings",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
        )

        Section("Root") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (root) {
                        true -> "Available. The switch starts and stops Xray and sets the proxy."
                        false -> "Not available. The switch only resets the proxy to the default; " +
                            "Xray and setting a proxy need root."
                        null -> "Checking…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRecheckRoot, enabled = enabled && root != null) { Text("Recheck") }
            }
        }

        Section("Xray (root)") {
            OutlinedTextField(
                value = start,
                onValueChange = { start = it },
                label = { Text("Start command") },
                supportingText = { Text("Must leave the process running in the background") },
                textStyle = mono,
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = stop,
                onValueChange = { stop = it },
                label = { Text("Stop command (optional)") },
                supportingText = { Text("Runs first; the process is then stopped with SIGTERM, then SIGKILL") },
                textStyle = mono,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state,
                onValueChange = { state = it },
                label = { Text("State command (optional)") },
                supportingText = {
                    Text("Exit code 0 means connected. Empty: connected when the proxy is set and the process is running")
                },
                textStyle = mono,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = process,
                onValueChange = { process = it },
                label = { Text("Process name") },
                isError = !processValid,
                supportingText = {
                    Text(if (processValid) "Used to check, wait for and stop the process" else "Letters, digits, . _ - only")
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
                ) { Text("Defaults") }
                Spacer(Modifier.weight(1f))
                saveMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                }
                Button(
                    onClick = { saveMessage = if (onSaveConfig(edited)) "Saved" else "Could not save" },
                    enabled = enabled && processValid && edited != config && start.isNotBlank(),
                ) { Text("Save") }
            }
        }

        Section("Boot") {
            Row(
                Modifier.fillMaxWidth().clickable { onBootResetChange(!bootReset) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Reset proxy on boot", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Clears http_proxy when the device starts, with or without root (needs WRITE_SECURE_SETTINGS).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = bootReset, onCheckedChange = onBootResetChange)
            }
        }

        Section("Permission") {
            Text(
                "WRITE_SECURE_SETTINGS: " + if (hasPermission) "granted" else "not granted",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Needed for the boot reset and for the switch without root. Grant it from an authorized ADB shell:",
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
