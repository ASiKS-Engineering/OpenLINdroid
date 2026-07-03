package com.example.openlindroid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class UsbConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val device = intent.getParcelableExtra<android.hardware.usb.UsbDevice>(android.hardware.usb.UsbManager.EXTRA_DEVICE)
                if (device?.vendorId == 0x10C4 && device.productId == 0x8569) {
                    context?.let {
                        val usbLinManager = UsbLinManager(it, {}, {})
                        usbLinManager.requestPermission(device)
                    }
                }
            }
            "com.example.openlindroid.USB_PERMISSION" -> {
                val granted = intent.getBooleanExtra(android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted) {
                    // Permission granted
                }
            }
        }
    }
}
