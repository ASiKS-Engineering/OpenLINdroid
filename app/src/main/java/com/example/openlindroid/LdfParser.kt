package com.example.openlindroid

class LdfParser {
    fun parse(content: String): LdfData {
        var protocolVersion = ""
        var speed = 19.2
        var master = ""
        val slaves = mutableListOf<String>()
        val signals = mutableMapOf<String, LinSignal>()
        val frames = mutableMapOf<Int, LinFrame>()

        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") }

        var currentSection = ""
        var currentFrame: LinFrame? = null
        
        for (line in lines) {
            if (line.startsWith("Protocol_version")) {
                val parts = line.split("\"")
                if (parts.size >= 2) protocolVersion = parts[1]
                continue
            }
            if (line.startsWith("LIN_speed")) {
                val parts = line.split(" ")
                if (parts.size >= 2) speed = parts[1].replace(";", "").toDoubleOrNull() ?: 19.2
                continue
            }
            
            if (line.endsWith("{")) {
                val sectionName = line.split("{")[0].trim()
                if (currentSection == "Frames" && sectionName.contains(":")) {
                    // This is a frame definition start
                    val parts = sectionName.split(":")
                    val name = parts[0].trim()
                    val headerParts = parts[1].split(",").map { it.trim() }
                    if (headerParts.size >= 3) {
                        val id = headerParts[0].let { if (it.startsWith("0x")) it.substring(2).toInt(16) else it.toInt() }
                        val publisher = headerParts[1]
                        val size = headerParts[2].toInt()
                        currentFrame = LinFrame(name, id, publisher, size, mutableListOf())
                        frames[id] = currentFrame
                    }
                } else {
                    currentSection = sectionName
                }
                continue
            }
            
            if (line == "}") {
                if (currentFrame != null) {
                    currentFrame = null
                } else {
                    currentSection = ""
                }
                continue
            }

            when (currentSection) {
                "Nodes" -> {
                    if (line.startsWith("Master:")) {
                        master = line.split(":")[1].split(",")[0].trim()
                    } else if (line.startsWith("Slaves:")) {
                        slaves.addAll(line.split(":")[1].split(",").map { it.replace(";", "").trim() })
                    }
                }
                "Signals" -> {
                    val parts = line.split(":")
                    if (parts.size == 2) {
                        val name = parts[0].trim()
                        val data = parts[1].replace(";", "").split(",")
                        if (data.size >= 3) {
                            val size = data[0].trim().toIntOrNull() ?: 0
                            val defaultValue = data[1].trim().toIntOrNull() ?: 0
                            val publisher = data[2].trim()
                            val subscribers = data.drop(3).map { it.trim() }
                            signals[name] = LinSignal(name, size, defaultValue, publisher, subscribers)
                        }
                    }
                }
                "Frames" -> {
                    if (currentFrame != null) {
                        // We are inside a frame block, parsing signal mappings
                        val parts = line.replace(";", "").split(",")
                        if (parts.size >= 2) {
                            val sigName = parts[0].trim()
                            val offset = parts[1].trim().toIntOrNull() ?: 0
                            (currentFrame.signals as MutableList).add(LinSignalMapping(sigName, offset))
                        }
                    }
                }
            }
        }

        return LdfData(protocolVersion, speed, master, slaves, signals, frames)
    }
}
