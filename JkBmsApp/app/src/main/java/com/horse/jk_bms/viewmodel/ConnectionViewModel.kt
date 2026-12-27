package com.horse.jk_bms.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.connection.SessionState
import com.horse.jk_bms.repository.BmsRepository
import com.horse.jk_bms.usb.UsbDeviceInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConnectionState(
    val devices: List<UsbDeviceInfo> = emptyList(),
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val permissionPending: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ConnectionViewModel @Inject constructor(
    private val repository: BmsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ConnectionState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.devicesChanged.collect { refreshDevices() }
        }
        viewModelScope.launch {
            repository.sessionState.collect { session ->
                _state.update { it.copy(permissionPending = session is SessionState.PermissionPending) }
            }
        }
    }

    fun refreshDevices() {
        _state.update { it.copy(isScanning = true, error = null) }
        try {
            val devices = repository.listDevices()
            _state.update { it.copy(devices = devices, isScanning = false) }
        } catch (error: Exception) {
            _state.update { it.copy(isScanning = false, error = error.message) }
        }
    }

    fun connect(deviceInfo: UsbDeviceInfo, onConnected: () -> Unit) {
        if (_state.value.isConnecting) return
        _state.update { it.copy(isConnecting = true, error = null) }
        viewModelScope.launch {
            try {
                val result = repository.connect(deviceInfo)
                if (result.isSuccess) onConnected()
                else _state.update { it.copy(error = result.exceptionOrNull()?.message ?: "Connection failed") }
            } catch (error: CancellationException) {
                if (!currentCoroutineContext().isActive) throw error
                _state.update { it.copy(error = "Connection cancelled or USB device removed") }
            } finally {
                _state.update { it.copy(isConnecting = false, permissionPending = false) }
            }
        }
    }
}
