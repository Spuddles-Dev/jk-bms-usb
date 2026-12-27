package com.horse.jk_bms.ui.screen.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.horse.jk_bms.data.export.ExportFormat
import com.horse.jk_bms.viewmodel.ExportViewModel

@Composable
fun ExportDialog(
    onDismiss: () -> Unit,
    viewModel: ExportViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    var selectedFormat by rememberSaveable { mutableStateOf(ExportFormat.CSV) }
    var exportType by rememberSaveable { mutableStateOf("runtime") }
    var hours by rememberSaveable { mutableIntStateOf(24) }

    val dismiss = {
        viewModel.resetState()
        onDismiss()
    }
    LaunchedEffect(state.exportComplete) {
        if (state.exportComplete) {
            viewModel.share(context)
            if (viewModel.state.value.error == null) onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Export Data") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Includes saved records from all devices and sessions on this phone.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Format", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        enabled = !state.isExporting,
                        selected = selectedFormat == ExportFormat.CSV,
                        onClick = { selectedFormat = ExportFormat.CSV },
                        label = { Text("CSV") },
                    )
                    FilterChip(
                        enabled = !state.isExporting,
                        selected = selectedFormat == ExportFormat.JSON,
                        onClick = { selectedFormat = ExportFormat.JSON },
                        label = { Text("JSON") },
                    )
                }

                Text("Data Type", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        enabled = !state.isExporting,
                        selected = exportType == "runtime",
                        onClick = { exportType = "runtime" },
                        label = { Text("Runtime") },
                    )
                    FilterChip(
                        enabled = !state.isExporting,
                        selected = exportType == "faults",
                        onClick = { exportType = "faults" },
                        label = { Text("Faults") },
                    )
                }

                if (exportType == "runtime") {
                    Text("Time Range", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 6, 24, 72).forEach { h ->
                            FilterChip(
                                enabled = !state.isExporting,
                                selected = hours == h,
                                onClick = { hours = h },
                                label = { Text("${h}h") },
                            )
                        }
                    }
                }

                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (state.isExporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.export(File(context.cacheDir, "exports"), selectedFormat,
                        hours.takeIf { exportType == "runtime" })
                },
                enabled = !state.isExporting,
            ) {
                Text(if (state.error == null) "Export" else "Retry")
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text("Cancel")
            }
        },
    )
}
