package com.horse.jk_bms.viewmodel

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.data.export.DataExporter
import com.horse.jk_bms.data.export.ExportFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import java.io.File
import javax.inject.Inject

data class ExportState(
    val isExporting: Boolean = false,
    val exportComplete: Boolean = false,
    val exportedFile: String = "",
    val error: String? = null,
)

@HiltViewModel
class ExportViewModel @Inject constructor(
    private val dataExporter: DataExporter,
) : ViewModel() {

    private val _state = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private var job: Job? = null

    fun export(directory: File, format: ExportFormat, hours: Int?) {
        if (_state.value.isExporting || _state.value.exportComplete) return
        _state.value = ExportState(isExporting = true)
        job = viewModelScope.launch {
            try {
                val file = if (hours == null) dataExporter.exportFaults(directory, format)
                else dataExporter.exportRuntimeData(System.currentTimeMillis() - hours * 3600000L, format, directory)
                _state.value = ExportState(exportComplete = true, exportedFile = file.absolutePath)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.value = ExportState(error = "Export failed. Check available storage and retry.")
            }
        }
    }

    fun share(context: Context) {
        val completed = _state.value
        if (!completed.exportComplete) return
        _state.value = ExportState()
        try {
            val intent = shareIntent(context, File(completed.exportedFile))
            context.startActivity(Intent.createChooser(intent, "Export BMS Data"))
        } catch (error: Exception) {
            _state.value = ExportState(error = "Sharing failed. Check available apps and retry.")
        }
    }

    internal fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = ExportFormat.valueOf(file.extension.uppercase()).mime
            clipData = android.content.ClipData.newUri(context.contentResolver, "BMS export", uri)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun resetState() {
        job?.cancel()
        _state.value = ExportState()
    }
}
