package com.example.openlindroid

class LinProtocolEngine(
    private val logger: (String) -> Unit,
    private val onFrameChunkReady: (LinFrameChunk) -> Unit
) {
    /**
     * Represents a LIN Frame Chunk as requested.
     * [timestamp] (Long), [length] (Int), [data] (ByteArray)
     */
    data class LinFrameChunk(
        val timestamp: Long,
        val length: Int,
        val data: ByteArray, // Max LIN frame size (Sync + PID + 8 Data + CS) = 11 bytes
        val id: Int,
        val state: String
    )

    private var escapeState = 0
    private var linState = 0 // 0: IDLE, 1: WAIT_SYNC, 2: WAIT_PID, 3: DATA
    private var currentFrameTimestamp = 0L
    private var currentFrameBuffer = mutableListOf<Byte>()
    private var currentId = -1
    private var currentPid = -1
    private var expectedDataSize = -1 // -1 means unknown, use break/timeout

    fun processRawBytes(data: ByteArray) {
        data.forEach { byte ->
            val value = byte.toInt() and 0xFF
            
            when (escapeState) {
                0 -> { 
                    if (value == 0x7D) escapeState = 1 
                    else processDecodedByte(value)
                }
                1 -> { // Tag Handling (CP210x Event-Insertion)
                    when (value) {
                        0x00 -> { 
                            logger("LSR: Tag 0x00 (Escaped 0x7D)")
                            processDecodedByte(0x7D)
                            escapeState = 0 
                        }
                        0x01 -> { 
                            logger("LSR: Tag 0x01 (LSR + Data)")
                            escapeState = 2 
                        }
                        0x02 -> { 
                            logger("LSR: Tag 0x02 (LSR Only)")
                            escapeState = 3 
                        }
                        0x03 -> { 
                            logger("LSR: Tag 0x03 (Modem Status)")
                            escapeState = 4 
                        }
                        else -> { 
                            logger("LSR: Unknown Tag 0x${String.format("%02X", value)}")
                            escapeState = 0 
                        }
                    }
                }
                2 -> { 
                    logger("LSR Byte: 0x${String.format("%02X", value)}")
                    checkLsrForBreak(value)
                    escapeState = 5 
                }
                5 -> { 
                    logger("LSR Data Byte: 0x${String.format("%02X", value)}")
                    processDecodedByte(value)
                    escapeState = 0 
                }
                3 -> { 
                    logger("LSR Byte: 0x${String.format("%02X", value)}")
                    checkLsrForBreak(value)
                    escapeState = 0 
                }
                4 -> { 
                    logger("MSR Byte: 0x${String.format("%02X", value)}")
                    escapeState = 0 
                }
            }
        }
    }

    private fun checkLsrForBreak(lsr: Int) {
        // Bit 4 (0x10) = BREAK erkannt
        if ((lsr and 0x10) != 0) {
            processDecodedByte(256) // SIGNAL: BREAK
        }
    }

    private fun processDecodedByte(value: Int) {
        // Fallback: Treat 0x00 as a BREAK if we are IDLE, as many UARTs report the break as 0x00
        if (value == 256 || (value == 0x00 && linState == 0)) {
            if (linState != 0) finalizeFrame("OK")
            currentFrameTimestamp = System.currentTimeMillis()
            currentFrameBuffer.clear()
            currentFrameBuffer.add(0x00.toByte()) // Explicitly add the break byte
            linState = 1
            expectedDataSize = -1
        } else {
            when (linState) {
                1 -> { // Sync 0x55
                    if (value == 0x55) {
                        currentFrameBuffer.add(0x55.toByte())
                        linState = 2
                    } else if (value == 0x00) {
                        // Ignore extra zeros after a break
                    } else {
                        finalizeFrame("SF_E")
                        linState = 0
                    }
                }
                2 -> { // PID
                    currentPid = value
                    currentId = value and 0x3F
                    currentFrameBuffer.add(value.toByte())
                    
                    // Determine expected size (ideally from LDF, here as fallback)
                    expectedDataSize = getExpectedSize(currentId)
                    linState = 3
                }
                3 -> { // Data (Payload + Checksum)
                    currentFrameBuffer.add(value.toByte())
                    
                    // Check if we have received all expected bytes:
                    // Header (Break + Sync + PID) = 3 bytes
                    // Data = expectedDataSize
                    // Checksum = 1 byte
                    if (expectedDataSize != -1 && currentFrameBuffer.size >= (3 + expectedDataSize + 1)) {
                        finalizeFrame("OK")
                        linState = 0
                    }
                }
            }
        }
    }

    private fun getExpectedSize(id: Int): Int {
        // Default LIN size mapping if no LDF is available
        return when (id) {
            in 0x00..0x1F -> 2
            in 0x20..0x2F -> 4
            in 0x30..0x3B -> 8
            else -> -1 // Diagnostic or unknown
        }
    }

    private fun finalizeFrame(state: String) {
        if (linState == 0 || currentFrameBuffer.isEmpty()) return
        
        // Create the Chunk: Timestamp, Length, Data
        val chunk = LinFrameChunk(
            timestamp = currentFrameTimestamp,
            length = currentFrameBuffer.size,
            data = currentFrameBuffer.toByteArray(),
            id = currentId,
            state = if (state == "OK" && currentFrameBuffer.size <= 3) "N_A" else state
        )
        onFrameChunkReady(chunk)
    }
    
    fun forceTimeout() {
        if (linState == 3) {
            finalizeFrame("OK")
            linState = 0
        }
    }
}
