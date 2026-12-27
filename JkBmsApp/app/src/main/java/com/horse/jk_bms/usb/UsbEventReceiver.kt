package com.horse.jk_bms.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed class UsbEvent {
    data class DeviceAttached(val deviceName: String) : UsbEvent()
    data class DeviceDetached(val deviceName: String) : UsbEvent()
}

interface UsbEvents {
    val events: Flow<UsbEvent>
}

@Singleton
class UsbEventReceiver @Inject constructor(
    @ApplicationContext private val context: Context,
) : UsbEvents {
    override val events: Flow<UsbEvent> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    ?: return
                when (intent.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> trySend(UsbEvent.DeviceAttached(device.deviceName))
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> trySend(UsbEvent.DeviceDetached(device.deviceName))
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }.buffer(Channel.UNLIMITED)
}
