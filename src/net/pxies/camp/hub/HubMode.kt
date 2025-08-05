@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub

import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import net.pxies.camp.core.*
import net.pxies.camp.hub.native.*
import net.pxies.camp.hub.protocol.*
import net.pxies.camp.hub.commands.*

class HubMode(private val config: ApplicationConfig) {
    private val hubConfig = config.hubConfig ?: HubConfig()
    private val nodeId = hubConfig.nodeId ?: generateNodeId()

    private lateinit var keyManager: KeyManager
    private lateinit var gatewayProtocol: GatewayProtocol
    private lateinit var nodeRegistry: NodeRegistry
    private lateinit var deviceManager: DeviceManager

    private var isRunning = false
    // Removed discovery and health monitoring jobs - using static configuration
    private val json = Json { ignoreUnknownKeys = true }

    fun start() {
        if (isRunning) {
            println("${Colors.YELLOW}Hub mode already running${Colors.RESET}")
            return
        }

        try {
            initializeComponents()
            setupMessageHandlers()

            if (config.debug) {
                println("${Colors.CYAN}Starting Hub Mode in debug mode${Colors.RESET}")
            }

            // Auto-connect if gateway address is provided
            hubConfig.gatewayAddress?.let { address ->
                runBlocking {
                    println("${Colors.CYAN}Auto-connecting to gateway: $address${Colors.RESET}")
                    if (gatewayProtocol.connect(address)) {
                        println("${Colors.GREEN}✓ Connected to gateway successfully${Colors.RESET}")

                        // Register node with gateway
                        gatewayProtocol.registerNode(
                            capabilities = listOf("device-control", "bravia-tv"),
                            metadata = mapOf(
                                "version" to "1.0.0",
                                "location" to (hubConfig.nodeId ?: "unknown")
                            )
                        )

                        // Register static devices from configuration
                        registerConfiguredDevices()
                    } else {
                        println("${Colors.RED}✗ Failed to connect to gateway${Colors.RESET}")
                    }
                }
            }

            // Start interactive mode
            startInteractiveMode()

        } catch (e: Exception) {
            println("${Colors.RED}Failed to start hub mode: ${e.message}${Colors.RESET}")
            cleanup()
        }
    }

    private fun initializeComponents() {
        // Initialize key manager
        keyManager = KeyManager(hubConfig.keyStorePath, config.debug)

        // Initialize device manager
        deviceManager = DeviceManager(config.debug)

        // Initialize gateway protocol
        gatewayProtocol = GatewayProtocol(nodeId, keyManager, config.debug)

        // Initialize node registry
        nodeRegistry = NodeRegistry(nodeId, deviceManager, config.debug, gatewayProtocol)

        isRunning = true

        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Initialized components")
            println("  Node ID: $nodeId")
            println("  Key Store: ${hubConfig.keyStorePath}")
            println("  Gateway: ${hubConfig.gatewayAddress ?: "not configured"}")
        }
    }

    private fun setupMessageHandlers() {
        // Handle device commands from gateway
        gatewayProtocol.onMessage(MessageType.DEVICE_CMD) { message ->
            handleDeviceCommand(message)
        }

        // Handle heartbeat requests
        gatewayProtocol.onMessage(MessageType.HEARTBEAT) { message ->
            handleHeartbeat(message)
        }

        // Handle status requests
        gatewayProtocol.onMessage(MessageType.STATUS) { message ->
            handleStatusRequest(message)
        }

        // Handle errors
        gatewayProtocol.onMessage(MessageType.ERROR) { message ->
            handleError(message)
        }

        // Remove device discovery handler - using static configuration only

        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Message handlers configured")
        }
    }

    private suspend fun handleDeviceCommand(message: GatewayMessage) {
        try {
            val payloadJson = message.payload["command"] ?: return
            val deviceCommand = json.decodeFromString<DeviceCommandPayload>(payloadJson)

            if (config.debug) {
                println("${Colors.YELLOW}[HUB]${Colors.RESET} Executing device command: ${deviceCommand.command} on ${deviceCommand.deviceId}")
            }

            val command = DeviceCommand(deviceCommand.command, deviceCommand.params)
            val result = nodeRegistry.executeDeviceCommand(deviceCommand.deviceId, command)

            when (result) {
                is DeviceOperationResult.Success -> {
                    gatewayProtocol.sendDeviceResponse(
                        deviceId = deviceCommand.deviceId,
                        success = true,
                        message = result.message,
                        data = result.data
                    )
                }
                is DeviceOperationResult.Error -> {
                    gatewayProtocol.sendDeviceResponse(
                        deviceId = deviceCommand.deviceId,
                        success = false,
                        message = result.message
                    )
                }
            }

        } catch (e: Exception) {
            if (config.debug) {
                println("${Colors.RED}[HUB]${Colors.RESET} Error handling device command: ${e.message}")
            }
        }
    }

    private suspend fun handleHeartbeat(message: GatewayMessage) {
        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Received heartbeat from gateway")
        }

        // Send current node status in response
        val status = nodeRegistry.getNodeStatus()
        gatewayProtocol.sendStatus(status)
    }

    private suspend fun handleStatusRequest(message: GatewayMessage) {
        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Received status request from gateway")
        }

        val status = nodeRegistry.getNodeStatus()
        gatewayProtocol.sendStatus(status)
    }

    private suspend fun handleError(message: GatewayMessage) {
        val errorMessage = message.payload["message"] ?: "Unknown error"
        println("${Colors.RED}Gateway error: $errorMessage${Colors.RESET}")
    }


    private fun startInteractiveMode() {
        clearScreen()
        printHubWelcome()

        println("${Colors.BLUE}Hub Information:${Colors.RESET}")
        println("  Node ID: $nodeId")
        println("  Key Store: ${hubConfig.keyStorePath}")

        if (keyManager.hasNodeKeyPair()) {
            println("  ${Colors.GREEN}✓ Keypair available${Colors.RESET}")
        } else {
            println("  ${Colors.YELLOW}⚠ No keypair found - run 'keygen' to create one${Colors.RESET}")
        }

        val trustedGateways = keyManager.listTrustedGateways()
        println("  Trusted gateways: ${trustedGateways.size}")
        println()

        runBlocking {
            var running = true
            while (running && isRunning) {
                val prompt = if (gatewayProtocol.isConnected()) {
                    "${Colors.BOLD}${Colors.GREEN}hub[$nodeId]> ${Colors.RESET}"
                } else {
                    "${Colors.BOLD}${Colors.BLUE}hub[$nodeId]> ${Colors.RESET}"
                }

                print(prompt)
                val input = readlnOrNull() ?: "exit"

                if (input.isNotBlank()) {
                    try {
                        running = processHubCommand(input, keyManager, gatewayProtocol, nodeRegistry, config)
                        if (running) println()
                    } catch (e: Exception) {
                        println("${Colors.RED}Command error: ${e.message}${Colors.RESET}")
                        if (config.debug) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }

        cleanup()
    }

    private fun cleanup() {
        if (!isRunning) return

        isRunning = false

        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Cleaning up hub mode")
        }

        // No background jobs to cancel in simplified version

        runBlocking {
            // Disconnect from gateway
            if (gatewayProtocol.isConnected()) {
                gatewayProtocol.disconnect()
            }

            // Cleanup node registry (disconnects all devices)
            nodeRegistry.cleanup()

            // Cleanup key manager
            keyManager.cleanup()
        }

        if (config.debug) {
            println("${Colors.YELLOW}[HUB]${Colors.RESET} Cleanup completed")
        }
    }

    private suspend fun registerConfiguredDevices() {
        try {
            // Load devices from static configuration (matching hub-config.yaml)
            // In a full implementation, this would parse the actual YAML file
            val staticDevices = listOf(
                StaticDeviceInfo("living-room-tv", "bravia", "192.168.1.100", "Living Room Sony Bravia", true),
                StaticDeviceInfo("bedroom-tv", "bravia", "192.168.1.101", "Bedroom Sony Bravia", true),
                StaticDeviceInfo("kitchen-tv", "bravia", "192.168.1.102", "Kitchen Display", false) // Disabled by default
            )
            
            staticDevices.filter { it.enabled }.forEach { device ->
                gatewayProtocol.registerDevice(
                    deviceId = device.id,
                    deviceType = device.type,
                    host = device.host,
                    name = device.name
                )

                if (config.debug) {
                    println("${Colors.YELLOW}[HUB]${Colors.RESET} Registered static device: ${device.id} (${device.type})")
                }
            }
            
            val enabledCount = staticDevices.count { it.enabled }
            val totalCount = staticDevices.size
            
            if (config.debug) {
                println("${Colors.YELLOW}[HUB]${Colors.RESET} Device registration complete: $enabledCount enabled out of $totalCount total devices")
            }
            
        } catch (e: Exception) {
            if (config.debug) {
                println("${Colors.RED}[HUB]${Colors.RESET} Error registering devices: ${e.message}")
            }
        }
    }

    private data class StaticDeviceInfo(
        val id: String,
        val type: String,
        val host: String,
        val name: String,
        val enabled: Boolean = true
    )

    private fun generateNodeId(): String {
        // Generate a simple node ID based on current time and some randomness
        val timestamp = kotlinx.cinterop.memScoped {
            val timespec = kotlinx.cinterop.alloc<platform.posix.timespec>()
            platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec
        }
        val random = (0..999).random()
        return "node-${timestamp % 100000}-$random"
    }

    private fun getCurrentTimeMillis(): Long {
        return memScoped {
            val timespec = alloc<platform.posix.timespec>()
            platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
        }
    }


    fun stop() {
        isRunning = false
        cleanup()
    }
}

// Updated startHubMode function for MainApp.kt
fun startHubMode(config: ApplicationConfig) {
    val hubMode = HubMode(config)

    try {
        hubMode.start()
    } catch (e: Exception) {
        println("${Colors.RED}Hub mode failed: ${e.message}${Colors.RESET}")
        hubMode.stop()
    }
}
