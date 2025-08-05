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

data class UserInfo(
    val userId: String,
    val bearerToken: String,
    val ownedHubs: MutableSet<String> = mutableSetOf() // Hub IDs this user owns
)

// Simplified - no more complex pending request tracking
// Just use nonce for basic idempotency checking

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
    private val users = mutableMapOf<String, UserInfo>() // userId -> UserInfo
    private val bearerTokens = mutableMapOf<String, String>() // bearerToken -> userId
    private val processedNonces = mutableSetOf<String>() // For idempotency
    private var nonceCounter = 0L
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

        // Initialize default users for testing
        initializeDefaultUsers()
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
            // Removed discovery and health monitoring message types
            MessageType.ACK -> handleAcknowledgment(identity, message)
            else -> {
                debugLog("Unhandled message type: ${message.type}")
            }
        }
    }

    private suspend fun handleAuthMessage(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = message.nodeId
        
        debugLog("Authentication request from node: $nodeId")

        // Try new enhanced authentication format first
        val authPayloadJson = message.payload["auth"]
        if (authPayloadJson != null) {
            handleEnhancedAuth(identity, message, authPayloadJson)
            return
        }

        // Fallback to legacy authentication
        val publicKeyZ85 = message.payload["publicKey"]
        if (publicKeyZ85 == null) {
            sendLegacyAuthResponse(identity, false, "Missing public key")
            return
        }

        // Validate public key
        val publicKey = curveAuth!!.decodeZ85(publicKeyZ85)
        if (publicKey == null || !curveAuth!!.validatePublicKey(publicKey)) {
            sendLegacyAuthResponse(identity, false, "Invalid public key")
            return
        }

        // Create connected node entry (legacy format)
        val connectedNode = ConnectedNode(
            nodeId = nodeId,
            identity = identity,
            publicKeyZ85 = publicKeyZ85,
            lastSeen = getCurrentTimeMillis()
        )

        connectedNodes[nodeId] = connectedNode
        nodesByIdentity[identityStr] = nodeId

        debugLog("Node authenticated (legacy): $nodeId")
        sendLegacyAuthResponse(identity, true, "Authentication successful")
    }

    private suspend fun handleEnhancedAuth(identity: ByteArray, message: GatewayMessage, authPayloadJson: String) {
        val identityStr = identity.decodeToString()
        
        try {
            val authPayload = json.decodeFromString<HubAuthPayload>(authPayloadJson)
            
            debugLog("Enhanced authentication from node: ${authPayload.nodeId}")
            debugLog("  Version: ${authPayload.version}")
            debugLog("  Capabilities: ${authPayload.capabilities.joinToString(", ")}")
            debugLog("  Location: ${authPayload.location ?: "unknown"}")
            
            // Validate public key
            val publicKey = curveAuth!!.decodeZ85(authPayload.publicKeyZ85)
            if (publicKey == null || !curveAuth!!.validatePublicKey(publicKey)) {
                sendEnhancedAuthResponse(identity, message.sequenceId, false, "Invalid public key")
                return
            }

            // Validate node ID matches
            if (authPayload.nodeId != message.nodeId) {
                sendEnhancedAuthResponse(identity, message.sequenceId, false, "Node ID mismatch")
                return
            }

            // TODO: Validate certificate chain if provided
            if (authPayload.certificateChain.isNotEmpty()) {
                debugLog("Certificate chain validation not yet implemented")
            }

            // Create enhanced connected node entry
            val connectedNode = ConnectedNode(
                nodeId = authPayload.nodeId,
                identity = identity,
                publicKeyZ85 = authPayload.publicKeyZ85,
                lastSeen = getCurrentTimeMillis(),
                devices = mutableMapOf()
            ).copy(
                // Store additional metadata in a future enhancement
            )

            connectedNodes[authPayload.nodeId] = connectedNode
            nodesByIdentity[identityStr] = authPayload.nodeId

            debugLog("Enhanced node authenticated: ${authPayload.nodeId}")
            sendEnhancedAuthResponse(identity, message.sequenceId, true, "Authentication successful")
            
        } catch (e: Exception) {
            debugLog("Error parsing enhanced auth payload: ${e.message}")
            sendEnhancedAuthResponse(identity, message.sequenceId, false, "Invalid authentication payload")
        }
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

        debugLog("Device response from node: $nodeId, nonce: ${message.nonce}")
        
        // Check for duplicate processing (idempotency)
        val nonce = message.nonce
        if (nonce != null && processedNonces.contains(nonce)) {
            debugLog("Duplicate response with nonce $nonce, ignoring")
            return
        }
        
        // Parse the device response
        val responsePayloadJson = message.payload["response"]
        if (responsePayloadJson != null) {
            try {
                val deviceResponse = json.decodeFromString<DeviceResponsePayload>(responsePayloadJson)
                debugLog("Device response for ${deviceResponse.deviceId}: ${deviceResponse.message}")
                
                // Mark nonce as processed for idempotency
                if (nonce != null) {
                    processedNonces.add(nonce)
                }
                
                // TODO: In a real implementation, you might want to store this response
                // or send it to interested clients via WebSocket/SSE
                
            } catch (e: Exception) {
                debugLog("Error parsing device response: ${e.message}")
            }
        } else {
            debugLog("Device response missing payload")
        }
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



    private suspend fun handleAcknowledgment(identity: ByteArray, message: GatewayMessage) {
        val identityStr = identity.decodeToString()
        val nodeId = nodesByIdentity[identityStr]
        
        if (nodeId != null) {
            debugLog("Received ACK from node $nodeId for sequence: ${message.sequenceId}")
            // TODO: Process acknowledgment logic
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

    private suspend fun sendLegacyAuthResponse(identity: ByteArray, success: Boolean, reason: String) {
        sendAuthResponse(identity, success, reason)
    }

    private suspend fun sendEnhancedAuthResponse(identity: ByteArray, sequenceId: String?, success: Boolean, reason: String) {
        val authResponse = AuthResponsePayload(
            success = success,
            reason = reason,
            sessionToken = if (success) generateSessionToken() else null,
            gatewayPublicKey = if (success) keyManager!!.getNodePublicKeyZ85() else null,
            permissions = if (success) listOf("device-control", "status-reporting") else emptyList()
        )

        val response = GatewayMessage(
            type = MessageType.AUTH_RESP,
            nodeId = "gateway",
            timestamp = getCurrentTimeMillis(),
            sequenceId = sequenceId,
            payload = mapOf(
                "authResponse" to json.encodeToString(AuthResponsePayload.serializer(), authResponse)
            )
        )
        sendMessage(identity, response)
    }

    private fun generateSessionToken(): String {
        return "gw-${getCurrentTimeMillis()}-${(1000..9999).random()}"
    }

    suspend fun sendCommandToNode(nodeId: String, deviceId: String, command: DeviceCommand): Boolean {
        val node = connectedNodes[nodeId]
        if (node == null) {
            debugLog("Node not connected: $nodeId")
            return false
        }

        val nonce = generateNonce()
        val commandPayload = DeviceCommandPayload(deviceId, command.command, command.params)
        val message = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "gateway",
            timestamp = getCurrentTimeMillis(),
            nonce = nonce,
            payload = mapOf("command" to json.encodeToString(DeviceCommandPayload.serializer(), commandPayload))
        )

        if (sendMessage(node.identity, message)) {
            debugLog("Command sent with nonce: $nonce")
            return true
        } else {
            debugLog("Failed to send command")
            return false
        }
    }

    private fun generateNonce(): String {
        return "gw-${++nonceCounter}-${getCurrentTimeMillis()}"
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

    // User management methods
    fun addUser(userId: String, bearerToken: String): UserInfo {
        val userInfo = UserInfo(userId, bearerToken)
        users[userId] = userInfo
        bearerTokens[bearerToken] = userId
        debugLog("User added: $userId")
        return userInfo
    }

    fun getUserByBearerToken(bearerToken: String): UserInfo? {
        val userId = bearerTokens[bearerToken] ?: return null
        return users[userId]
    }

    fun assignHubToUser(userId: String, hubId: String): Boolean {
        val user = users[userId] ?: return false
        user.ownedHubs.add(hubId)
        debugLog("Hub $hubId assigned to user $userId")
        return true
    }

    fun checkUserHubOwnership(userId: String, hubId: String): Boolean {
        val user = users[userId] ?: return false
        return user.ownedHubs.contains(hubId)
    }

    fun getUserOwnedHubs(userId: String): Set<String> {
        val user = users[userId] ?: return emptySet()
        return user.ownedHubs.toSet()
    }

    fun findHubForDevice(deviceId: String): String? {
        // Search through all connected nodes to find which hub has this device
        return connectedNodes.entries.find { (_, node) ->
            node.devices.containsKey(deviceId)
        }?.key
    }

    private fun initializeDefaultUsers() {
        // Create a default admin user
        val adminUser = addUser("admin", "admin-bearer-token-12345")
        
        // Create a default regular user
        val regularUser = addUser("user1", "user1-bearer-token-67890")
        
        debugLog("Default users initialized")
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
        // Note: Keep users and permissions as they should persist across restarts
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
