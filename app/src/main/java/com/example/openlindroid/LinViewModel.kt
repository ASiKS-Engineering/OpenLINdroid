package com.example.openlindroid

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class LinViewModel(application: Application) : AndroidViewModel(application) {

    var connectionStatus by mutableStateOf("Disconnected")
    var logMessages = mutableStateListOf<String>()
    var linMessages = mutableStateListOf<LinMessage>()
    
    var ldfData by mutableStateOf<LdfData?>(null)
    var selectedMode by mutableStateOf(LinMode.MONITOR)

    enum class LinMode {
        MONITOR, MASTER, SLAVE
    }

    private var usbLinManager: UsbLinManager? = null
    private val ldfParser = LdfParser()

    fun connect(context: Context) {
        if (usbLinManager != null) return

        connectionStatus = "Connecting..."
        val manager = UsbLinManager(
            context,
            onDataReceived = { data ->
                handleIncomingData(data)
            },
            onDebugMessage = { msg ->
                addLog("USB: $msg")
            }
        )

        if (manager.connect()) {
            usbLinManager = manager
            connectionStatus = "Connected"
            addLog("Connected to SmartLIN-USB")
        } else {
            connectionStatus = "Disconnected"
            addLog("Failed to connect")
        }
    }

    fun disconnect() {
        usbLinManager?.close()
        usbLinManager = null
        connectionStatus = "Disconnected"
        addLog("Disconnected")
    }

    private fun handleIncomingData(data: ByteArray) {
        val timestamp = System.currentTimeMillis()
        val text = String(data)
        // Simple parsing for ASCII protocol
        // Example: "R 10 01 02 03" -> Received ID 10 with data 01 02 03
        if (text.startsWith("R")) {
            val parts = text.split(" ")
            if (parts.size >= 2) {
                val id = parts[1].toIntOrNull(16) ?: 0
                val frameData = parts.drop(2).mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
                val frameName = ldfData?.frames?.get(id)?.name
                
                val msg = LinMessage(timestamp, id, frameData, LinMessage.MessageDirection.RECEIVED, frameName)
                viewModelScope.launch(Dispatchers.Main) {
                    linMessages.add(0, msg)
                    if (linMessages.size > 100) linMessages.removeAt(linMessages.size - 1)
                }
            }
        }
        addLog("RAW: ${text.trim()}")
    }

    private fun addLog(msg: String) {
        viewModelScope.launch(Dispatchers.Main) {
            logMessages.add(0, "${System.currentTimeMillis() % 100000}: $msg")
            if (logMessages.size > 50) logMessages.removeAt(logMessages.size - 1)
        }
    }

    fun loadLdf(file: File) {
        try {
            val content = file.readText()
            ldfData = ldfParser.parse(content)
            addLog("LDF Loaded: ${ldfData?.protocolVersion}, Speed: ${ldfData?.speed}kbps")
        } catch (e: Exception) {
            addLog("Error loading LDF: ${e.message}")
        }
    }

    fun sendMasterFrame(id: Int, data: ByteArray) {
        val hexId = String.format("%02X", id)
        val hexData = data.joinToString("") { String.format("%02X", it) }
        usbLinManager?.sendCommand("M $hexId $hexData")
        
        val msg = LinMessage(
            System.currentTimeMillis(),
            id,
            data,
            LinMessage.MessageDirection.SENT,
            ldfData?.frames?.get(id)?.name
        )
        linMessages.add(0, msg)
    }

    fun sendHeaderOnly(id: Int) {
        val hexId = String.format("%02X", id)
        usbLinManager?.sendCommand("H $hexId")
    }

    fun setupSlaveResponse(id: Int, data: ByteArray) {
        val hexId = String.format("%02X", id)
        val hexData = data.joinToString("") { String.format("%02X", it) }
        usbLinManager?.sendCommand("S $hexId $hexData")
    }

    fun clearMonitor() {
        linMessages.clear()
    }

    override fun onCleared() {
        super.onCleared()
        disconnect()
    }
}
