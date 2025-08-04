package net.pxies.camp.hub.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.*

class GatewayProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `MessageType should have correct byte values`() {
        assertEquals(0x01.toByte(), MessageType.AUTH.value)
        assertEquals(0x02.toByte(), MessageType.HEARTBEAT.value)
        assertEquals(0x03.toByte(), MessageType.DEVICE_CMD.value)
        assertEquals(0x04.toByte(), MessageType.DEVICE_RESP.value)
        assertEquals(0x05.toByte(), MessageType.STATUS.value)
        assertEquals(0x06.toByte(), MessageType.ERROR.value)
        assertEquals(0x07.toByte(), MessageType.DISCONNECT.value)
        assertEquals(0x08.toByte(), MessageType.NODE_REGISTER.value)
        assertEquals(0x09.toByte(), MessageType.DEVICE_REGISTER.value)
        assertEquals(0x0A.toByte(), MessageType.DEVICE_UNREGISTER.value)
    }

    @Test
    fun `GatewayMessage should serialize and deserialize correctly`() {
        val originalMessage = GatewayMessage(
            type = MessageType.DEVICE_CMD,
            nodeId = "test-node-123",
            timestamp = 1234567890L,
            sequenceId = "seq-001",
            payload = mapOf(
                "deviceId" to "device-001",
                "command" to "power_on",
                "param1" to "value1"
            )
        )

        val serialized = json.encodeToString(GatewayMessage.serializer(), originalMessage)
        val deserialized = json.decodeFromString(GatewayMessage.serializer(), serialized)

        assertEquals(originalMessage.type, deserialized.type)
        assertEquals(originalMessage.nodeId, deserialized.nodeId)
        assertEquals(originalMessage.timestamp, deserialized.timestamp)
        assertEquals(originalMessage.sequenceId, deserialized.sequenceId)
        assertEquals(originalMessage.payload, deserialized.payload)
    }

    @Test
    fun `GatewayMessage should handle empty payload`() {
        val message = GatewayMessage(
            type = MessageType.HEARTBEAT,
            nodeId = "test-node",
            timestamp = 1234567890L
        )

        val serialized = json.encodeToString(GatewayMessage.serializer(), message)
        val deserialized = json.decodeFromString(GatewayMessage.serializer(), serialized)

        assertEquals(message.type, deserialized.type)
        assertEquals(message.nodeId, deserialized.nodeId)
        assertEquals(message.timestamp, deserialized.timestamp)
        assertNull(deserialized.sequenceId)
        assertTrue(deserialized.payload.isEmpty())
    }

    @Test
    fun `DeviceCommandPayload should serialize correctly`() {
        val command = DeviceCommandPayload(
            deviceId = "bravia-tv-001",
            command = "setPowerStatus",
            params = mapOf(
                "status" to "true",
                "timeout" to "5000"
            )
        )

        val serialized = json.encodeToString(DeviceCommandPayload.serializer(), command)
        val deserialized = json.decodeFromString(DeviceCommandPayload.serializer(), serialized)

        assertEquals(command.deviceId, deserialized.deviceId)
        assertEquals(command.command, deserialized.command)
        assertEquals(command.params, deserialized.params)
    }

    @Test
    fun `DeviceResponsePayload should serialize correctly`() {
        val response = DeviceResponsePayload(
            deviceId = "bravia-tv-001",
            success = true,
            message = "Command executed successfully",
            data = mapOf(
                "powerStatus" to "on",
                "executionTime" to "1250"
            )
        )

        val serialized = json.encodeToString(DeviceResponsePayload.serializer(), response)
        val deserialized = json.decodeFromString(DeviceResponsePayload.serializer(), serialized)

        assertEquals(response.deviceId, deserialized.deviceId)
        assertEquals(response.success, deserialized.success)
        assertEquals(response.message, deserialized.message)
        assertEquals(response.data, deserialized.data)
    }

    @Test
    fun `NodeRegistrationPayload should serialize correctly`() {
        val registration = NodeRegistrationPayload(
            nodeId = "hub-node-001",
            capabilities = listOf("device-control", "bravia-tv", "status-monitoring"),
            metadata = mapOf(
                "version" to "1.0.0",
                "location" to "living-room",
                "platform" to "kotlin-native"
            )
        )

        val serialized = json.encodeToString(NodeRegistrationPayload.serializer(), registration)
        val deserialized = json.decodeFromString(NodeRegistrationPayload.serializer(), serialized)

        assertEquals(registration.nodeId, deserialized.nodeId)
        assertEquals(registration.capabilities, deserialized.capabilities)
        assertEquals(registration.metadata, deserialized.metadata)
    }

    @Test
    fun `DeviceRegistrationPayload should serialize correctly`() {
        val registration = DeviceRegistrationPayload(
            deviceId = "bravia-tv-001",
            deviceType = "sony-bravia",
            host = "192.168.1.100",
            name = "Living Room TV",
            capabilities = listOf("power-control", "volume-control", "input-selection"),
            metadata = mapOf(
                "model" to "XBR-55X900H",
                "firmware" to "6.7140"
            )
        )

        val serialized = json.encodeToString(DeviceRegistrationPayload.serializer(), registration)
        val deserialized = json.decodeFromString(DeviceRegistrationPayload.serializer(), serialized)

        assertEquals(registration.deviceId, deserialized.deviceId)
        assertEquals(registration.deviceType, deserialized.deviceType)
        assertEquals(registration.host, deserialized.host)
        assertEquals(registration.name, deserialized.name)
        assertEquals(registration.capabilities, deserialized.capabilities)
        assertEquals(registration.metadata, deserialized.metadata)
    }

    @Test
    fun `DeviceRegistrationPayload should handle optional fields`() {
        val registration = DeviceRegistrationPayload(
            deviceId = "simple-device",
            deviceType = "generic",
            host = "192.168.1.200"
        )

        val serialized = json.encodeToString(DeviceRegistrationPayload.serializer(), registration)
        val deserialized = json.decodeFromString(DeviceRegistrationPayload.serializer(), serialized)

        assertEquals(registration.deviceId, deserialized.deviceId)
        assertEquals(registration.deviceType, deserialized.deviceType)
        assertEquals(registration.host, deserialized.host)
        assertNull(deserialized.name)
        assertTrue(deserialized.capabilities.isEmpty())
        assertTrue(deserialized.metadata.isEmpty())
    }

    @Test
    fun `ConnectionState should represent different states correctly`() {
        assertTrue(ConnectionState.Disconnected is ConnectionState)
        assertTrue(ConnectionState.Connecting is ConnectionState)
        assertTrue(ConnectionState.Authenticating is ConnectionState)
        assertTrue(ConnectionState.Connected is ConnectionState)

        val errorState = ConnectionState.Error("Connection failed")
        assertTrue(errorState is ConnectionState.Error)
        assertEquals("Connection failed", errorState.message)
    }

    @Test
    fun `JSON should ignore unknown keys during deserialization`() {
        val jsonWithUnknownFields = """
            {
                "type": "HEARTBEAT",
                "nodeId": "test-node",
                "timestamp": 1234567890,
                "unknownField": "should be ignored",
                "anotherUnknown": 42,
                "payload": {
                    "status": "alive",
                    "unknownPayloadField": "also ignored"
                }
            }
        """.trimIndent()

        val deserialized = json.decodeFromString(GatewayMessage.serializer(), jsonWithUnknownFields)

        assertEquals(MessageType.HEARTBEAT, deserialized.type)
        assertEquals("test-node", deserialized.nodeId)
        assertEquals(1234567890L, deserialized.timestamp)
        assertEquals(mapOf("status" to "alive"), deserialized.payload)
    }

    @Test
    fun `Message serialization should handle special characters in payload`() {
        val message = GatewayMessage(
            type = MessageType.STATUS,
            nodeId = "test-node",
            timestamp = 1234567890L,
            payload = mapOf(
                "status" to "Device \"Living Room TV\" is online",
                "location" to "Room with spaces & symbols!",
                "unicode" to "测试中文字符",
                "json" to """{"nested": "value"}"""
            )
        )

        val serialized = json.encodeToString(GatewayMessage.serializer(), message)
        val deserialized = json.decodeFromString(GatewayMessage.serializer(), serialized)

        assertEquals(message.payload, deserialized.payload)
    }
}
