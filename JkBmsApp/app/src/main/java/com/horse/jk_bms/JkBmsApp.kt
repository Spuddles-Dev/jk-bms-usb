package com.horse.jk_bms

import android.app.Application
import com.horse.jk_bms.diagnostics.Diagnostics
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class JkBmsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { Diagnostics.initialize(this) }
    }
}
