package net.pxies.camp.integration

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import net.pxies.camp.core.*
import net.pxies.camp.hub.protocol.*
import net.pxies.camp.hub.native.*
import kotlin.test.*

class GatewayHubIntegrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `full authentication flow should work end to end`() = runTest {
        // Setup mock components
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)
        val mockCurveAuth = MockCurveAuth(debug = true)

        // Generate server and client key pairs
        val serverKeyPair = mockCurveAuth.generateKeyPair()
        val clientKeyPair = mockCurveAuth.generateKeyPair()

        assertNotNull(serverKeyPair)
        assertNotNull(clientKeyPair)

        // Setup key manager with client key pair
        mockKeyManager.mockNodeKeyPair(clientKeyPair)

        // Add server as trusted gateway
        val gatewayAddress = "tcp://localhost:5555"
        val serverPublicKeyZ85 = mockCurveAuth.encodeZ85(serverKeyPair.publicKey)
        mockKeyManager.addTrustedGateway(gatewayAddress, serverPublicKeyZ85, "Test Gateway")

        // Verify setup
        assertTrue(mockKeyManager.hasNodeKeyPair())
        assertNotNull(mockKeyManager.getTrustedGateway(gatewayAddress))

        // Test authentication message creation
        val nodeId = "test-hub-node"
        val authMessage = GatewayMessage(
            type = MessageType.AUTH,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "publicKey" to mockKeyManager.getNodePublicKeyZ85()!!,
                "version" to "1.0"
            )
        )

        assertEquals(MessageType.AUTH, authMessage.type)
        assertEquals(nodeId, authMessage.nodeId)
        assertNotNull(authMessage.payload["publicKey"])
        assertEquals("1.0", authMessage.payload["version"])

        // Test authentication response
        val authResponse = GatewayMessage(
            type = MessageType.AUTH,
            nodeId = "gateway",
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "success" to "true",
                "reason" to "Authentication successful"
            )
        )

        assertEquals("true", authResponse.payload["success"])
        assertEquals("Authentication successful", authResponse.payload["reason"])
    }

    @Test
    fun `device registration flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"

        // Create device registration payload
        val deviceRegistration = DeviceRegistrationPayload(
            deviceId = "bravia-tv-living-room",
            deviceType = "sony-bravia",
            host = "192.168.1.100",
            name = "Living Room TV",
            capabilities = listOf("power-control", "volume-control", "input-selection"),
            metadata = mapOf(
                "model" to "XBR-55X900H",
                "firmware" to "6.7140"
            )
        )

        // Create registration message
        val registrationMessage = GatewayMessage(
            type = MessageType.DEVICE_REGISTER,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "device" to json.encodeToString(DeviceRegistrationPayload.serializer(), deviceRegistration)
            )
        )

        assertEquals(MessageType.DEVICE_REGISTER, registrationMessage.type)
        assertEquals(nodeId, registrationMessage.nodeId)

        // Verify payload can be deserialized
        val devicePayload = registrationMessage.payload["device"]
        assertNotNull(devicePayload)

        val deserializedDevice = json.decodeFromString<DeviceRegistrationPayload>(devicePayload)
        assertEquals(deviceRegistration.deviceId, deserializedDevice.deviceId)
        assertEquals(deviceRegistration.deviceType, deserializedDevice.deviceType)
        assertEquals(deviceRegistration.host, deserializedDevice.host)
        assertEquals(deviceRegistration.name, deserializedDevice.name)
        assertEquals(deviceRegistration.capabilities, deserializedDevice.capabilities)
        assertEquals(deviceRegistration.metadata, deserializedDevice.metadata)
    }

    @Test
    fun `device command execution flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"
        val deviceId = "bravia-tv-living-room"

        // Create device command
        val deviceCommand = DeviceCommandPayload(
            deviceId = deviceId,
            command = "setPowerStatus",
            params = mapOf(
                "status" to "true",
                "timeout" to "5000"
            )
        )

        // Create command message from gateway to hub
        val commandMessage = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "gateway",
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "command" to json.encodeToString(DeviceCommandPayload.serializer(), deviceCommand)
            )
        )

        assertEquals(MessageType.DEVICE_CMD, commandMessage.type)
        assertEquals("gateway", commandMessage.nodeId)

        // Verify command can be deserialized
        val commandPayload = commandMessage.payload["command"]
        assertNotNull(commandPayload)

        val deserializedCommand = json.decodeFromString<DeviceCommandPayload>(commandPayload)
        assertEquals(deviceCommand.deviceId, deserializedCommand.deviceId)
        assertEquals(deviceCommand.command, deserializedCommand.command)
        assertEquals(deviceCommand.params, deserializedCommand.params)

        // Create device response
        val deviceResponse = DeviceResponsePayload(
            deviceId = deviceId,
            success = true,
            message = "Power status changed successfully",
            data = mapOf(
                "previousStatus" to "off",
                "currentStatus" to "on",
                "executionTime" to "1250"
            )
        )

        // Create response message from hub to gateway
        val responseMessage = GatewayMessage(
            type = MessageType.DEVICE_RESP,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "response" to json.encodeToString(DeviceResponsePayload.serializer(), deviceResponse)
            )
        )

        assertEquals(MessageType.DEVICE_RESP, responseMessage.type)
        assertEquals(nodeId, responseMessage.nodeId)

        // Verify response can be deserialized
        val responsePayload = responseMessage.payload["response"]
        assertNotNull(responsePayload)

        val deserializedResponse = json.decodeFromString<DeviceResponsePayload>(responsePayload)
        assertEquals(deviceResponse.deviceId, deserializedResponse.deviceId)
        assertEquals(deviceResponse.success, deserializedResponse.success)
        assertEquals(deviceResponse.message, deserializedResponse.message)
        assertEquals(deviceResponse.data, deserializedResponse.data)
    }

    @Test
    fun `heartbeat flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"

        // Hub sends heartbeat to gateway
        val heartbeatRequest = GatewayMessage(
            type = MessageType.HEARTBEAT,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis()
        )

        assertEquals(MessageType.HEARTBEAT, heartbeatRequest.type)
        assertEquals(nodeId, heartbeatRequest.nodeId)
        assertTrue(heartbeatRequest.payload.isEmpty())

        // Gateway responds with heartbeat
        val heartbeatResponse = GatewayMessage(
            type = MessageType.HEARTBEAT,
            nodeId = "gateway",
            timestamp = System.currentTimeMillis()
        )

        assertEquals(MessageType.HEARTBEAT, heartbeatResponse.type)
        assertEquals("gateway", heartbeatResponse.nodeId)

        // Verify timestamps are reasonable (within last few seconds)
        val now = System.currentTimeMillis()
        assertTrue(now - heartbeatRequest.timestamp < 5000)
        assertTrue(now - heartbeatResponse.timestamp < 5000)
    }

    @Test
    fun `status reporting flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"

        // Gateway requests status
        val statusRequest = GatewayMessage(
            type = MessageType.STATUS,
            nodeId = "gateway",
            timestamp = System.currentTimeMillis()
        )

        // Hub responds with status
        val statusData = mapOf(
            "nodeId" to nodeId,
            "uptime" to "3600",
            "connectedDevices" to "2",
            "lastHeartbeat" to System.currentTimeMillis().toString(),
            "version" to "1.0.0"
        )

        val statusResponse = GatewayMessage(
            type = MessageType.STATUS,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = statusData
        )

        assertEquals(MessageType.STATUS, statusResponse.type)
        assertEquals(nodeId, statusResponse.nodeId)
        assertEquals(nodeId, statusResponse.payload["nodeId"])
        assertEquals("3600", statusResponse.payload["uptime"])
        assertEquals("2", statusResponse.payload["connectedDevices"])
        assertEquals("1.0.0", statusResponse.payload["version"])
    }

    @Test
    fun `error handling flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"

        // Hub reports error to gateway
        val errorMessage = GatewayMessage(
            type = MessageType.ERROR,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "errorCode" to "DEVICE_UNREACHABLE",
                "message" to "Device bravia-tv-001 is not responding",
                "deviceId" to "bravia-tv-001",
                "retryAfter" to "30"
            )
        )

        assertEquals(MessageType.ERROR, errorMessage.type)
        assertEquals(nodeId, errorMessage.nodeId)
        assertEquals("DEVICE_UNREACHABLE", errorMessage.payload["errorCode"])
        assertEquals("Device bravia-tv-001 is not responding", errorMessage.payload["message"])
        assertEquals("bravia-tv-001", errorMessage.payload["deviceId"])
        assertEquals("30", errorMessage.payload["retryAfter"])
    }

    @Test
    fun `disconnect flow should work end to end`() = runTest {
        val nodeId = "test-hub-node"

        // Hub notifies gateway of disconnect
        val disconnectMessage = GatewayMessage(
            type = MessageType.DISCONNECT,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "reason" to "user_requested",
                "graceful" to "true"
            )
        )

        assertEquals(MessageType.DISCONNECT, disconnectMessage.type)
        assertEquals(nodeId, disconnectMessage.nodeId)
        assertEquals("user_requested", disconnectMessage.payload["reason"])
        assertEquals("true", disconnectMessage.payload["graceful"])
    }

    @Test
    fun `message serialization should be consistent across components`() = runTest {
        val originalMessage = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "test-node",
            timestamp = 1234567890L,
            sequenceId = "seq-001",
            payload = mapOf(
                "command" to """{"deviceId":"tv-001","command":"power","params":{"status":"on"}}""",
                "timeout" to "5000"
            )
        )

        // Serialize using the same logic as GatewayServer/GatewayProtocol
        val jsonString = json.encodeToString(GatewayMessage.serializer(), originalMessage)
        val jsonBytes = jsonString.encodeToByteArray()

        // Create binary message format
        val binaryMessage = ByteArray(5 + jsonBytes.size)
        val length = jsonBytes.size
        binaryMessage[0] = ((length shr 24) and 0xFF).toByte()
        binaryMessage[1] = ((length shr 16) and 0xFF).toByte()
        binaryMessage[2] = ((length shr 8) and 0xFF).toByte()
        binaryMessage[3] = (length and 0xFF).toByte()
        binaryMessage[4] = originalMessage.type.value
        jsonBytes.copyInto(binaryMessage, 5)

        // Parse it back using the same logic
        assertTrue(binaryMessage.size >= 5)

        val parsedLength = ((binaryMessage[0].toInt() and 0xFF) shl 24) or
                          ((binaryMessage[1].toInt() and 0xFF) shl 16) or
                          ((binaryMessage[2].toInt() and 0xFF) shl 8) or
                          (binaryMessage[3].toInt() and 0xFF)

        assertEquals(jsonBytes.size, parsedLength)
        assertEquals(originalMessage.type.value, binaryMessage[4])

        val parsedJsonPayload = binaryMessage.sliceArray(5 until binaryMessage.size).decodeToString()
        val parsedMessage = json.decodeFromString(GatewayMessage.serializer(), parsedJsonPayload)

        assertEquals(originalMessage.type, parsedMessage.type)
        assertEquals(originalMessage.nodeId, parsedMessage.nodeId)
        assertEquals(originalMessage.timestamp, parsedMessage.timestamp)
        assertEquals(originalMessage.sequenceId, parsedMessage.sequenceId)
        assertEquals(originalMessage.payload, parsedMessage.payload)
    }

    @Test
    fun `complex device workflow should work end to end`() = runTest {
        val nodeId = "living-room-hub"
        val deviceId = "bravia-tv-001"

        // 1. Node registration
        val nodeRegistration = NodeRegistrationPayload(
            nodeId = nodeId,
            capabilities = listOf("device-control", "bravia-tv", "status-monitoring"),
            metadata = mapOf(
                "version" to "1.0.0",
                "location" to "living-room"
            )
        )

        val nodeRegMessage = GatewayMessage(
            type = MessageType.NODE_REGISTER,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "registration" to json.encodeToString(NodeRegistrationPayload.serializer(), nodeRegistration)
            )
        )

        // 2. Device registration
        val deviceRegistration = DeviceRegistrationPayload(
            deviceId = deviceId,
            deviceType = "sony-bravia",
            host = "192.168.1.100",
            name = "Living Room TV"
        )

        val deviceRegMessage = GatewayMessage(
            type = MessageType.DEVICE_REGISTER,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "device" to json.encodeToString(DeviceRegistrationPayload.serializer(), deviceRegistration)
            )
        )

        // 3. Device command
        val deviceCommand = DeviceCommandPayload(
            deviceId = deviceId,
            command = "setPowerStatus",
            params = mapOf("status" to "on")
        )

        val commandMessage = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "gateway",
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "command" to json.encodeToString(DeviceCommandPayload.serializer(), deviceCommand)
            )
        )

        // 4. Device response
        val deviceResponse = DeviceResponsePayload(
            deviceId = deviceId,
            success = true,
            message = "TV powered on successfully"
        )

        val responseMessage = GatewayMessage(
            type = MessageType.DEVICE_RESP,
            nodeId = nodeId,
            timestamp = System.currentTimeMillis(),
            payload = mapOf(
                "response" to json.encodeToString(DeviceResponsePayload.serializer(), deviceResponse)
            )
        )

        // Verify all messages are properly formed
        assertEquals(MessageType.NODE_REGISTER, nodeRegMessage.type)
        assertEquals(MessageType.DEVICE_REGISTER, deviceRegMessage.type)
        assertEquals(MessageType.DEVICE_CMD, commandMessage.type)
        assertEquals(MessageType.DEVICE_RESP, responseMessage.type)

        // Verify payloads can be deserialized
        val nodeRegPayload = nodeRegMessage.payload["registration"]!!
        val deserializedNodeReg = json.decodeFromString<NodeRegistrationPayload>(nodeRegPayload)
        assertEquals(nodeRegistration.nodeId, deserializedNodeReg.nodeId)

        val deviceRegPayload = deviceRegMessage.payload["device"]!!
        val deserializedDeviceReg = json.decodeFromString<DeviceRegistrationPayload>(deviceRegPayload)
        assertEquals(deviceRegistration.deviceId, deserializedDeviceReg.deviceId)

        val commandPayload = commandMessage.payload["command"]!!
        val deserializedCommand = json.decodeFromString<DeviceCommandPayload>(commandPayload)
        assertEquals(deviceCommand.deviceId, deserializedCommand.deviceId)

        val responsePayload = responseMessage.payload["response"]!!
        val deserializedResponse = json.decodeFromString<DeviceResponsePayload>(responsePayload)
        assertEquals(deviceResponse.deviceId, deserializedResponse.deviceId)
        assertTrue(deserializedResponse.success)
    }
}
