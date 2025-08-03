package net.pxies.camp

enum class DeviceType {
    TV,
    AUDIO,
}

interface Device {
    val type: DeviceType
    val name: String
}

