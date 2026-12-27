package com.horse.jk_bms.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.repository.BmsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: BmsRepository,
) : ViewModel() {
    val loggingStatus = repository.loggingStatus
    val dataAgeSeconds = repository.dataAgeSeconds
    val sessionState = repository.sessionState
    val runtimeData = repository.runtimeData
    val isConnected = repository.isConnected
    val deviceInfo = repository.deviceInfo
    val lastDataTimestamp = repository.lastDataTimestamp

    fun disconnect(onDisconnected: () -> Unit) {
        viewModelScope.launch {
            repository.disconnect()
            onDisconnected()
        }
    }
}
