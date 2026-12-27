package com.horse.jk_bms.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.horse.jk_bms.protocol.ConfigSchema
import com.horse.jk_bms.viewmodel.SettingsState
import com.horse.jk_bms.viewmodel.SettingsViewModel

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    SettingsContent(
        state, onBack, viewModel::updateInput, viewModel::resetEdits, viewModel::prepareWrite,
        viewModel::dismissReview, viewModel::writeConfig,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    state: SettingsState,
    onBack: () -> Unit,
    onInput: (String, String) -> Unit,
    onReset: () -> Unit,
    onReview: () -> Unit,
    onDismissReview: () -> Unit,
    onWrite: () -> Unit,
) {
    val invalid = state.invalidFields
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onReset, enabled = state.hasUnsavedChanges && !state.isWriting) { Text("Reset") }
                },
            )
        },
        bottomBar = {
            Button(
                onClick = onReview,
                enabled = !state.isWriting && state.hasUnsavedChanges && state.isValid,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(if (state.isWriting) "Writing and verifying…" else "Review changes") }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DiagnosticsCard() }
            if (state.config == null) {
                item { Text("Waiting for configuration from the connected BMS.") }
            } else {
                item {
                    Text("Configuration", style = MaterialTheme.typography.titleLarge)
                    Text("Ranges follow the archived protocol. Write compatibility requires hardware validation.")
                }
                state.error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                if (state.writeSuccess == true) item { Text("Configuration verified by readback.") }
                if (state.conflicts.isNotEmpty()) item {
                    Text("Settings changed on the BMS. Reset or re-enter highlighted fields before saving.",
                        color = MaterialTheme.colorScheme.error)
                }
                items(ConfigSchema.fields, key = { it.name }) { field ->
                    val conflict = field.name in state.conflicts
                    OutlinedTextField(
                        value = state.inputs[field.name].orEmpty(),
                        onValueChange = { onInput(field.name, it) },
                        label = { Text(field.label) },
                        suffix = { Text(field.unit) },
                        supportingText = {
                            Text(if (conflict) "Changed on BMS; reset or re-enter" else
                                "${field.min}–${field.max}; step ${1.0 / field.factor}" +
                                    if (field.name in invalid) "; check value and protection/recovery order" else "")
                        },
                        isError = field.name in invalid || conflict,
                        enabled = !state.isWriting,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (field.min < 0) KeyboardType.Ascii else KeyboardType.Decimal,
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item { Text("Multiplex switch bits are preserved. Enable flags are read-only.") }
            }
        }
    }
    state.review?.let { review ->
        AlertDialog(
            onDismissRequest = onDismissReview,
            title = { Text("Confirm configuration changes") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    review.changes.forEach { Text(it, modifier = Modifier.padding(bottom = 8.dp)) }
                    Text("Other values will be preserved. A fresh read must match the reviewed baseline before writing.")
                }
            },
            confirmButton = {
                TextButton(onClick = onWrite, enabled = !state.isWriting) {
                    Text(if (state.isWriting) "Verifying…" else "Write and verify")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissReview, enabled = !state.isWriting) { Text("Cancel") }
            },
        )
    }
}
