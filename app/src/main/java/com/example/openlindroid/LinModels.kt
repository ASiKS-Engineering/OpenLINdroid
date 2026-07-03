package com.example.openlindroid

data class LinFrame(
    val name: String,
    val id: Int,
    val publisher: String,
    val size: Int,
    val signals: List<LinSignalMapping> = emptyList()
)

data class LinSignalMapping(
    val signalName: String,
    val offset: Int
)

data class LinSignal(
    val name: String,
    val size: Int,
    val defaultValue: Int,
    val publisher: String,
    val subscribers: List<String>
)

data class LdfData(
    val protocolVersion: String = "",
    val speed: Double = 19.2,
    val master: String = "",
    val slaves: List<String> = emptyList(),
    val signals: Map<String, LinSignal> = emptyMap(),
    val frames: Map<Int, LinFrame> = emptyMap()
)

data class LinMessage(
    val index: Int,
    val timestamp: Long,
    val id: Int,
    val pid: Int,
    val data: ByteArray,
    val checksum: Int,
    val checksumModel: String,
    val direction: MessageDirection,
    val frameName: String? = null,
    val state: String = "OK"
) {
    enum class MessageDirection {
        RECEIVED, SENT
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as LinMessage
        if (index != other.index) return false
        if (timestamp != other.timestamp) return false
        if (id != other.id) return false
        if (!data.contentEquals(other.data)) return false
        if (checksum != other.checksum) return false
        if (checksumModel != other.checksumModel) return false
        if (direction != other.direction) return false
        if (frameName != other.frameName) return false
        return state == other.state
    }

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + timestamp.hashCode()
        result = 31 * result + id
        result = 31 * result + data.contentHashCode()
        result = 31 * result + checksum
        result = 31 * result + checksumModel.hashCode()
        result = 31 * result + direction.hashCode()
        result = 31 * result + (frameName?.hashCode() ?: 0)
        result = 31 * result + state.hashCode()
        return result
    }
}
