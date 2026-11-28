package com.nuvio.app.features.downloads

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

internal actual object DeviceCharging {
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun isCharging(): Boolean? {
        val context = appContext ?: return null
        // The battery broadcast is sticky: registering with no receiver reads the latest state without listening for more.
        val status = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        }.getOrNull() ?: return null
        if (status < 0) return null
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }
}
