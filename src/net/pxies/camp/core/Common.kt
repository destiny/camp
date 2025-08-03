package net.pxies.camp.core

// ANSI color codes for terminal output
object Colors {
    const val RESET = "\u001B[0m"
    const val RED = "\u001B[31m"
    const val GREEN = "\u001B[32m"
    const val YELLOW = "\u001B[33m"
    const val BLUE = "\u001B[34m"
    const val CYAN = "\u001B[36m"
    const val BOLD = "\u001B[1m"
}

enum class ApplicationMode {
    CLI,
    DAEMON
}

data class ApplicationConfig(
    val mode: ApplicationMode = ApplicationMode.DAEMON,
    val port: Int = 8080,
    val debug: Boolean = false
)

enum class DeviceType {
    TV,
    AUDIO,
}

interface Device {
    val type: DeviceType
    val name: String
}

fun clearScreen() {
    print("\u001B[2J\u001B[H")
}