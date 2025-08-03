package net.pxies.camp.core

import kotlinx.serialization.Serializable
import net.pxies.camp.device.BraviaDeviceController

@Serializable
data class DeviceCommand(
    val command: String,
    val params: Map<String, String> = emptyMap()
)

@Serializable
data class DeviceRequest(
    val targetHost: String,
    val authKey: String,
    val command: DeviceCommand
)

@Serializable
data class DeviceResponse(
    val success: Boolean,
    val message: String,
    val data: Map<String, String> = emptyMap()
)

sealed class ControlResult {
    data class Success(val message: String) : ControlResult()
    data class Error(val message: String) : ControlResult()
}

interface DeviceController {
    suspend fun connect(host: String, authKey: String): ControlResult
    suspend fun disconnect(): ControlResult
    suspend fun executeCommand(command: DeviceCommand): ControlResult
    suspend fun isConnected(): Boolean
    fun close()
}

class DeviceManager(private val debug: Boolean = false) {
    private val controllers = mutableMapOf<String, DeviceController>()
    
    fun createController(deviceType: String = "bravia"): DeviceController {
        return when (deviceType.lowercase()) {
            "bravia" -> BraviaDeviceController(debug)
            else -> throw IllegalArgumentException("Unsupported device type: $deviceType")
        }
    }
    
    fun addController(id: String, controller: DeviceController) {
        controllers[id] = controller
    }
    
    fun getController(id: String): DeviceController? {
        return controllers[id]
    }
    
    fun removeController(id: String) {
        controllers[id]?.close()
        controllers.remove(id)
    }
    
    fun closeAll() {
        controllers.values.forEach { it.close() }
        controllers.clear()
    }
}