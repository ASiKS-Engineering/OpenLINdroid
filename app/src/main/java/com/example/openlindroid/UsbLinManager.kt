package com.example.openlindroid

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException

class UsbLinManager(
    private val context: Context,
    private val onDataReceived: (ByteArray) -> Unit,
    private val onDebugMessage: (String) -> Unit
) : SerialInputOutputManager.Listener {

    private var port: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private var connection: UsbDeviceConnection? = null
    private val ACTION_USB_PERMISSION = "com.example.openlindroid.USB_PERMISSION"

    fun connect(baudRate: Int = 115200): Boolean {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        var attempts = 0
        val maxAttempts = 3
        
        while (attempts < maxAttempts) {
            attempts++
            onDebugMessage("Connection attempt $attempts/$maxAttempts...")
            
            // Custom ProbeTable to add support for PID 8569 / VID 10C4
            val customTable = UsbSerialProber.getDefaultProbeTable()
            customTable.addProduct(0x10C4, 0x8569, Cp21xxSerialDriver::class.java)
            
            val prober = UsbSerialProber(customTable)
            val availableDrivers = prober.findAllDrivers(manager)

            if (availableDrivers.isEmpty()) {
                if (attempts < maxAttempts) {
                    Thread.sleep(1000)
                    continue
                }
                onDebugMessage("No USB-Serial devices found")
                return false
            }

            // Try to find the specific device VID: 10C4, PID: 8569
            val driver = availableDrivers.find { 
                it.device.vendorId == 0x10C4 && it.device.productId == 0x8569 
            } ?: availableDrivers[0]
            
            if (!manager.hasPermission(driver.device)) {
                requestPermission(driver.device)
                return false
            }
            
            connection = manager.openDevice(driver.device)
            if (connection == null) {
                if (attempts < maxAttempts) {
                    onDebugMessage("Opening device failed, retrying...")
                    Thread.sleep(1000)
                    continue
                }
                onDebugMessage("Opening device failed - check permissions")
                return false
            }

            port = driver.ports[0]
            try {
                port?.open(connection)
                port?.setParameters(baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                
                // SmartLIN-USB V2.1 Interface Detection Mechanism
                onDebugMessage("Performing interface detection...")
                port?.setDTR(true)
                port?.setRTS(true)
                Thread.sleep(100)
                port?.setDTR(false)
                port?.setRTS(false)
                Thread.sleep(100)
                
                val ctsState = port?.cts ?: false
                if (ctsState) {
                    onDebugMessage("SmartLIN-USB V2.1 detected correctly and ready for use")
                } else {
                    onDebugMessage("Warning: SmartLIN-USB V2.1 not detected (CTS is OFF)")
                }

                // Ensure RTS is ON for normal transceiver operation
                port?.setRTS(true)

                // Activate CP210x Event-Insertion (EMBED_EVENTS)
                // This embeds the Line Status Register (LSR) into the data stream
                // Request: 0x15, Value: 0x0001 (Enable), Type: 0x41 (Host-to-Device, Vendor, Interface)
                val resEmbed = connection?.controlTransfer(0x41, 0x15, 0x01, 0, null, 0, 100)
                if (resEmbed != null && resEmbed >= 0) {
                    onDebugMessage("CP210x Event-Insertion activated")
                } else {
                    onDebugMessage("Warning: Failed to activate Event-Insertion")
                }

                ioManager = SerialInputOutputManager(port, this)
                ioManager?.start()
                
                onDebugMessage("Connected to ${driver.device.productName ?: "USB Device"} at $baudRate bps")
                return true
            } catch (e: IOException) {
                if (attempts < maxAttempts) {
                    onDebugMessage("Connection error: ${e.message}, retrying...")
                    Thread.sleep(1000)
                    continue
                }
                onDebugMessage("Connection error: ${e.message}")
                return false
            }
        }
        return false
    }

    fun requestPermission(device: android.hardware.usb.UsbDevice? = null) {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val targetDevice = device ?: findTargetDevice()
        
        if (targetDevice != null && !manager.hasPermission(targetDevice)) {
            onDebugMessage("Requesting USB permission for ${targetDevice.productName}...")
            val permissionIntent = PendingIntent.getBroadcast(
                context, 
                0, 
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), 
                PendingIntent.FLAG_MUTABLE
            )
            manager.requestPermission(targetDevice, permissionIntent)
        }
    }

    private fun findTargetDevice(): android.hardware.usb.UsbDevice? {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        return manager.deviceList.values.find { 
            it.vendorId == 0x10C4 && it.productId == 0x8569
        }
    }

    fun sendCommand(cmd: String) {
        try {
            onDebugMessage("TX CMD: $cmd")
            port?.write((cmd + "\r").toByteArray(), 100)
        } catch (e: IOException) {
            onDebugMessage("Write error: ${e.message}")
        }
    }

    fun sendRaw(data: ByteArray) {
        try {
            val hex = data.joinToString(" ") { String.format("%02X", it) }
            onDebugMessage("TX Data: $hex")
            port?.write(data, 100)
        } catch (e: IOException) {
            onDebugMessage("Write error: ${e.message}")
        }
    }

    fun setDTR(value: Boolean) {
        try {
            onDebugMessage("SET DTR: $value")
            port?.setDTR(value)
        } catch (e: IOException) {
            onDebugMessage("DTR error: ${e.message}")
        }
    }

    fun setRTS(value: Boolean) {
        try {
            onDebugMessage("SET RTS: $value")
            port?.setRTS(value)
        } catch (e: IOException) {
            onDebugMessage("RTS error: ${e.message}")
        }
    }

    override fun onNewData(data: ByteArray) {
        if (data.isNotEmpty()) {
            onDataReceived(data)
        }
    }

    override fun onRunError(e: Exception) {
        onDebugMessage("IO Error: ${e.message}")
    }

    fun close() {
        ioManager?.stop()
        try {
            port?.close()
            connection?.close()
        } catch (e: Exception) {
            // Ignore
        }
        port = null
        connection = null
    }
}
