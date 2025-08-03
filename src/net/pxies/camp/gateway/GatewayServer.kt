@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.gateway

import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import net.pxies.camp.core.*
import net.pxies.camp.hub.native.*
import net.pxies.camp.hub.protocol.*

data class ConnectedNode(
    val nodeId: String,
    val identity: ByteArray,
    val publicKeyZ85: String,
    val lastSeen: Long,
    val devices: MutableMap<String, NodeDeviceInfo> = mutableMapOf()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ConnectedNode) return false
        return nodeId == other.nodeId && identity.contentEquals(other.identity)
    }

    override fun hashCode(): Int {
        var result = nodeId.hashCode()
        result = 31 * result + identity.contentHashCode()
        return result
    }
}

data class NodeDeviceInfo(
    val deviceId: String,
    val deviceType: String,
    val host: String,
    val name: String? = null,
    val connected: Boolean = false,
    val lastSeen: Long = 0L
)

class GatewayServer(
    private val config: GatewayConfig,
    private val debug: Boolean = false
) {
    private var socket: ZMQSocket? = null
    private var curveAuth: CurveAuth? = null
    private var keyManager: KeyManager? = null
    private var isRunning = false
    
    private val connectedNodes = mutableMapOf<String, ConnectedNode>()
    private val nodesByIdentity = mutableMapOf<String, String>() // identity -> nodeId
    private val json = Json { ignoreUnknownKeys = true }
    
    private var serverJob: Job? = null
    private var heartbeatJob: Job? = null

    init {
        curveAuth = CurveAuth(debug)
        keyManager = KeyManager(config.keyStorePath, debug)
        
        // Ensure we have a server keypair
        if (!keyManager!!.hasNodeKeyPair()) {
            debugLog("Generating server keypair...")
            keyManager!!.generateNodeKeyPair("gateway-server")
        }
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[GATEWAY]${Colors.RESET} $message")
        }
    }

    fun start() {
        if (isRunning) {
            debugLog("Gateway server already running")
            return
        }

        try {
            // Create ZMQ ROUTER socket
            socket = ZMQSocket(ZMQSocketType.ROUTER, debug)
            
            // Get server keypair
            val serverKeyPair = keyManager!!.getNodeKeyPair()
                ?: throw RuntimeException("Failed to load server keypair")

            // Configure as CurveZMQ server
            if (!curveAuth!!.configureCurveServer(socket!!, serverKeyPair)) {
                throw RuntimeException("Failed to configure CurveZMQ server")
            }

            // Bind to ZMQ port
            val bindAddress = "tcp://*:${config.zmqPort}"
            if (!socket!!.bind(bindAddress)) {
                throw RuntimeException("Failed to bind to $bindAddress")
            }

            isRunning = true
            debugLog("Gateway server started on port ${config.zmqPort}")
            debugLog("Server public key: ${keyManager!!.getNodePublicKeyZ85()}")

            // Start background tasks
            startMessageLoop()
            startHeartbeatMonitor()

        } catch (e: Exception) {
            debugLog("Failed to start gateway server: ${e.message}")
            cleanup()
            throw e
        }
    }

    private fun startMessageLoop() {
        serverJob = CoroutineScope(Dispatchers.Default).launch {
            while (isRunning) {
                try {
                    if (socket!!.poll(1000)) {
                        processIncomingMessage()
                    }
                } catch (e: Exception) {
                    if (isRunning) {
                        debugLog("Error in message loop: ${e.message}")
                    }
                }
            }
        }
    }

    private fun startHeartbeatMonitor() {
        heartbeatJob = CoroutineScope(Dispatchers.Default).launch {
            while (isRunning) {
                try {
                    val currentTime = getCurrentTimeMillis()
                    val timeout = config.heartbeatTimeout

                    // Remove stale connections
                    val staleNodes = connectedNodes.values.filter { 
                        currentTime - it.lastSeen > timeout 
                    }
                    
                    staleNodes.forEach { node ->
                        debugLog("Removing stale node: ${node.nodeId}")
                        connectedNodes.remove(node.nodeId)
                        nodesByIdentity.remove(node.identity.decodeToString())
                    }

                    delay(30000) // Check every 30 seconds
                } catch (e: Exception) {
                    if (isRunning) {
                        debugLog("Error in heartbeat monitor: ${e.message}")
                    }
                }
            }
        }
    }

    private suspend fun processIncomingMessage() {
        // ROUTER socket receives [identity][message]
        val identityResult = socket!!.receive()
        if (identityResult !is ZMQResult.Success) {
            debugLog("Failed to receive identity frame")
            return
        }

        val messageResult = socket!!.receive()
        if (messageResult !is ZMQResult.Success) {
            debugLog("Failed to receive message frame")
            return
        }

        val identity = identityResult.data
        val messageData = messageResult.data
        val identityStr = identity.decodeToString()

        debugLog("Received message from identity: $identityStr")

        // Parse gateway message
        val message = parseMessage(messageData)
        if (message == null) {
            debugLog("Failed to parse message")
            return
        }

        handleMessage(identity, message)
    }

    private suspend fun handleMessage(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val currentTime = getCurrentTimeMillis()

        when (message.type) {
            MessageType.AUTH -> handleAuthMessage(identity, message)
            MessageType.HEARTBEAT -> handleHeartbeatMessage(identity, message, currentTime)
            MessageType.DEVICE_RESP -> handleDeviceResponse(identity, message)
            MessageType.STATUS -> handleStatusMessage(identity, message, currentTime)
            MessageType.DISCONNECT -> handleDisconnectMessage(identity, message)
            MessageType.NODE_REGISTER -> handleNodeRegister(identity, message, currentTime)
            MessageType.DEVICE_REGISTER -> handleDeviceRegister(identity, message)
            MessageType.DEVICE_UNREGISTER -> handleDeviceUnregister(identity, message)
            else -> {
                debugLog("Unhandled message type: ${message.type}")
            }
        }
    }

    private suspend fun handleAuthMessage(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = message.nodeId
        val publicKeyZ85 = message.payload["publicKey"]

        debugLog("Authentication request from node: $nodeId")

        if (publicKeyZ85 == null) {
            sendAuthResponse(identity, false, "Missing public key")
            return
        }

        // Validate public key
        val publicKey = curveAuth!!.decodeZ85(publicKeyZ85)
        if (publicKey == null || !curveAuth!!.validatePublicKey(publicKey)) {
            sendAuthResponse(identity, false, "Invalid public key")
            return
        }

        // Create connected node entry
        val connectedNode = ConnectedNode(
            nodeId = nodeId,
            identity = identity,
            publicKeyZ85 = publicKeyZ85,
            lastSeen = getCurrentTimeMillis()
        )

        connectedNodes[nodeId] = connectedNode
        nodesByIdentity[identityStr] = nodeId

        debugLog("Node authenticated: $nodeId")
        sendAuthResponse(identity, true, "Authentication successful")
    }

    private suspend fun handleHeartbeatMessage(identity: ByteArray, message: GatewayMessage, currentTime: Long) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId != null) {
            connectedNodes[nodeId]?.let { node ->
                connectedNodes[nodeId] = node.copy(lastSeen = currentTime)
            }
            
            // Send heartbeat response
            val response = GatewayMessage(
                type = MessageType.HEARTBEAT,
                nodeId = "gateway",
                timestamp = currentTime
            )
            sendMessage(identity, response)
        }
    }

    private suspend fun handleDeviceResponse(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]
        
        debugLog("Device response from node: $nodeId")
        // TODO: Forward response to waiting HTTP request
    }

    private suspend fun handleStatusMessage(identity: ByteArray, message: GatewayMessage, currentTime: Long) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId != null) {
            connectedNodes[nodeId]?.let { node ->
                connectedNodes[nodeId] = node.copy(lastSeen = currentTime)
            }
            debugLog("Status update from node: $nodeId")
        }
    }

    private suspend fun handleDisconnectMessage(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId != null) {
            debugLog("Node disconnecting: $nodeId")
            connectedNodes.remove(nodeId)
            nodesByIdentity.remove(identityStr)
        }
    }

    private suspend fun handleNodeRegister(identity: ByteArray, message: GatewayMessage, currentTime: Long) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId != null) {
            debugLog("Node registration from: $nodeId")
            
            // Update last seen time
            connectedNodes[nodeId]?.let { node ->
                connectedNodes[nodeId] = node.copy(lastSeen = currentTime)
            }
            
            // TODO: Process registration payload if needed
        }
    }

    private suspend fun handleDeviceRegister(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId == null) {
            debugLog("Device registration from unregistered node")
            return
        }

        val devicePayload = message.payload["device"]
        if (devicePayload == null) {
            debugLog("Device registration missing payload")
            return
        }

        try {
            val device = json.decodeFromString<DeviceRegistrationPayload>(devicePayload)
            val deviceInfo = NodeDeviceInfo(
                deviceId = device.deviceId,
                deviceType = device.deviceType,
                host = device.host,
                name = device.name,
                connected = true,
                lastSeen = getCurrentTimeMillis()
            )

            connectedNodes[nodeId]?.let { node ->
                node.devices[device.deviceId] = deviceInfo
                debugLog("Device registered: ${device.deviceId} on node $nodeId")
            }

        } catch (e: Exception) {
            debugLog("Failed to parse device registration: ${e.message}")
        }
    }

    private suspend fun handleDeviceUnregister(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]

        if (nodeId == null) {
            debugLog("Device unregistration from unregistered node")
            return
        }

        val deviceId = message.payload["deviceId"]
        if (deviceId == null) {
            debugLog("Device unregistration missing device ID")
            return
        }

        connectedNodes[nodeId]?.let { node ->
            node.devices.remove(deviceId)
            debugLog("Device unregistered: $deviceId from node $nodeId")
        }
    }

    private suspend fun sendAuthResponse(identity: ByteArray, success: Boolean, reason: String) {
        val response = GatewayMessage(
            type = MessageType.AUTH,
            nodeId = "gateway",
            timestamp = getCurrentTimeMillis(),
            payload = mapOf(
                "success" to success.toString(),
                "reason" to reason
            )
        )
        sendMessage(identity, response)
    }

    suspend fun sendCommandToNode(nodeId: String, deviceId: String, command: DeviceCommand): Boolean {
        val node = connectedNodes[nodeId]
        if (node == null) {
            debugLog("Node not connected: $nodeId")
            return false
        }

        val commandPayload = DeviceCommandPayload(deviceId, command.command, command.params)
        val message = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "gateway",
            timestamp = getCurrentTimeMillis(),
            payload = mapOf("command" to json.encodeToString(DeviceCommandPayload.serializer(), commandPayload))
        )

        return sendMessage(node.identity, message)
    }

    private suspend fun sendMessage(identity: ByteArray, message: GatewayMessage): Boolean {
        return try {
            val messageBytes = serializeMessage(message)
            
            // Send [identity][message] for ROUTER socket
            // First send the identity frame with SNDMORE flag
            if (socket!!.send(identity, ZMQ_SNDMORE)) {
                // Then send the message frame
                socket!!.send(messageBytes)
            } else {
                debugLog("Failed to send identity frame")
                false
            }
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

    fun getConnectedNodes(): List<ConnectedNode> {
        return connectedNodes.values.toList()
    }

    fun getNode(nodeId: String): ConnectedNode? {
        return connectedNodes[nodeId]
    }

    fun stop() {
        if (!isRunning) return
        
        isRunning = false
        debugLog("Stopping gateway server...")

        // Cancel background jobs
        serverJob?.cancel()
        heartbeatJob?.cancel()

        // Cleanup
        cleanup()
        debugLog("Gateway server stopped")
    }

    private fun cleanup() {
        socket?.let {
            it.cleanup()
        }
        socket = null
        
        connectedNodes.clear()
        nodesByIdentity.clear()
    }

    private fun getCurrentTimeMillis(): Long {
        return memScoped {
            val timespec = alloc<platform.posix.timespec>()
            platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
        }
    }
}

// ZMQ constants
private const val ZMQ_SNDMORE = 2