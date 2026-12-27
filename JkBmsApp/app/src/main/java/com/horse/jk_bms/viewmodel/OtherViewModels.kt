package com.horse.jk_bms.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.model.BmsFaultInfo
import com.horse.jk_bms.model.BmsRuntimeData
import com.horse.jk_bms.repository.BmsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class CellsViewModel @Inject constructor(
    repository: BmsRepository,
) : ViewModel() {
    val runtimeData: StateFlow<BmsRuntimeData?> = repository.runtimeData
}

@HiltViewModel
class DeviceInfoViewModel @Inject constructor(
    private val repository: BmsRepository,
) : ViewModel() {
    val deviceInfo = repository.deviceInfo
}

@HiltViewModel
class FaultsViewModel @Inject constructor(
    private val repository: BmsRepository,
) : ViewModel() {
    val faultInfo: StateFlow<BmsFaultInfo?> = repository.faultInfo
}

@HiltViewModel
class LogsViewModel @Inject constructor(
    private val repository: BmsRepository,
) : ViewModel() {
    val systemLog = repository.systemLog
    val sessionId = repository.sessionId
    private val _status = MutableStateFlow("Disconnected")
    val status = _status.asStateFlow()
    private var request: Job? = null

    init {
        viewModelScope.launch {
            sessionId.collect { id ->
                request?.cancel()
                request = null
                if (id == null) _status.value = "Disconnected" else refresh()
            }
        }
    }

    fun refresh() {
        val id = sessionId.value ?: return
        if (request?.isActive == true) return
        _status.value = "Loading logs…"
        request = viewModelScope.launch {
            val result = repository.refreshSystemLog()
            if (sessionId.value == id) {
                _status.value = when {
                    result.isFailure -> "Could not load logs. Try refreshing."
                    (systemLog.value?.logCount ?: 0L) == 0L -> "No log entries"
                    else -> ""
                }
            }
        }
    }
}
