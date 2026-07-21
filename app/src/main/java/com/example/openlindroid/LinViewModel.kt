package com.example.openlindroid

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class LinViewModel(application: Application) : AndroidViewModel(application) {

    // UI State
    var connectionStatus by mutableStateOf("Disconnected")
    var logMessages = mutableStateListOf<String>()
    var ldfData by mutableStateOf<LdfData?>(null)
    var selectedMode by mutableStateOf(LinMode.MONITOR)
    var manualBaudRate by mutableStateOf("19200")
    var isSortDescending by mutableStateOf(true)

    // Dummy properties to satisfy older UI code if any remains
    val linMessages = mutableStateListOf<LinMessage>()

    enum class LinMode { MONITOR, MASTER, SLAVE, LOG, SETTINGS }

    private var usbLinManager: UsbLinManager? = null
    private val _internalLogChannel = Channel<String>(Channel.UNLIMITED)
    private var messageIndex = 0
    private var timeoutJob: Job? = null
    var firstFrameTimestamp by mutableStateOf<Long?>(null)
    
    private val protocolEngine = LinProtocolEngine(
        logger = { addLog("ENGINE: $it") },
        onFrameChunkReady = { chunk ->
            viewModelScope.launch(Dispatchers.Main) {
                val frame = ldfData?.frames?.get(chunk.id)
                val msg = LinMessage(
                    index = messageIndex++,
                    timestamp = chunk.timestamp,
                    id = chunk.id,
                    pid = if (chunk.data.size >= 3) chunk.data[2].toInt() and 0xFF else 0,
                    data = if (chunk.data.size > 4) chunk.data.sliceArray(3 until chunk.data.size - 1) else byteArrayOf(),
                    checksum = if (chunk.data.size >= 4) chunk.data.last().toInt() and 0xFF else 0,
                    checksumModel = if (chunk.id >= 0x3C) "standard" else "enhanced", 
                    direction = LinMessage.MessageDirection.RECEIVED,
                    frameName = frame?.name ?: "ID: 0x${String.format("%02X", chunk.id)}",
                    state = if (chunk.state == "N_A") "NoAnswer" else "OK"
                )
                if (msg.id != 0x00 || chunk.data.size > 1) { // Filter out phantom ID 0 frames
                    if (firstFrameTimestamp == null) {
                        firstFrameTimestamp = msg.timestamp
                    }
                    linMessages.add(0, msg)
                    if (linMessages.size > 1000) linMessages.removeAt(linMessages.size - 1)
                }
            }
        }
    )

    init {
        UsbLinManager(application, {}, {}).requestPermission()

        // Centralized Log Processor
        viewModelScope.launch(Dispatchers.IO) {
            val logFile = File(application.filesDir, "openlindroid.log")
            _internalLogChannel.consumeAsFlow().collect { entry ->
                try {
                    logFile.appendText("$entry\n")
                    withContext(Dispatchers.Main) {
                        logMessages.add(0, entry)
                        if (logMessages.size > 2000) logMessages.removeAt(logMessages.size - 1)
                    }
                } catch (e: Exception) { }
            }
        }
    }

    fun connect(context: Context) {
        if (usbLinManager != null) return
        val baud = manualBaudRate.toIntOrNull() ?: 19200
        connectionStatus = "Connecting..."

        val manager = UsbLinManager(context, 
            onDataReceived = { data -> 
                // Rohdaten-Analyse: Wir loggen JEDES empfangene Byte
                val hex = data.joinToString(" ") { String.format("%02X", it) }
                addLog("RX RAW: $hex")
                
                protocolEngine.processRawBytes(data)
                
                // Reset Timeout
                timeoutJob?.cancel()
                timeoutJob = viewModelScope.launch {
                    delay(50) // Wait 50ms for more data
                    protocolEngine.forceTimeout()
                }

                data.forEach { byte ->
                    val value = byte.toInt() and 0xFF
                    if (value == 0x7D) {
                        addLog("!!! ESCAPE 0x7D detected !!!")
                    }
                }
            },
            onDebugMessage = { msg -> addLog("USB: $msg") }
        )

        if (manager.connect(baud)) {
            usbLinManager = manager
            connectionStatus = "USB Connected"
            addLog("Connected @ $baud bps")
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

    private fun addLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        _internalLogChannel.trySend("$time: $msg")
    }

    fun deleteLogFile() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val logFile = File(getApplication<Application>().filesDir, "openlindroid.log")
                if (logFile.exists()) logFile.delete()
                withContext(Dispatchers.Main) {
                    logMessages.clear()
                    addLog("Log file deleted")
                }
            } catch (e: Exception) { }
        }
    }

    fun loadLdf(file: File) {
        try {
            ldfData = LdfParser().parse(file.readText())
            addLog("LDF Loaded")
        } catch (e: Exception) { addLog("Error loading LDF") }
    }

    fun sendMasterFrame(id: Int, data: ByteArray) {
        // Logic removed for debug
    }

    fun setupSlaveResponse(id: Int, data: ByteArray) {
        // Logic removed for debug
    }

    fun clearMonitor() { 
        linMessages.clear() 
        firstFrameTimestamp = null
    }

    override fun onCleared() { super.onCleared(); disconnect() }
}
