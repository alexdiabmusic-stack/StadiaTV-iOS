package com.nuvio.app.features.downloads

/** Whether the device is on a charger, for the "only while charging" setting. Null when the platform will not say. */
internal expect object DeviceCharging {
    fun isCharging(): Boolean?
}
