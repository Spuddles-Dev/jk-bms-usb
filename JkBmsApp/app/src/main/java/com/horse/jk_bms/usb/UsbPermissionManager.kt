package com.horse.jk_bms.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UsbPermissionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val manager: UsbManager,
) {
    suspend fun awaitPermission(device: UsbDevice) = withContext(Dispatchers.Main.immediate) {
        if (manager.hasPermission(device)) return@withContext
        val action = "${context.packageName}.USB_PERMISSION.${requests.incrementAndGet()}"
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val received = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                if (received?.deviceName != device.deviceName) return
                when (intent.action) {
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> result.completeExceptionally(IOException("USB device removed"))
                    action -> result.complete(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                }
            }
        }
        val filter = IntentFilter(action).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        var pending: PendingIntent? = null
        try {
            if (!manager.deviceList.containsKey(device.deviceName)) throw IOException("USB device removed")
            val flags = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
            pending = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), flags)
            manager.requestPermission(device, pending)
            val granted = withTimeoutOrNull(60_000) { result.await() }
                ?: throw IOException("USB permission request timed out")
            if (!granted || !manager.hasPermission(device)) throw IOException("USB permission denied")
            if (!manager.deviceList.containsKey(device.deviceName)) throw IOException("USB device removed")
        } finally {
            pending?.cancel()
            context.unregisterReceiver(receiver)
        }
    }

    private companion object {
        val requests = AtomicInteger()
    }
}
