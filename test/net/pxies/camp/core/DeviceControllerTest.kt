package net.pxies.camp.core

import kotlinx.coroutines.test.runTest
import kotlin.test.*

class DeviceControllerTest {

    @Test
    fun `DeviceCommand should serialize correctly`() {
        val command = DeviceCommand(
            command = "setPowerStatus",
            params = mapOf(
                "status" to "true",
                "timeout" to "5000"
            )
        )

        assertEquals("setPowerStatus", command.command)
        assertEquals("true", command.params["status"])
        assertEquals("5000", command.params["timeout"])
    }

    @Test
    fun `DeviceCommand should handle empty params`() {
        val command = DeviceCommand("getPowerStatus")

        assertEquals("getPowerStatus", command.command)
        assertTrue(command.params.isEmpty())
    }

    @Test
    fun `DeviceRequest should contain all required fields`() {
        val command = DeviceCommand("setPowerStatus", mapOf("status" to "on"))
        val request = DeviceRequest(
            targetHost = "192.168.1.100",
            authKey = "sba123",
            command = command
        )

        assertEquals("192.168.1.100", request.targetHost)
        assertEquals("sba123", request.authKey)
        assertEquals(command, request.command)
    }

    @Test
    fun `DeviceResponse should handle success case`() {
        val response = DeviceResponse(
            success = true,
            message = "Command executed successfully",
            data = mapOf(
                "powerStatus" to "on",
                "executionTime" to "1250"
            )
        )

        assertTrue(response.success)
        assertEquals("Command executed successfully", response.message)
        assertEquals("on", response.data["powerStatus"])
        assertEquals("1250", response.data["executionTime"])
    }

    @Test
    fun `DeviceResponse should handle error case`() {
        val response = DeviceResponse(
            success = false,
            message = "Device not reachable"
        )

        assertFalse(response.success)
        assertEquals("Device not reachable", response.message)
        assertTrue(response.data.isEmpty())
    }

    @Test
    fun `ControlResult Success should contain message`() {
        val result = ControlResult.Success("Operation completed successfully")

        assertTrue(result is ControlResult.Success)
        assertEquals("Operation completed successfully", result.message)
    }

    @Test
    fun `ControlResult Error should contain error message`() {
        val result = ControlResult.Error("Connection failed")

        assertTrue(result is ControlResult.Error)
        assertEquals("Connection failed", result.message)
    }

    @Test
    fun `DeviceManager should create bravia controller by default`() {
        val deviceManager = DeviceManager(debug = true)

        val controller = deviceManager.createController()
        assertNotNull(controller)
        assertTrue(controller is DeviceController)
    }

    @Test
    fun `DeviceManager should create bravia controller explicitly`() {
        val deviceManager = DeviceManager(debug = true)

        val controller = deviceManager.createController("bravia")
        assertNotNull(controller)
        assertTrue(controller is DeviceController)
    }

    @Test
    fun `DeviceManager should create bravia controller case insensitive`() {
        val deviceManager = DeviceManager(debug = true)

        val controller1 = deviceManager.createController("BRAVIA")
        val controller2 = deviceManager.createController("Bravia")
        val controller3 = deviceManager.createController("bravia")

        assertNotNull(controller1)
        assertNotNull(controller2)
        assertNotNull(controller3)
    }

    @Test
    fun `DeviceManager should throw exception for unsupported device type`() {
        val deviceManager = DeviceManager(debug = true)

        assertFailsWith<IllegalArgumentException> {
            deviceManager.createController("unsupported")
        }
    }

    @Test
    fun `DeviceManager should add and retrieve controllers`() {
        val deviceManager = DeviceManager(debug = true)
        val mockController = MockDeviceController()

        deviceManager.addController("device-001", mockController)

        val retrievedController = deviceManager.getController("device-001")
        assertNotNull(retrievedController)
        assertEquals(mockController, retrievedController)
    }

    @Test
    fun `DeviceManager should return null for non-existent controller`() {
        val deviceManager = DeviceManager(debug = true)

        val controller = deviceManager.getController("non-existent")
        assertNull(controller)
    }

    @Test
    fun `DeviceManager should remove controllers`() {
        val deviceManager = DeviceManager(debug = true)
        val mockController = MockDeviceController()

        deviceManager.addController("device-001", mockController)
        assertNotNull(deviceManager.getController("device-001"))

        deviceManager.removeController("device-001")
        assertNull(deviceManager.getController("device-001"))
        assertTrue(mockController.isClosed)
    }

    @Test
    fun `DeviceManager should close all controllers`() {
        val deviceManager = DeviceManager(debug = true)
        val mockController1 = MockDeviceController()
        val mockController2 = MockDeviceController()

        deviceManager.addController("device-001", mockController1)
        deviceManager.addController("device-002", mockController2)

        deviceManager.closeAll()

        assertNull(deviceManager.getController("device-001"))
        assertNull(deviceManager.getController("device-002"))
        assertTrue(mockController1.isClosed)
        assertTrue(mockController2.isClosed)
    }

    @Test
    fun `DeviceManager should handle multiple controllers of same type`() {
        val deviceManager = DeviceManager(debug = true)

        val controller1 = deviceManager.createController("bravia")
        val controller2 = deviceManager.createController("bravia")

        deviceManager.addController("tv-living-room", controller1)
        deviceManager.addController("tv-bedroom", controller2)

        assertNotNull(deviceManager.getController("tv-living-room"))
        assertNotNull(deviceManager.getController("tv-bedroom"))
        assertNotEquals(controller1, controller2)
    }

    @Test
    fun `DeviceManager should handle controller replacement`() {
        val deviceManager = DeviceManager(debug = true)
        val mockController1 = MockDeviceController()
        val mockController2 = MockDeviceController()

        deviceManager.addController("device-001", mockController1)
        deviceManager.addController("device-001", mockController2) // Replace

        val retrievedController = deviceManager.getController("device-001")
        assertEquals(mockController2, retrievedController)
        assertNotEquals(mockController1, retrievedController)
    }
}

// Mock implementation for testing
class MockDeviceController : DeviceController {
    private var connected = false
    var isClosed = false
        private set

    private var host: String? = null
    private var authKey: String? = null
    private val executedCommands = mutableListOf<DeviceCommand>()

    override suspend fun connect(host: String, authKey: String): ControlResult {
        return if (host.isNotEmpty() && authKey.isNotEmpty()) {
            this.host = host
            this.authKey = authKey
            connected = true
            ControlResult.Success("Connected to $host")
        } else {
            ControlResult.Error("Invalid host or auth key")
        }
    }

    override suspend fun disconnect(): ControlResult {
        return if (connected) {
            connected = false
            host = null
            authKey = null
            ControlResult.Success("Disconnected")
        } else {
            ControlResult.Error("Not connected")
        }
    }

    override suspend fun executeCommand(command: DeviceCommand): ControlResult {
        return if (connected) {
            executedCommands.add(command)
            when (command.command) {
                "fail" -> ControlResult.Error("Command failed")
                else -> ControlResult.Success("Command ${command.command} executed")
            }
        } else {
            ControlResult.Error("Not connected")
        }
    }

    override suspend fun isConnected(): Boolean = connected

    override fun close() {
        isClosed = true
        connected = false
        host = null
        authKey = null
        executedCommands.clear()
    }

    // Test helper methods
    fun getHost(): String? = host
    fun getAuthKey(): String? = authKey
    fun getExecutedCommands(): List<DeviceCommand> = executedCommands.toList()
}
