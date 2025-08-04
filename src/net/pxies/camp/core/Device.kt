package net.pxies.camp.core

import kotlinx.serialization.Serializable

/**
 * Core device interface for message-based device control
 */
interface Device {
    val id: String
    val name: String
    val type: DeviceType
    val host: String
    val tags: List<String>
    
    /**
     * Process a device message (fire-and-forget, non-blocking)
     * Commands are throttled internally to prevent device overwhelm
     */
    suspend fun process(message: DeviceMessage)
    
    /**
     * Connection management
     */
    suspend fun connect(): Boolean
    suspend fun disconnect()
    fun isConnected(): Boolean
    fun close()
}

/**
 * Message sent to device for processing
 */
@Serializable
data class DeviceMessage(
    val command: String,
    val params: Map<String, String> = emptyMap(),
    val timestamp: Long = System.currentTimeMillis()
)