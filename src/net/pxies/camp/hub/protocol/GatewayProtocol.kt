@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.protocol

import kotlinx.cinterop.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.*
import net.pxies.camp.core.*
import net.pxies.camp.hub.native.*
import platform.posix.usleep

@Serializable
enum class MessageType(val value: Byte) {
    AUTH(0x01),
    AUTH_RESP(0x02),
    HEARTBEAT(0x03),
    HEARTBEAT_RESP(0x04),
    DEVICE_CMD(0x05),
    DEVICE_RESP(0x06),
    STATUS(0x07),
    STATUS_RESP(0x08),
    ERROR(0x09),
    DISCONNECT(0x0A),
    NODE_REGISTER(0x0B),
    NODE_REGISTER_RESP(0x0C),
    DEVICE_REGISTER(0x0D),
    DEVICE_REGISTER_RESP(0x0E),
    DEVICE_UNREGISTER(0x0F),
    DEVICE_UNREGISTER_RESP(0x10),
    ACK(0x15)
}

@Serializable
data class GatewayMessage(
    val type: MessageType,
    val nodeId: String,
    val timestamp: Long,
    val nonce: String? = null,
    val payload: Map<String, String> = emptyMap()
)

@Serializable
data class DeviceCommandPayload(
    val deviceId: String,
    val command: String,
    val params: Map<String, String> = emptyMap()
)

@Serializable
data class DeviceResponsePayload(
    val deviceId: String,
    val success: Boolean,
    val message: String,
    val data: Map<String, String> = emptyMap()
)

@Serializable
data class NodeRegistrationPayload(
    val nodeId: String,
    val capabilities: List<String> = emptyList(),
    val metadata: Map<String, String> = emptyMap()
)

@Serializable
data class DeviceRegistrationPayload(
    val deviceId: String,
    val deviceType: String,
    val host: String,
    val name: String? = null,
    val capabilities: List<String> = emptyList(),
    val metadata: Map<String, String> = emptyMap(),
    val healthCheckInterval: Long = 30000 // milliseconds
)

@Serializable
data class HubAuthPayload(
    val nodeId: String,
    val publicKeyZ85: String,
    val version: String,
    val capabilities: List<String> = emptyList(),
    val location: String? = null,
    val certificateChain: List<String> = emptyList()
)

@Serializable
data class AuthResponsePayload(
    val success: Boolean,
    val reason: String,
    val sessionToken: String? = null,
    val gatewayPublicKey: String? = null,
    val permissions: List<String> = emptyList()
)



sealed class ConnectionState {
    object Disconnected : ConnectionState()
    object Connecting : ConnectionState()
    object Authenticating : ConnectionState()
    object Connected : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}

class GatewayProtocol(
    private val nodeId: String,
    private val keyManager: KeyManager,
    private val debug: Boolean = false
) {
    private var socket: ZMQSocket? = null
    private var curveAuth: CurveAuth? = null
    private var connectionState: ConnectionState = ConnectionState.Disconnected
    private var heartbeatJob: Job? = null
    private var receiveJob: Job? = null
    private var reconnectJob: Job? = null
    private var currentGatewayAddress: String? = null
    private var shouldAutoReconnect = false
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 10
    private var nonceCounter = 0L

    private val messageHandlers = mutableMapOf<MessageType, suspend (GatewayMessage) -> Unit>()
    private val processedNonces = mutableSetOf<String>() // For idempotency
    private val json = Json { ignoreUnknownKeys = true }

    init {
        curveAuth = CurveAuth(debug)
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[GATEWAY]${Colors.RESET} $message")
        }
    }

    fun onMessage(type: MessageType, handler: suspend (GatewayMessage) -> Unit) {
        messageHandlers[type] = handler
    }

    suspend fun connect(gatewayAddress: String): Boolean {
        if (connectionState != ConnectionState.Disconnected) {
            debugLog("Already connected or connecting")
            return false
        }

        connectionState = ConnectionState.Connecting
        currentGatewayAddress = gatewayAddress

        try {
            // Get trusted gateway info
            val trustedGateway = keyManager.getTrustedGateway(gatewayAddress)
            if (trustedGateway == null) {
                connectionState = ConnectionState.Error("Gateway not trusted: $gatewayAddress")
                debugLog("Gateway not in trusted list: $gatewayAddress")
                return false
            }

            // Get node keypair
            val nodeKeyPair = keyManager.getNodeKeyPair()
            if (nodeKeyPair == null) {
                connectionState = ConnectionState.Error("No node keypair available")
                debugLog("No node keypair found. Run 'keygen' first.")
                return false
            }

            // Decode gateway public key
            val gatewayPublicKey = curveAuth!!.decodeZ85(trustedGateway.publicKeyZ85)
            if (gatewayPublicKey == null) {
                connectionState = ConnectionState.Error("Invalid gateway public key")
                debugLog("Failed to decode gateway public key")
                return false
            }

            // Create and configure socket
            socket = ZMQSocket(ZMQSocketType.DEALER, debug)

            // Configure CurveZMQ client authentication
            if (!curveAuth!!.configureCurveClient(socket!!, gatewayPublicKey, nodeKeyPair)) {
                connectionState = ConnectionState.Error("Failed to configure CurveZMQ")
                debugLog("Failed to configure CurveZMQ authentication")
                cleanup()
                return false
            }

            // Set socket identity (node ID)
            if (!socket!!.setSocketOption(ZMQ_IDENTITY, nodeId)) {
                connectionState = ConnectionState.Error("Failed to set socket identity")
                debugLog("Failed to set socket identity")
                cleanup()
                return false
            }

            // Connect to gateway
            if (!socket!!.connect(gatewayAddress)) {
                connectionState = ConnectionState.Error("Failed to connect to gateway")
                debugLog("Failed to connect to gateway: $gatewayAddress")
                cleanup()
                return false
            }

            // Send authentication message
            connectionState = ConnectionState.Authenticating
            if (!sendAuthMessage()) {
                connectionState = ConnectionState.Error("Authentication failed")
                debugLog("Failed to authenticate with gateway")
                cleanup()
                return false
            }

            // Wait for authentication response
            if (!waitForAuthResponse()) {
                connectionState = ConnectionState.Error("Authentication timeout")
                debugLog("Authentication timed out")
                cleanup()
                return false
            }

            connectionState = ConnectionState.Connected
            shouldAutoReconnect = true
            reconnectAttempts = 0
            debugLog("Successfully connected to gateway: $gatewayAddress")

            // Start background tasks
            startHeartbeat()
            startReceiveLoop()
            startReconnectMonitor()

            return true

        } catch (e: Exception) {
            connectionState = ConnectionState.Error("Connection failed: ${e.message}")
            debugLog("Connection failed: ${e.message}")
            cleanup()
            return false
        }
    }

    private suspend fun sendAuthMessage(): Boolean {
        val nodePublicKey = keyManager.getNodePublicKeyZ85() ?: return false
        
        // Create enhanced authentication payload
        val authPayload = HubAuthPayload(
            nodeId = nodeId,
            publicKeyZ85 = nodePublicKey,
            version = "1.1.0",
            capabilities = listOf("device-control", "bravia-tv", "status-monitoring", "discovery"),
            location = nodeId.substringBefore("-"), // Extract location from node ID
            certificateChain = emptyList() // TODO: Implement certificate chain
        )

        val authMessage = GatewayMessage(
            type = MessageType.AUTH,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            nonce = generateNonce(),
            payload = mapOf(
                "auth" to json.encodeToString(HubAuthPayload.serializer(), authPayload)
            )
        )

        return sendMessage(authMessage)
    }

    private suspend fun waitForAuthResponse(): Boolean {
        val timeout = 10000 // 10 seconds
        val startTime = getCurrentTimeMillis()

        while (getCurrentTimeMillis() - startTime < timeout) {
            if (socket!!.poll(1000)) {
                when (val result = socket!!.receive()) {
                    is ZMQResult.Success -> {
                        val message = parseMessage(result.data)
                        if (message?.type == MessageType.AUTH_RESP || message?.type == MessageType.AUTH) {
                            return handleAuthResponse(message)
                        }
                    }
                    is ZMQResult.Error -> {
                        debugLog("Error receiving auth response: ${result.message}")
                        return false
                    }
                }
            }
        }

        return false
    }

    private fun handleAuthResponse(message: GatewayMessage): Boolean {
        try {
            // Try new format first
            val authResponseJson = message.payload["authResponse"]
            if (authResponseJson != null) {
                val authResponse = json.decodeFromString<AuthResponsePayload>(authResponseJson)
                if (authResponse.success) {
                    debugLog("Authentication successful: ${authResponse.reason}")
                    // Store session token if provided
                    authResponse.sessionToken?.let { token ->
                        debugLog("Received session token")
                    }
                    return true
                } else {
                    debugLog("Authentication rejected: ${authResponse.reason}")
                    return false
                }
            }
            
            // Fallback to legacy format
            val success = message.payload["success"]?.toBoolean() ?: false
            if (success) {
                debugLog("Authentication successful (legacy format)")
                return true
            } else {
                debugLog("Authentication rejected: ${message.payload["reason"]}")
                return false
            }
        } catch (e: Exception) {
            debugLog("Error parsing auth response: ${e.message}")
            return false
        }
    }

    private fun generateNonce(): String {
        return "${nodeId}-${++nonceCounter}-${getCurrentTimeMillis()}"
    }

    suspend fun disconnect() {
        shouldAutoReconnect = false

        if (connectionState == ConnectionState.Connected) {
            // Send disconnect message
            val disconnectMessage = GatewayMessage(
                type = MessageType.DISCONNECT,
                nodeId = nodeId,
                timestamp = getCurrentTimeMillis()
            )
            sendMessage(disconnectMessage)
        }

        cleanup()
        connectionState = ConnectionState.Disconnected
        debugLog("Disconnected from gateway")
    }

    suspend fun sendDeviceResponse(deviceId: String, success: Boolean, message: String, data: Map<String, String> = emptyMap()) {
        if (connectionState != ConnectionState.Connected) {
            debugLog("Cannot send device response: not connected")
            return
        }

        val response = DeviceResponsePayload(deviceId, success, message, data)
        val gatewayMessage = GatewayMessage(
            type = MessageType.DEVICE_RESP,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            payload = mapOf("response" to json.encodeToString(DeviceResponsePayload.serializer(), response))
        )

        sendMessage(gatewayMessage)
    }

    suspend fun sendStatus(status: Map<String, String>) {
        if (connectionState != ConnectionState.Connected) {
            debugLog("Cannot send status: not connected")
            return
        }

        val statusMessage = GatewayMessage(
            type = MessageType.STATUS,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            payload = status
        )

        sendMessage(statusMessage)
    }

    suspend fun registerNode(capabilities: List<String> = emptyList(), metadata: Map<String, String> = emptyMap()) {
        if (connectionState != ConnectionState.Connected) {
            debugLog("Cannot register node: not connected")
            return
        }

        val registration = NodeRegistrationPayload(nodeId, capabilities, metadata)
        val message = GatewayMessage(
            type = MessageType.NODE_REGISTER,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            payload = mapOf("registration" to json.encodeToString(NodeRegistrationPayload.serializer(), registration))
        )

        sendMessage(message)
        debugLog("Node registration sent")
    }

    suspend fun registerDevice(deviceId: String, deviceType: String, host: String, name: String? = null) {
        if (connectionState != ConnectionState.Connected) {
            debugLog("Cannot register device: not connected")
            return
        }

        val registration = DeviceRegistrationPayload(deviceId, deviceType, host, name)
        val message = GatewayMessage(
            type = MessageType.DEVICE_REGISTER,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            payload = mapOf("device" to json.encodeToString(DeviceRegistrationPayload.serializer(), registration))
        )

        sendMessage(message)
        debugLog("Device registration sent: $deviceId")
    }

    suspend fun unregisterDevice(deviceId: String) {
        if (connectionState != ConnectionState.Connected) {
            debugLog("Cannot unregister device: not connected")
            return
        }

        val message = GatewayMessage(
            type = MessageType.DEVICE_UNREGISTER,
            nodeId = nodeId,
            timestamp = getCurrentTimeMillis(),
            payload = mapOf("deviceId" to deviceId)
        )

        sendMessage(message)
        debugLog("Device unregistration sent: $deviceId")
    }











    private suspend fun sendMessage(message: GatewayMessage): Boolean {
        return try {
            val messageBytes = serializeMessage(message)
            socket?.send(messageBytes) ?: false
        } catch (e: Exception) {
            debugLog("Failed to send message: ${e.message}")
            false
        }
    }

    private fun serializeMessage(message: GatewayMessage): ByteArray {
        val jsonString = json.encodeToString(GatewayMessage.serializer(), message)
        val jsonBytes = jsonString.encodeToByteArray()

        // Create binary message: [4 bytes: length][1 byte: type][N bytes: JSON payload]
        val result = ByteArray(5 + jsonBytes.size)

        // Length (big-endian)
        val length = jsonBytes.size
        result[0] = ((length shr 24) and 0xFF).toByte()
        result[1] = ((length shr 16) and 0xFF).toByte()
        result[2] = ((length shr 8) and 0xFF).toByte()
        result[3] = (length and 0xFF).toByte()

        // Message type
        result[4] = message.type.value

        // JSON payload
        jsonBytes.copyInto(result, 5)

        return result
    }

    private fun parseMessage(data: ByteArray): GatewayMessage? {
        if (data.size < 5) {
            debugLog("Invalid message: too short")
            return null
        }

        try {
            // Parse length
            val length = ((data[0].toInt() and 0xFF) shl 24) or
                        ((data[1].toInt() and 0xFF) shl 16) or
                        ((data[2].toInt() and 0xFF) shl 8) or
                        (data[3].toInt() and 0xFF)

            // Verify message size
            if (data.size != length + 5) {
                debugLog("Invalid message: length mismatch")
                return null
            }

            // Parse JSON payload
            val jsonPayload = data.sliceArray(5 until data.size).decodeToString()
            return json.decodeFromString(GatewayMessage.serializer(), jsonPayload)

        } catch (e: Exception) {
            debugLog("Failed to parse message: ${e.message}")
            return null
        }
    }

    private fun startHeartbeat() {
        heartbeatJob = CoroutineScope(Dispatchers.Default).launch {
            while (connectionState == ConnectionState.Connected) {
                try {
                    val heartbeat = GatewayMessage(
                        type = MessageType.HEARTBEAT,
                        nodeId = nodeId,
                        timestamp = getCurrentTimeMillis()
                    )

                    if (!sendMessage(heartbeat)) {
                        debugLog("Failed to send heartbeat")
                        break
                    }

                    delay(30000) // 30 seconds
                } catch (e: Exception) {
                    debugLog("Heartbeat error: ${e.message}")
                    break
                }
            }
        }
    }

    private fun startReceiveLoop() {
        receiveJob = CoroutineScope(Dispatchers.Default).launch {
            while (connectionState == ConnectionState.Connected) {
                try {
                    if (socket!!.poll(1000)) {
                        when (val result = socket!!.receive()) {
                            is ZMQResult.Success -> {
                                val message = parseMessage(result.data)
                                if (message != null) {
                                    handleMessage(message)
                                }
                            }
                            is ZMQResult.Error -> {
                                debugLog("Receive error: ${result.message}")
                                handleConnectionError("Receive error: ${result.message}")
                                break
                            }
                        }
                    }
                } catch (e: Exception) {
                    debugLog("Receive loop error: ${e.message}")
                    handleConnectionError("Receive loop error: ${e.message}")
                    break
                }
            }
        }
    }

    private fun startReconnectMonitor() {
        reconnectJob = CoroutineScope(Dispatchers.Default).launch {
            while (shouldAutoReconnect) {
                delay(5000) // Check every 5 seconds

                if (connectionState != ConnectionState.Connected && shouldAutoReconnect) {
                    if (reconnectAttempts < maxReconnectAttempts) {
                        attemptReconnect()
                    } else {
                        debugLog("Max reconnection attempts reached, stopping auto-reconnect")
                        shouldAutoReconnect = false
                        connectionState = ConnectionState.Error("Max reconnection attempts exceeded")
                    }
                }
            }
        }
    }

    private suspend fun attemptReconnect() {
        val address = currentGatewayAddress ?: return

        reconnectAttempts++
        debugLog("Attempting reconnection ($reconnectAttempts/$maxReconnectAttempts) to $address")

        connectionState = ConnectionState.Connecting

        // Clean up current connection
        socket?.let {
            try {
                it.disconnect(address)
                it.cleanup()
            } catch (e: Exception) {
                debugLog("Error cleaning up socket during reconnect: ${e.message}")
            }
        }
        socket = null

        // Attempt to reconnect using the same logic as initial connect
        try {
            val trustedGateway = keyManager.getTrustedGateway(address)
            if (trustedGateway == null) {
                connectionState = ConnectionState.Error("Gateway not trusted: $address")
                return
            }

            val nodeKeyPair = keyManager.getNodeKeyPair()
            if (nodeKeyPair == null) {
                connectionState = ConnectionState.Error("No node keypair available")
                return
            }

            val gatewayPublicKey = curveAuth!!.decodeZ85(trustedGateway.publicKeyZ85)
            if (gatewayPublicKey == null) {
                connectionState = ConnectionState.Error("Invalid gateway public key")
                return
            }

            // Create and configure new socket
            socket = ZMQSocket(ZMQSocketType.DEALER, debug)

            if (!curveAuth!!.configureCurveClient(socket!!, gatewayPublicKey, nodeKeyPair)) {
                connectionState = ConnectionState.Error("Failed to configure CurveZMQ")
                return
            }

            if (!socket!!.setSocketOption(ZMQ_IDENTITY, nodeId)) {
                connectionState = ConnectionState.Error("Failed to set socket identity")
                return
            }

            if (!socket!!.connect(address)) {
                connectionState = ConnectionState.Error("Failed to connect to gateway")
                return
            }

            // Send authentication message
            connectionState = ConnectionState.Authenticating
            if (!sendAuthMessage()) {
                connectionState = ConnectionState.Error("Authentication failed")
                return
            }

            // Wait for authentication response
            if (!waitForAuthResponse()) {
                connectionState = ConnectionState.Error("Authentication timeout")
                return
            }

            // Successfully reconnected
            connectionState = ConnectionState.Connected
            reconnectAttempts = 0
            debugLog("Successfully reconnected to gateway: $address")

            // Restart background tasks
            startHeartbeat()
            startReceiveLoop()

        } catch (e: Exception) {
            connectionState = ConnectionState.Error("Reconnection failed: ${e.message}")
            debugLog("Reconnection failed: ${e.message}")
        }
    }

    private fun handleConnectionError(error: String) {
        debugLog("Connection error detected: $error")
        connectionState = ConnectionState.Error(error)

        // Stop current tasks
        heartbeatJob?.cancel()
        receiveJob?.cancel()

        // Trigger reconnection if enabled
        if (shouldAutoReconnect) {
            debugLog("Will attempt reconnection in 5 seconds")
        }
    }

    private suspend fun handleMessage(message: GatewayMessage) {
        debugLog("Received ${message.type.name} message from gateway")

        val handler = messageHandlers[message.type]
        if (handler != null) {
            try {
                handler(message)
            } catch (e: Exception) {
                debugLog("Error handling ${message.type.name} message: ${e.message}")
            }
        } else {
            debugLog("No handler for ${message.type.name} message")
        }
    }

    fun getConnectionState(): ConnectionState = connectionState

    fun isConnected(): Boolean = connectionState == ConnectionState.Connected

    private fun cleanup() {
        shouldAutoReconnect = false

        heartbeatJob?.cancel()
        receiveJob?.cancel()
        reconnectJob?.cancel()

        socket?.let {
            currentGatewayAddress?.let { addr ->
                try {
                    it.disconnect(addr)
                } catch (e: Exception) {
                    debugLog("Error disconnecting socket: ${e.message}")
                }
            }
            it.cleanup()
        }
        socket = null
    }

    private fun getCurrentTimeMillis(): Long {
        return memScoped {
            val timespec = alloc<platform.posix.timespec>()
            platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
        }
    }
}
