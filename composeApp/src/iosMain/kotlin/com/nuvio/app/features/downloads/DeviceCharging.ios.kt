package com.nuvio.app.features.downloads

import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryState

internal actual object DeviceCharging {
    actual fun isCharging(): Boolean? {
        val device = UIDevice.currentDevice
        // Battery state reads as Unknown until monitoring is switched on; it stays on for the life of the app.
        if (!device.batteryMonitoringEnabled) device.batteryMonitoringEnabled = true
        return when (device.batteryState) {
            UIDeviceBatteryState.UIDeviceBatteryStateCharging, UIDeviceBatteryState.UIDeviceBatteryStateFull -> true
            UIDeviceBatteryState.UIDeviceBatteryStateUnplugged -> false
            else -> null
        }
    }
}
