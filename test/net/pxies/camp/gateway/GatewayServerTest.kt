package net.pxies.camp.gateway

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import net.pxies.camp.core.*
import net.pxies.camp.hub.protocol.*
import net.pxies.camp.hub.native.*
import kotlin.test.*

class GatewayServerTest {

    private val testConfig = GatewayConfig(
        zmqPort = 5555,
        httpPort = 8080,
        keyStorePath = "/tmp/test-keys",
        heartbeatTimeout = 60000L
    )

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `ConnectedNode should handle equality correctly`() {
        val identity1 = "node-identity-1".encodeToByteArray()
        val identity2 = "node-identity-2".encodeToByteArray()
        val identity1Copy = "node-identity-1".encodeToByteArray()

        val node1 = ConnectedNode(
            nodeId = "node-1",
            identity = identity1,
            publicKeyZ85 = "public-key-1",
            lastSeen = 1234567890L
        )

        val node2 = ConnectedNode(
            nodeId = "node-2",
            identity = identity2,
            publicKeyZ85 = "public-key-2",
            lastSeen = 1234567890L
        )

        val node1Copy = ConnectedNode(
            nodeId = "node-1",
            identity = identity1Copy,
            publicKeyZ85 = "public-key-1",
            lastSeen = 1234567890L
        )

        assertEquals(node1, node1Copy)
        assertNotEquals(node1, node2)
        assertEquals(node1.hashCode(), node1Copy.hashCode())
    }

    @Test
    fun `NodeDeviceInfo should store device information correctly`() {
        val deviceInfo = NodeDeviceInfo(
            deviceId = "bravia-tv-001",
            deviceType = "sony-bravia",
            host = "192.168.1.100",
            name = "Living Room TV",
            connected = true,
            lastSeen = 1234567890L
        )

        assertEquals("bravia-tv-001", deviceInfo.deviceId)
        assertEquals("sony-bravia", deviceInfo.deviceType)
        assertEquals("192.168.1.100", deviceInfo.host)
        assertEquals("Living Room TV", deviceInfo.name)
        assertTrue(deviceInfo.connected)
        assertEquals(1234567890L, deviceInfo.lastSeen)
    }

    @Test
    fun `NodeDeviceInfo should handle default values`() {
        val deviceInfo = NodeDeviceInfo(
            deviceId = "simple-device",
            deviceType = "generic",
            host = "192.168.1.200"
        )

        assertEquals("simple-device", deviceInfo.deviceId)
        assertEquals("generic", deviceInfo.deviceType)
        assertEquals("192.168.1.200", deviceInfo.host)
        assertNull(deviceInfo.name)
        assertFalse(deviceInfo.connected)
        assertEquals(0L, deviceInfo.lastSeen)
    }

    @Test
    fun `message serialization should create correct binary format`() {
        val message = GatewayMessage(
            type = MessageType.HEARTBEAT,
            nodeId = "test-node",
            timestamp = 1234567890L,
            payload = mapOf("status" to "alive")
        )

        // Test the serialization logic that would be used in GatewayServer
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

        // Verify the binary format
        assertTrue(result.size >= 5)
        assertEquals(MessageType.HEARTBEAT.value, result[4])

        // Verify we can parse it back
        val parsedLength = ((result[0].toInt() and 0xFF) shl 24) or
                          ((result[1].toInt() and 0xFF) shl 16) or
                          ((result[2].toInt() and 0xFF) shl 8) or
                          (result[3].toInt() and 0xFF)

        assertEquals(jsonBytes.size, parsedLength)
        assertEquals(result.size, parsedLength + 5)

        val parsedJsonPayload = result.sliceArray(5 until result.size).decodeToString()
        val parsedMessage = json.decodeFromString(GatewayMessage.serializer(), parsedJsonPayload)

        assertEquals(message.type, parsedMessage.type)
        assertEquals(message.nodeId, parsedMessage.nodeId)
        assertEquals(message.timestamp, parsedMessage.timestamp)
        assertEquals(message.payload, parsedMessage.payload)
    }

    @Test
    fun `message parsing should handle invalid messages`() {
        // Test too short message
        val tooShort = ByteArray(3)
        assertNull(parseTestMessage(tooShort))

        // Test length mismatch
        val lengthMismatch = ByteArray(10)
        lengthMismatch[0] = 0
        lengthMismatch[1] = 0
        lengthMismatch[2] = 0
        lengthMismatch[3] = 20 // Claims 20 bytes but only has 5 more
        lengthMismatch[4] = MessageType.HEARTBEAT.value
        assertNull(parseTestMessage(lengthMismatch))

        // Test invalid JSON
        val invalidJson = ByteArray(10)
        invalidJson[0] = 0
        invalidJson[1] = 0
        invalidJson[2] = 0
        invalidJson[3] = 5 // 5 bytes of payload
        invalidJson[4] = MessageType.HEARTBEAT.value
        "invalid".encodeToByteArray().copyInto(invalidJson, 5)
        assertNull(parseTestMessage(invalidJson))
    }

    @Test
    fun `device command payload should serialize correctly for gateway`() {
        val command = DeviceCommand("setPowerStatus", mapOf("status" to "true"))
        val commandPayload = DeviceCommandPayload("bravia-tv-001", command.command, command.params)

        val serialized = json.encodeToString(DeviceCommandPayload.serializer(), commandPayload)
        val deserialized = json.decodeFromString(DeviceCommandPayload.serializer(), serialized)

        assertEquals(commandPayload.deviceId, deserialized.deviceId)
        assertEquals(commandPayload.command, deserialized.command)
        assertEquals(commandPayload.params, deserialized.params)
    }

    @Test
    fun `device registration payload should be parsed correctly`() {
        val registrationJson = """
            {
                "deviceId": "bravia-tv-001",
                "deviceType": "sony-bravia",
                "host": "192.168.1.100",
                "name": "Living Room TV",
                "capabilities": ["power-control", "volume-control"],
                "metadata": {"model": "XBR-55X900H"}
            }
        """.trimIndent()

        val registration = json.decodeFromString<DeviceRegistrationPayload>(registrationJson)

        assertEquals("bravia-tv-001", registration.deviceId)
        assertEquals("sony-bravia", registration.deviceType)
        assertEquals("192.168.1.100", registration.host)
        assertEquals("Living Room TV", registration.name)
        assertEquals(listOf("power-control", "volume-control"), registration.capabilities)
        assertEquals(mapOf("model" to "XBR-55X900H"), registration.metadata)
    }

    @Test
    fun `authentication message should contain required fields`() {
        val authMessage = GatewayMessage(
            type = MessageType.AUTH,
            nodeId = "test-node-123",
            timestamp = 1234567890L,
            payload = mapOf(
                "publicKey" to "mock-public-key-z85-encoded",
                "version" to "1.0"
            )
        )

        assertEquals(MessageType.AUTH, authMessage.type)
        assertEquals("test-node-123", authMessage.nodeId)
        assertEquals("mock-public-key-z85-encoded", authMessage.payload["publicKey"])
        assertEquals("1.0", authMessage.payload["version"])
    }

    @Test
    fun `heartbeat message should be minimal`() {
        val heartbeat = GatewayMessage(
            type = MessageType.HEARTBEAT,
            nodeId = "test-node",
            timestamp = 1234567890L
        )

        assertEquals(MessageType.HEARTBEAT, heartbeat.type)
        assertEquals("test-node", heartbeat.nodeId)
        assertEquals(1234567890L, heartbeat.timestamp)
        assertTrue(heartbeat.payload.isEmpty())
    }

    @Test
    fun `disconnect message should be properly formatted`() {
        val disconnect = GatewayMessage(
            type = MessageType.DISCONNECT,
            nodeId = "test-node",
            timestamp = 1234567890L,
            payload = mapOf("reason" to "user_requested")
        )

        assertEquals(MessageType.DISCONNECT, disconnect.type)
        assertEquals("test-node", disconnect.nodeId)
        assertEquals("user_requested", disconnect.payload["reason"])
    }

    @Test
    fun `device response should contain execution results`() {
        val response = DeviceResponsePayload(
            deviceId = "bravia-tv-001",
            success = true,
            message = "Power status changed successfully",
            data = mapOf(
                "previousStatus" to "off",
                "currentStatus" to "on",
                "executionTime" to "1250"
            )
        )

        assertTrue(response.success)
        assertEquals("Power status changed successfully", response.message)
        assertEquals("off", response.data["previousStatus"])
        assertEquals("on", response.data["currentStatus"])
        assertEquals("1250", response.data["executionTime"])
    }

    @Test
    fun `error response should contain failure information`() {
        val errorResponse = DeviceResponsePayload(
            deviceId = "bravia-tv-001",
            success = false,
            message = "Device not reachable",
            data = mapOf(
                "errorCode" to "NETWORK_TIMEOUT",
                "retryAfter" to "30"
            )
        )

        assertFalse(errorResponse.success)
        assertEquals("Device not reachable", errorResponse.message)
        assertEquals("NETWORK_TIMEOUT", errorResponse.data["errorCode"])
        assertEquals("30", errorResponse.data["retryAfter"])
    }

    // Helper function to test message parsing logic
    private fun parseTestMessage(data: ByteArray): GatewayMessage? {
        if (data.size < 5) {
            return null
        }

        return try {
            // Parse length
            val length = ((data[0].toInt() and 0xFF) shl 24) or
                        ((data[1].toInt() and 0xFF) shl 16) or
                        ((data[2].toInt() and 0xFF) shl 8) or
                        (data[3].toInt() and 0xFF)

            // Verify message size
            if (data.size != length + 5) {
                return null
            }

            // Parse JSON payload
            val jsonPayload = data.sliceArray(5 until data.size).decodeToString()
            json.decodeFromString(GatewayMessage.serializer(), jsonPayload)

        } catch (e: Exception) {
            null
        }
    }
}
