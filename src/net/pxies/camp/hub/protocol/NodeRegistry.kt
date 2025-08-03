@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.protocol

import kotlinx.cinterop.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import net.pxies.camp.core.*
import net.pxies.camp.device.BraviaDeviceController

@Serializable
data class DeviceInfo(
    val id: String,
    val type: String,
    val host: String,
    val name: String? = null,
    val connected: Boolean = false,
    val lastSeen: Long = 0L,
    val metadata: Map<String, String> = emptyMap()
)

sealed class DeviceOperationResult {
    data class Success(val message: String, val data: Map<String, String> = emptyMap()) : DeviceOperationResult()
    data class Error(val message: String) : DeviceOperationResult()
}

class NodeRegistry(
    private val nodeId: String,
    private val deviceManager: DeviceManager,
    private val debug: Boolean = false,
    private var gatewayProtocol: GatewayProtocol? = null
) {
    private val devices = mutableMapOf<String, DeviceInfo>()
    private val controllers = mutableMapOf<String, DeviceController>()
    private val mutex = Mutex()

    fun setGatewayProtocol(gateway: GatewayProtocol) {
        this.gatewayProtocol = gateway
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[REGISTRY]${Colors.RESET} $message")
        }
    }

    suspend fun addDevice(
        deviceId: String,
        deviceType: String,
        host: String,
        authKey: String,
        name: String? = null,
        metadata: Map<String, String> = emptyMap()
    ): DeviceOperationResult {
        return mutex.withLock {
            try {
                // Check if device already exists
                if (devices.containsKey(deviceId)) {
                    return DeviceOperationResult.Error("Device already exists: $deviceId")
                }

                // Create device controller
                val controller = deviceManager.createController(deviceType)
                
                // Attempt to connect to device
                val connectResult = controller.connect(host, authKey)
                val connected = when (connectResult) {
                    is ControlResult.Success -> {
                        controllers[deviceId] = controller
                        debugLog("Successfully connected to device: $deviceId")
                        true
                    }
                    is ControlResult.Error -> {
                        debugLog("Failed to connect to device $deviceId: ${connectResult.message}")
                        false
                    }
                }

                // Add device to registry
                val deviceInfo = DeviceInfo(
                    id = deviceId,
                    type = deviceType,
                    host = host,
                    name = name,
                    connected = connected,
                    lastSeen = getCurrentTimeMillis(),
                    metadata = metadata
                )

                devices[deviceId] = deviceInfo
                debugLog("Added device to registry: $deviceId (${deviceInfo.type})")

                // Register device with gateway if connected
                gatewayProtocol?.let { gateway ->
                    try {
                        gateway.registerDevice(deviceId, deviceType, host, name)
                        debugLog("Registered device with gateway: $deviceId")
                    } catch (e: Exception) {
                        debugLog("Failed to register device with gateway: ${e.message}")
                    }
                }

                DeviceOperationResult.Success(
                    "Device added successfully",
                    mapOf(
                        "deviceId" to deviceId,
                        "connected" to connected.toString(),
                        "type" to deviceType
                    )
                )

            } catch (e: Exception) {
                debugLog("Error adding device $deviceId: ${e.message}")
                DeviceOperationResult.Error("Failed to add device: ${e.message}")
            }
        }
    }

    suspend fun removeDevice(deviceId: String): DeviceOperationResult {
        return mutex.withLock {
            val deviceInfo = devices[deviceId]
                ?: return DeviceOperationResult.Error("Device not found: $deviceId")

            // Disconnect and cleanup controller
            controllers[deviceId]?.let { controller ->
                try {
                    controller.disconnect()
                    controller.close()
                } catch (e: Exception) {
                    debugLog("Error disconnecting device $deviceId: ${e.message}")
                }
                controllers.remove(deviceId)
            }

            // Remove from registry
            devices.remove(deviceId)
            debugLog("Removed device from registry: $deviceId")

            // Unregister device from gateway if connected
            gatewayProtocol?.let { gateway ->
                try {
                    gateway.unregisterDevice(deviceId)
                    debugLog("Unregistered device from gateway: $deviceId")
                } catch (e: Exception) {
                    debugLog("Failed to unregister device from gateway: ${e.message}")
                }
            }

            DeviceOperationResult.Success(
                "Device removed successfully",
                mapOf("deviceId" to deviceId)
            )
        }
    }

    suspend fun executeDeviceCommand(
        deviceId: String,
        command: DeviceCommand
    ): DeviceOperationResult {
        return mutex.withLock {
            val deviceInfo = devices[deviceId]
                ?: return DeviceOperationResult.Error("Device not found: $deviceId")

            val controller = controllers[deviceId]
                ?: return DeviceOperationResult.Error("Device not connected: $deviceId")

            try {
                debugLog("Executing command '${command.command}' on device: $deviceId")
                
                val result = controller.executeCommand(command)
                
                // Update last seen timestamp
                devices[deviceId] = deviceInfo.copy(lastSeen = getCurrentTimeMillis())

                when (result) {
                    is ControlResult.Success -> {
                        debugLog("Command executed successfully on device: $deviceId")
                        DeviceOperationResult.Success(
                            result.message,
                            mapOf(
                                "deviceId" to deviceId,
                                "command" to command.command,
                                "timestamp" to getCurrentTimeMillis().toString()
                            )
                        )
                    }
                    is ControlResult.Error -> {
                        debugLog("Command failed on device $deviceId: ${result.message}")
                        DeviceOperationResult.Error(result.message)
                    }
                }

            } catch (e: Exception) {
                debugLog("Error executing command on device $deviceId: ${e.message}")
                DeviceOperationResult.Error("Command execution failed: ${e.message}")
            }
        }
    }

    suspend fun getDeviceInfo(deviceId: String): DeviceInfo? {
        return mutex.withLock {
            devices[deviceId]
        }
    }

    suspend fun listDevices(): List<DeviceInfo> {
        return mutex.withLock {
            devices.values.toList()
        }
    }

    suspend fun getConnectedDevices(): List<DeviceInfo> {
        return mutex.withLock {
            devices.values.filter { it.connected }.toList()
        }
    }

    suspend fun updateDeviceStatus(deviceId: String): DeviceOperationResult {
        return mutex.withLock {
            val deviceInfo = devices[deviceId]
                ?: return DeviceOperationResult.Error("Device not found: $deviceId")

            val controller = controllers[deviceId]

            val currentlyConnected = controller?.isConnected() ?: false
            val wasConnected = deviceInfo.connected

            // Update device status
            devices[deviceId] = deviceInfo.copy(
                connected = currentlyConnected,
                lastSeen = if (currentlyConnected) getCurrentTimeMillis() else deviceInfo.lastSeen
            )

            val statusChange = when {
                !wasConnected && currentlyConnected -> "connected"
                wasConnected && !currentlyConnected -> "disconnected"
                else -> "no change"
            }

            if (statusChange != "no change") {
                debugLog("Device $deviceId status changed: $statusChange")
            }

            DeviceOperationResult.Success(
                "Status updated",
                mapOf(
                    "deviceId" to deviceId,
                    "connected" to currentlyConnected.toString(),
                    "statusChange" to statusChange,
                    "lastSeen" to devices[deviceId]!!.lastSeen.toString()
                )
            )
        }
    }

    suspend fun reconnectDevice(deviceId: String, authKey: String): DeviceOperationResult {
        return mutex.withLock {
            val deviceInfo = devices[deviceId]
                ?: return DeviceOperationResult.Error("Device not found: $deviceId")

            val controller = controllers[deviceId]
                ?: return DeviceOperationResult.Error("No controller for device: $deviceId")

            try {
                // Disconnect first
                controller.disconnect()

                // Reconnect
                val connectResult = controller.connect(deviceInfo.host, authKey)
                val connected = when (connectResult) {
                    is ControlResult.Success -> {
                        debugLog("Successfully reconnected to device: $deviceId")
                        true
                    }
                    is ControlResult.Error -> {
                        debugLog("Failed to reconnect to device $deviceId: ${connectResult.message}")
                        false
                    }
                }

                // Update device status
                devices[deviceId] = deviceInfo.copy(
                    connected = connected,
                    lastSeen = if (connected) getCurrentTimeMillis() else deviceInfo.lastSeen
                )

                if (connected) {
                    DeviceOperationResult.Success(
                        "Device reconnected successfully",
                        mapOf("deviceId" to deviceId)
                    )
                } else {
                    DeviceOperationResult.Error("Failed to reconnect device: $deviceId")
                }

            } catch (e: Exception) {
                debugLog("Error reconnecting device $deviceId: ${e.message}")
                DeviceOperationResult.Error("Reconnection failed: ${e.message}")
            }
        }
    }

    suspend fun getNodeStatus(): Map<String, String> {
        return mutex.withLock {
            val totalDevices = devices.size
            val connectedDevices = devices.values.count { it.connected }
            val deviceTypes = devices.values.groupingBy { it.type }.eachCount()

            mapOf(
                "nodeId" to nodeId,
                "totalDevices" to totalDevices.toString(),
                "connectedDevices" to connectedDevices.toString(),
                "disconnectedDevices" to (totalDevices - connectedDevices).toString(),
                "deviceTypes" to deviceTypes.entries.joinToString(",") { "${it.key}:${it.value}" },
                "timestamp" to getCurrentTimeMillis().toString()
            )
        }
    }

    suspend fun cleanup() {
        mutex.withLock {
            debugLog("Cleaning up node registry")
            
            // Disconnect and cleanup all controllers
            controllers.values.forEach { controller ->
                try {
                    controller.disconnect()
                    controller.close()
                } catch (e: Exception) {
                    debugLog("Error during controller cleanup: ${e.message}")
                }
            }
            
            controllers.clear()
            devices.clear()
            debugLog("Node registry cleanup completed")
        }
    }

    private fun getCurrentTimeMillis(): Long {
        return kotlinx.cinterop.memScoped {
            val timespec = kotlinx.cinterop.alloc<platform.posix.timespec>()
            platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
        }
    }
}