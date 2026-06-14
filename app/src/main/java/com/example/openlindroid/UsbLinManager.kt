package com.example.openlindroid

import android.content.Context
import android.hardware.usb.UsbManager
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

    fun connect(): Boolean {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
        if (availableDrivers.isEmpty()) {
            onDebugMessage("No USB-Serial devices found")
            return false
        }

        // Try to find a CP2102 device specifically if possible, otherwise take the first one
        val driver = availableDrivers.find { it.device.vendorId == 0x10C4 } ?: availableDrivers[0]
        
        val connection = manager.openDevice(driver.device)
        if (connection == null) {
            onDebugMessage("Opening device failed - check permissions")
            return false
        }

        port = driver.ports[0]
        try {
            port?.open(connection)
            // SmartLIN usually defaults to 115200 or 9600 for configuration
            port?.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            
            ioManager = SerialInputOutputManager(port, this)
            ioManager?.start()
            
            onDebugMessage("Connected to ${driver.device.productName ?: "USB Device"}")
            return true
        } catch (e: IOException) {
            onDebugMessage("Connection error: ${e.message}")
            return false
        }
    }

    fun sendCommand(cmd: String) {
        try {
            port?.write((cmd + "\r").toByteArray(), 100)
        } catch (e: IOException) {
            onDebugMessage("Write error: ${e.message}")
        }
    }

    fun sendRaw(data: ByteArray) {
        try {
            port?.write(data, 100)
        } catch (e: IOException) {
            onDebugMessage("Write error: ${e.message}")
        }
    }

    override fun onNewData(data: ByteArray) {
        onDataReceived(data)
    }

    override fun onRunError(e: Exception) {
        onDebugMessage("IO Error: ${e.message}")
    }

    fun close() {
        ioManager?.stop()
        try {
            port?.close()
        } catch (e: Exception) {
            // Ignore
        }
        port = null
    }
}
