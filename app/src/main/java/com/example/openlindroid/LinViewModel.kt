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

    var connectionStatus by mutableStateOf("Disconnected")
    var logMessages = mutableStateListOf<String>()
    var linMessages = mutableStateListOf<LinMessage>()
    
    private var messageIndexCounter = 0
    private var escapeState = 0 // 0: Normal, 1: Saw Escape Char (0x00)
    
    var ldfData by mutableStateOf<LdfData?>(null)
    var selectedMode by mutableStateOf(LinMode.MONITOR)
    var manualBaudRate by mutableStateOf("19200")
    var isSortDescending by mutableStateOf(true)

    enum class LinMode {
        MONITOR, MASTER, SLAVE, LOG, SETTINGS
    }

    private var usbLinManager: UsbLinManager? = null
    private val ldfParser = LdfParser()
    private val _rawByteFlow = MutableSharedFlow<Int>(
        extraBufferCapacity = 8192,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val _internalLogChannel = Channel<String>(Channel.UNLIMITED)
    
    private var listenerJob: Job? = null
    private var masterJob: Job? = null
    private var slaveJob: Job? = null

    init {
        // Check for SmartLIN-USB and request permission if needed on startup
        UsbLinManager(application, {}, {}).requestPermission()

        // Centralized Log Processor (Batched & Reliable)
        viewModelScope.launch(Dispatchers.IO) {
            val logFile = File(application.filesDir, "openlindroid.log")
            val batch = mutableListOf<String>()
            
            launch {
                while (isActive) {
                    delay(10000)
                    addLog("--- HEARTBEAT: App Version ${BuildConfig.VERSION_NAME} ---")
                }
            }

            _internalLogChannel.consumeAsFlow().collect { entry ->
                try {
                    logFile.appendText("$entry\n")
                    batch.add(entry)
                    
                    if (batch.size >= 5 || !isActive) {
                        val currentBatch = batch.toList()
                        batch.clear()
                        withContext(Dispatchers.Main) {
                            currentBatch.forEach { logMessages.add(0, it) }
                            while (logMessages.size > 2000) logMessages.removeAt(logMessages.size - 1)
                        }
                    }
                } catch (e: Exception) {
                    println("Log Error: ${e.message}")
                }
            }
        }

        viewModelScope.launch {
            snapshotFlow { Pair(selectedMode, connectionStatus) }
                .collect { (mode, status) ->
                    manageTasks(mode, status)
                }
        }
    }

    private fun manageTasks(mode: LinMode, status: String) {
        val isConnected = status.startsWith("Connected") || status == "USB Connected"

        // Listener Task: Always active when connected (monitors all traffic)
        if (isConnected) {
            if (listenerJob?.isActive != true) {
                listenerJob = startListenerTask()
            }
        } else {
            listenerJob?.cancel()
            listenerJob = null
        }

        // Master Task: Active when Master tab is selected
        if (isConnected && mode == LinMode.MASTER) {
            if (masterJob?.isActive != true) {
                masterJob = startMasterTask()
            }
        } else {
            masterJob?.cancel()
            masterJob = null
        }

        // Slave Task: Active when Master or Slave tab is selected
        if (isConnected && (mode == LinMode.MASTER || mode == LinMode.SLAVE)) {
            if (slaveJob?.isActive != true) {
                slaveJob = startSlaveTask()
            }
        } else {
            slaveJob?.cancel()
            slaveJob = null
        }
    }

    private fun startListenerTask() = viewModelScope.launch(Dispatchers.IO) {
        addLog("Listener Task: Active")
        var state = 0 // 0: IDLE/WAIT_BREAK, 1: WAIT_SYNC, 2: WAIT_PID, 3: DATA
        var timestamp = 0L
        var currentId = -1
        var currentPid = -1
        val currentFrameData = mutableListOf<Byte>()
        
        try {
            _rawByteFlow.collect { value ->
                if (value == 256) { // Verified Hardware Break via Event-Insertion
                    if (state == 3) {
                        finalizeFrame(currentId, currentPid, currentFrameData, timestamp)
                    } else if (state == 1 || state == 2) {
                        pushCapturedMessage(0, 0, byteArrayOf(), -1, "N/A", "H_E", timestamp)
                    }
                    
                    state = 1
                    timestamp = System.currentTimeMillis()
                    currentFrameData.clear()
                    currentId = -1
                    currentPid = -1
                } else {
                    when (state) {
                        1 -> { // Expecting Sync Field 0x55
                            if (value == 0x55) {
                                state = 2
                            } else {
                                addLog("Error: Expected 0x55 but got 0x${String.format("%02X", value)}")
                                pushCapturedMessage(0, 0, byteArrayOf(), -1, "N/A", "SF_E", timestamp)
                                state = 0
                            }
                        }
                        2 -> { // Expecting PID
                            currentPid = value and 0xFF
                            currentId = currentPid and 0x3F
                            state = 3
                        }
                        3 -> { // Collecting Data + Checksum
                            currentFrameData.add(value.toByte())
                            // If we know the size and have data + checksum, we can finalize immediately
                            if (isFrameFinished(currentId, currentFrameData)) {
                                finalizeFrame(currentId, currentPid, currentFrameData, timestamp)
                                state = 0
                            }
                        }
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                addLog("Listener Task: Stopped")
            }
        }
    }

    private fun isFrameFinished(id: Int, data: List<Byte>): Boolean {
        if (id == -1) return false
        val expectedSize = ldfData?.frames?.get(id)?.size ?: 8
        // Finished when we have Data Bytes + 1 Checksum Byte
        return data.size >= (expectedSize + 1)
    }

    private fun finalizeFrame(id: Int, pid: Int, allData: List<Byte>, timestamp: Long) {
        if (allData.isEmpty()) {
            pushCapturedMessage(id, pid, byteArrayOf(), -1, "N/A", "N_A", timestamp)
            return
        }
        
        // A LIN response always has a checksum byte at the end.
        // If we only have 1 byte, it might be an orphaned checksum or a 0-byte frame (not standard).
        // Standard frames have 1-8 bytes of data + 1 byte checksum.
        if (allData.size < 2 && ldfData?.frames?.get(id)?.size ?: 1 > 0) {
            // If we expect data but got less than 2 bytes (data + cs), mark as partial/no answer
            pushCapturedMessage(id, pid, allData.toByteArray(), -1, "N/A", "N_A", timestamp)
            return
        }

        val frameData = allData.dropLast(1).toByteArray()
        val checksum = allData.last().toInt() and 0xFF
        
        addLog("Frame Complete: ID 0x${String.format("%02X", id)}, Data: ${frameData.joinToString(" ") { String.format("%02X", it) }}")
        
        val model = if (id >= 0x3C) "Classic" else {
            ldfData?.protocolVersion?.let { if (it.startsWith("2")) "Enhanced" else "Classic" } ?: "Enhanced"
        }
        val name = ldfData?.frames?.get(id)?.name
        
        pushCapturedMessage(id, pid, frameData, checksum, model, "OK", timestamp, name)
    }

    private fun pushCapturedMessage(
        id: Int, 
        pid: Int,
        data: ByteArray, 
        checksum: Int, 
        model: String, 
        state: String, 
        timestamp: Long,
        name: String? = null
    ) {
        if (state != "OK") {
            addLog("Protocol State: $state (ID: 0x${String.format("%02X", id)})")
        }

        viewModelScope.launch(Dispatchers.Main) {
            val msg = LinMessage(
                index = ++messageIndexCounter,
                timestamp = timestamp,
                id = id,
                pid = pid,
                data = data,
                checksum = checksum,
                checksumModel = model,
                direction = LinMessage.MessageDirection.RECEIVED,
                frameName = name,
                state = state
            )
            linMessages.add(0, msg)
            if (linMessages.size > 200) linMessages.removeAt(linMessages.size - 1)
        }
    }

    private fun startMasterTask() = viewModelScope.launch(Dispatchers.IO) {
        addLog("Master Task: Active")
        try {
            while (isActive) {
                // Background master logic will go here
                delay(1000)
            }
        } finally {
            withContext(NonCancellable) {
                addLog("Master Task: Stopped")
            }
        }
    }

    private fun startSlaveTask() = viewModelScope.launch(Dispatchers.IO) {
        addLog("Slave Task: Active")
        var state = 0 // 0: Wait for Break, 1: Wait for Sync, 2: Wait for PID
        
        try {
            _rawByteFlow.collect { value ->
                if (value == 0x00 && state == 0) { // Synchronisation Break
                    state = 1 
                } else if (state == 1 && value == 0x55) { // Sync Byte detected
                    state = 2
                } else if (state == 2) { // PID Byte detected
                    // Logic to check if we should respond to this ID will go here
                    state = 0
                }
            }
        } finally {
            withContext(NonCancellable) {
                addLog("Slave Task: Stopped")
            }
        }
    }

    fun connect(context: Context) {
        if (usbLinManager != null) return

        val baud = if (ldfData != null && (selectedMode == LinMode.MASTER || selectedMode == LinMode.SLAVE)) {
            (ldfData!!.speed * 1000).toInt()
        } else {
            manualBaudRate.toIntOrNull() ?: 19200
        }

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

        if (manager.connect(baud)) {
            usbLinManager = manager
            connectionStatus = "USB Connected"
            addLog("Connected to SmartLIN-USB @ $baud")
            // Query adapter to see if it can communicate
            manager.sendCommand("V")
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
        if (data.isEmpty()) return
        
        // Log raw escaped bytes for debugging
        val rawHex = data.joinToString(" ") { String.format("%02X", it) }
        addLog("USB RX (Escaped): $rawHex")

        // Broadcast decoded bytes to active tasks
        data.forEach { byte ->
            val value = byte.toInt() and 0xFF
            
            if (escapeState == 0) {
                if (value == 0x00) {
                    escapeState = 1 // Enter escape sequence
                } else {
                    _rawByteFlow.tryEmit(value) // Normal data
                }
            } else {
                // escapeState == 1: Handling byte after 0x00
                if (value == 0x00) {
                    // Double 0x00 means a single real data byte 0
                    _rawByteFlow.tryEmit(0)
                } else if ((value and 0x10) != 0) {
                    // LSR bit 4 (0x10) is the Break flag
                    _rawByteFlow.tryEmit(256) // Verified Synchronisation Break
                    addLog("--- LIN Break Detected (Event-Insertion) ---")
                } else {
                    // Other status bits ( framing error 0x08, etc)
                    // Treat as break if it's a framing error without data
                    if ((value and 0x08) != 0) {
                        _rawByteFlow.tryEmit(256)
                        addLog("--- LIN Break Detected (Framing Error) ---")
                    }
                }
                escapeState = 0 // Reset to normal
            }
        }

        // Also check for ASCII responses (V, E, etc) - though rare in Event-Insertion mode
        try {
            val rawText = String(data, Charsets.US_ASCII)
            if (rawText.any { it in 'A'..'Z' || it == ':' }) {
                rawText.split("\r", "\n").filter { it.isNotBlank() }.forEach { line ->
                    val text = line.trim()
                    if (text.startsWith("V")) {
                        viewModelScope.launch(Dispatchers.Main) {
                            if (connectionStatus == "USB Connected") {
                                connectionStatus = "Connected to Car"
                            }
                        }
                        addLog("Adapter Info: $text")
                    } else if (text.startsWith("E")) {
                        viewModelScope.launch(Dispatchers.Main) {
                            if (text.contains("POWER") || text.contains("01")) {
                                connectionStatus = "No Car Power"
                            }
                        }
                        addLog("Adapter Error: $text")
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore
        }
    }

    private fun addLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        _internalLogChannel.trySend("$time: $msg")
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
        val pid = calculatePid(id)
        
        viewModelScope.launch(Dispatchers.IO) {
            // Procedure: Set DTR, Reset DTR, Set DTR, RTS ON, send 0x28, 0x05, 0x55, PID
            usbLinManager?.setDTR(true)
            delay(10)
            usbLinManager?.setDTR(false)
            delay(10)
            usbLinManager?.setDTR(true)
            delay(10)
            usbLinManager?.setRTS(true)
            delay(10)
            
            // Send Header
            usbLinManager?.sendRaw(byteArrayOf(0x28.toByte(), 0x05.toByte(), 0x55.toByte(), pid.toByte()))
            
            // Send Data + Checksum
            if (data.isNotEmpty()) {
                val checksum = calculateChecksum(id, data)
                usbLinManager?.sendRaw(data + byteArrayOf(checksum.toByte()))
            }
        }
        
        val model = if (id >= 0x3C) "Classic" else {
            ldfData?.protocolVersion?.let { if (it.startsWith("2")) "Enhanced" else "Classic" } ?: "Enhanced"
        }

        val msg = LinMessage(
            index = ++messageIndexCounter,
            timestamp = System.currentTimeMillis(),
            id = id,
            pid = pid,
            data = data,
            checksum = if (data.isNotEmpty()) calculateChecksum(id, data) else 0, 
            checksumModel = model,
            direction = LinMessage.MessageDirection.SENT,
            frameName = ldfData?.frames?.get(id)?.name
        )
        viewModelScope.launch(Dispatchers.Main) {
            linMessages.add(0, msg)
        }
    }

    private fun calculateChecksum(id: Int, data: ByteArray): Int {
        var sum = 0
        // Enhanced checksum (LIN 2.x) includes the PID
        // Diagnostic frames (0x3C, 0x3D) always use Classic checksum
        val isEnhanced = id < 0x3C && ldfData?.protocolVersion?.startsWith("2") == true
        
        if (isEnhanced) {
            sum = calculatePid(id)
        }
        
        for (b in data) {
            sum += (b.toInt() and 0xFF)
            if (sum > 0xFF) sum = (sum and 0xFF) + 1
        }
        
        return (sum xor 0xFF) and 0xFF
    }

    fun sendHeaderOnly(id: Int) {
        val pid = calculatePid(id)
        viewModelScope.launch(Dispatchers.IO) {
            usbLinManager?.setDTR(true)
            delay(10)
            usbLinManager?.setDTR(false)
            delay(10)
            usbLinManager?.setDTR(true)
            delay(10)
            usbLinManager?.setRTS(true)
            delay(10)
            usbLinManager?.sendRaw(byteArrayOf(0x28.toByte(), 0x05.toByte(), 0x55.toByte(), pid.toByte()))
        }
    }

    private fun calculatePid(id: Int): Int {
        val idBits = id and 0x3F
        val p0 = ((idBits shr 0) xor (idBits shr 1) xor (idBits shr 2) xor (idBits shr 4)) and 1
        val p1 = (((idBits shr 1) xor (idBits shr 3) xor (idBits shr 4) xor (idBits shr 5)) and 1).inv() and 1
        return idBits or (p0 shl 6) or (p1 shl 7)
    }

    fun setupSlaveResponse(id: Int, data: ByteArray) {
        val hexId = String.format("%02X", id)
        val hexData = data.joinToString("") { String.format("%02X", it) }
        usbLinManager?.sendCommand("S $hexId $hexData")
    }

    fun clearMonitor() {
        linMessages.clear()
        messageIndexCounter = 0
    }

    override fun onCleared() {
        super.onCleared()
        disconnect()
    }
}
