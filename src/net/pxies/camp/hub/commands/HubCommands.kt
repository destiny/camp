@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.commands

import kotlinx.cinterop.*
import kotlinx.coroutines.runBlocking
import net.pxies.camp.core.*
import net.pxies.camp.hub.native.*
import net.pxies.camp.hub.protocol.*

fun printHubWelcome() {
    println("""
${Colors.BOLD}${Colors.CYAN}╔══════════════════════════════════════╗
║         DEVICE CONTROLLER            ║
║        Hub Mode - ZeroMQ Node        ║
╚══════════════════════════════════════╝${Colors.RESET}

${Colors.YELLOW}Key Management Commands:${Colors.RESET}
  ${Colors.BOLD}keygen${Colors.RESET}                      Generate new Curve25519 keypair
  ${Colors.BOLD}pubkey${Colors.RESET}                      Display node's public key
  ${Colors.BOLD}trust-gateway <key> <addr>${Colors.RESET}  Add trusted gateway
  ${Colors.BOLD}list-gateways${Colors.RESET}               List trusted gateways

${Colors.YELLOW}Connection Commands:${Colors.RESET}
  ${Colors.BOLD}connect <gateway_addr>${Colors.RESET}      Connect to gateway
  ${Colors.BOLD}disconnect${Colors.RESET}                 Disconnect from gateway
  ${Colors.BOLD}status${Colors.RESET}                     Show hub connection status

${Colors.YELLOW}Device Commands:${Colors.RESET}
  ${Colors.BOLD}device add <id> <type> <host> <key>${Colors.RESET}  Add device
  ${Colors.BOLD}device remove <id>${Colors.RESET}                    Remove device
  ${Colors.BOLD}device list${Colors.RESET}                          List devices
  ${Colors.BOLD}device status <id>${Colors.RESET}                   Check device status
  ${Colors.BOLD}device reconnect <id> <key>${Colors.RESET}          Reconnect device

${Colors.YELLOW}General Commands:${Colors.RESET}
  ${Colors.BOLD}help${Colors.RESET}                       Show this help
  ${Colors.BOLD}clear${Colors.RESET}                      Clear screen
  ${Colors.BOLD}exit${Colors.RESET}                       Exit application

""")
}

suspend fun processHubCommand(
    input: String,
    keyManager: KeyManager,
    gatewayProtocol: GatewayProtocol,
    nodeRegistry: NodeRegistry,
    config: ApplicationConfig
): Boolean {
    val parts = input.trim().split(" ")
    val command = parts[0].lowercase()

    return when (command) {
        "keygen" -> {
            handleKeygenCommand(keyManager, config.hubConfig?.nodeId)
            true
        }
        "pubkey" -> {
            handlePubkeyCommand(keyManager)
            true
        }
        "trust-gateway" -> {
            if (parts.size < 3) {
                println("${Colors.RED}Usage: trust-gateway <public_key_z85> <gateway_address> [name]${Colors.RESET}")
                return true
            }
            handleTrustGatewayCommand(keyManager, parts[1], parts[2], parts.getOrNull(3))
            true
        }
        "list-gateways" -> {
            handleListGatewaysCommand(keyManager)
            true
        }
        "connect" -> {
            if (parts.size < 2) {
                println("${Colors.RED}Usage: connect <gateway_address>${Colors.RESET}")
                return true
            }
            handleConnectCommand(gatewayProtocol, parts[1])
            true
        }
        "disconnect" -> {
            handleDisconnectCommand(gatewayProtocol)
            true
        }
        "status" -> {
            handleStatusCommand(gatewayProtocol, nodeRegistry)
            true
        }
        "device" -> {
            if (parts.size < 2) {
                println("${Colors.RED}Usage: device <add|remove|list|status|reconnect> [args...]${Colors.RESET}")
                return true
            }
            handleDeviceCommand(parts.drop(1), nodeRegistry)
            true
        }
        "help" -> {
            printHubWelcome()
            true
        }
        "clear" -> {
            clearScreen()
            printHubWelcome()
            true
        }
        "exit", "quit", "q" -> {
            println("${Colors.YELLOW}Goodbye!${Colors.RESET}")
            false
        }
        "" -> true // Empty input, just continue
        else -> {
            println("${Colors.RED}Unknown command: '$input'. Type 'help' for available commands.${Colors.RESET}")
            true
        }
    }
}

private fun handleKeygenCommand(keyManager: KeyManager, nodeId: String?) {
    try {
        if (keyManager.hasNodeKeyPair()) {
            print("${Colors.YELLOW}Keypair already exists. Generate new one? [y/N]: ${Colors.RESET}")
            val response = readlnOrNull()?.lowercase()
            if (response != "y" && response != "yes") {
                println("${Colors.YELLOW}Keeping existing keypair${Colors.RESET}")
                return
            }
        }

        val keyPair = keyManager.generateNodeKeyPair(nodeId)
        println("${Colors.GREEN}✓ Generated new Curve25519 keypair${Colors.RESET}")
        println("${Colors.BLUE}Public key (share with gateway admin):${Colors.RESET}")
        println("${Colors.BOLD}${keyPair.publicKeyZ85()}${Colors.RESET}")

    } catch (e: Exception) {
        println("${Colors.RED}✗ Failed to generate keypair: ${e.message}${Colors.RESET}")
    }
}

private fun handlePubkeyCommand(keyManager: KeyManager) {
    val publicKey = keyManager.getNodePublicKeyZ85()
    if (publicKey != null) {
        println("${Colors.BLUE}Node public key:${Colors.RESET}")
        println("${Colors.BOLD}$publicKey${Colors.RESET}")
    } else {
        println("${Colors.YELLOW}No keypair found. Run 'keygen' to generate one.${Colors.RESET}")
    }
}

private fun handleTrustGatewayCommand(keyManager: KeyManager, publicKeyZ85: String, address: String, name: String?) {
    val success = keyManager.addTrustedGateway(publicKeyZ85, address, name)
    if (success) {
        println("${Colors.GREEN}✓ Added trusted gateway: ${name ?: address}${Colors.RESET}")
    } else {
        println("${Colors.RED}✗ Failed to add gateway: Invalid public key or already exists${Colors.RESET}")
    }
}

private fun handleListGatewaysCommand(keyManager: KeyManager) {
    val gateways = keyManager.listTrustedGateways()
    if (gateways.isEmpty()) {
        println("${Colors.YELLOW}No trusted gateways configured${Colors.RESET}")
        return
    }

    println("${Colors.BLUE}Trusted Gateways:${Colors.RESET}")
    gateways.forEach { gateway ->
        val name = gateway.name ?: "unnamed"
        println("  ${Colors.BOLD}$name${Colors.RESET} - ${gateway.address}")
        println("    Key: ${gateway.publicKeyZ85}")
        println("    Added: ${formatTimestamp(gateway.added)}")
        println()
    }
}

private suspend fun handleConnectCommand(gatewayProtocol: GatewayProtocol, address: String) {
    if (gatewayProtocol.isConnected()) {
        println("${Colors.YELLOW}Already connected to gateway. Disconnect first.${Colors.RESET}")
        return
    }

    println("${Colors.CYAN}Connecting to gateway: $address${Colors.RESET}")
    val success = gatewayProtocol.connect(address)
    
    if (success) {
        println("${Colors.GREEN}✓ Connected to gateway successfully${Colors.RESET}")
    } else {
        println("${Colors.RED}✗ Failed to connect to gateway${Colors.RESET}")
        when (val state = gatewayProtocol.getConnectionState()) {
            is ConnectionState.Error -> println("  Error: ${state.message}")
            else -> println("  Current state: $state")
        }
    }
}

private suspend fun handleDisconnectCommand(gatewayProtocol: GatewayProtocol) {
    if (!gatewayProtocol.isConnected()) {
        println("${Colors.YELLOW}Not connected to any gateway${Colors.RESET}")
        return
    }

    println("${Colors.CYAN}Disconnecting from gateway...${Colors.RESET}")
    gatewayProtocol.disconnect()
    println("${Colors.GREEN}✓ Disconnected from gateway${Colors.RESET}")
}

private suspend fun handleStatusCommand(gatewayProtocol: GatewayProtocol, nodeRegistry: NodeRegistry) {
    println("${Colors.BLUE}Hub Status:${Colors.RESET}")
    
    // Gateway connection status
    val connectionState = gatewayProtocol.getConnectionState()
    val statusColor = when (connectionState) {
        is ConnectionState.Connected -> Colors.GREEN
        is ConnectionState.Error -> Colors.RED
        else -> Colors.YELLOW
    }
    println("  Gateway: $statusColor$connectionState${Colors.RESET}")

    // Node status
    val nodeStatus = nodeRegistry.getNodeStatus()
    println("  Node ID: ${nodeStatus["nodeId"]}")
    println("  Devices: ${nodeStatus["connectedDevices"]}/${nodeStatus["totalDevices"]} connected")
    
    val deviceTypes = nodeStatus["deviceTypes"]
    if (!deviceTypes.isNullOrEmpty()) {
        println("  Types: $deviceTypes")
    }
}

private suspend fun handleDeviceCommand(args: List<String>, nodeRegistry: NodeRegistry) {
    if (args.isEmpty()) {
        println("${Colors.RED}Usage: device <add|remove|list|status|reconnect> [args...]${Colors.RESET}")
        return
    }

    when (args[0].lowercase()) {
        "add" -> {
            if (args.size < 5) {
                println("${Colors.RED}Usage: device add <id> <type> <host> <auth_key> [name]${Colors.RESET}")
                return
            }
            handleDeviceAdd(nodeRegistry, args[1], args[2], args[3], args[4], args.getOrNull(5))
        }
        "remove" -> {
            if (args.size < 2) {
                println("${Colors.RED}Usage: device remove <id>${Colors.RESET}")
                return
            }
            handleDeviceRemove(nodeRegistry, args[1])
        }
        "list" -> {
            handleDeviceList(nodeRegistry)
        }
        "status" -> {
            if (args.size < 2) {
                println("${Colors.RED}Usage: device status <id>${Colors.RESET}")
                return
            }
            handleDeviceStatus(nodeRegistry, args[1])
        }
        "reconnect" -> {
            if (args.size < 3) {
                println("${Colors.RED}Usage: device reconnect <id> <auth_key>${Colors.RESET}")
                return
            }
            handleDeviceReconnect(nodeRegistry, args[1], args[2])
        }
        else -> {
            println("${Colors.RED}Unknown device command: ${args[0]}${Colors.RESET}")
        }
    }
}

private suspend fun handleDeviceAdd(
    nodeRegistry: NodeRegistry, 
    deviceId: String, 
    deviceType: String, 
    host: String, 
    authKey: String, 
    name: String?
) {
    println("${Colors.CYAN}Adding device: $deviceId${Colors.RESET}")
    
    val result = nodeRegistry.addDevice(deviceId, deviceType, host, authKey, name)
    when (result) {
        is DeviceOperationResult.Success -> {
            println("${Colors.GREEN}✓ ${result.message}${Colors.RESET}")
            val connected = result.data["connected"]?.toBoolean() ?: false
            if (connected) {
                println("  Device is connected and ready")
            } else {
                println("  ${Colors.YELLOW}Warning: Device added but not connected${Colors.RESET}")
            }
        }
        is DeviceOperationResult.Error -> {
            println("${Colors.RED}✗ ${result.message}${Colors.RESET}")
        }
    }
}

private suspend fun handleDeviceRemove(nodeRegistry: NodeRegistry, deviceId: String) {
    println("${Colors.CYAN}Removing device: $deviceId${Colors.RESET}")
    
    val result = nodeRegistry.removeDevice(deviceId)
    when (result) {
        is DeviceOperationResult.Success -> {
            println("${Colors.GREEN}✓ ${result.message}${Colors.RESET}")
        }
        is DeviceOperationResult.Error -> {
            println("${Colors.RED}✗ ${result.message}${Colors.RESET}")
        }
    }
}

private suspend fun handleDeviceList(nodeRegistry: NodeRegistry) {
    val devices = nodeRegistry.listDevices()
    if (devices.isEmpty()) {
        println("${Colors.YELLOW}No devices registered${Colors.RESET}")
        return
    }

    println("${Colors.BLUE}Registered Devices:${Colors.RESET}")
    devices.forEach { device ->
        val statusColor = if (device.connected) Colors.GREEN else Colors.RED
        val statusText = if (device.connected) "connected" else "disconnected"
        val name = device.name ?: device.id
        
        println("  ${Colors.BOLD}$name${Colors.RESET} ($statusColor$statusText${Colors.RESET})")
        println("    ID: ${device.id}")
        println("    Type: ${device.type}")
        println("    Host: ${device.host}")
        println("    Last seen: ${formatTimestamp(device.lastSeen)}")
        println()
    }
}

private suspend fun handleDeviceStatus(nodeRegistry: NodeRegistry, deviceId: String) {
    val device = nodeRegistry.getDeviceInfo(deviceId)
    if (device == null) {
        println("${Colors.RED}Device not found: $deviceId${Colors.RESET}")
        return
    }

    val result = nodeRegistry.updateDeviceStatus(deviceId)
    when (result) {
        is DeviceOperationResult.Success -> {
            val statusColor = if (device.connected) Colors.GREEN else Colors.RED
            val statusText = if (device.connected) "connected" else "disconnected"
            
            println("${Colors.BLUE}Device Status: ${device.name ?: device.id}${Colors.RESET}")
            println("  Status: $statusColor$statusText${Colors.RESET}")
            println("  ID: ${device.id}")
            println("  Type: ${device.type}")
            println("  Host: ${device.host}")
            println("  Last seen: ${formatTimestamp(device.lastSeen)}")
            
            val statusChange = result.data["statusChange"]
            if (statusChange != "no change") {
                println("  ${Colors.YELLOW}Status changed: $statusChange${Colors.RESET}")
            }
        }
        is DeviceOperationResult.Error -> {
            println("${Colors.RED}✗ ${result.message}${Colors.RESET}")
        }
    }
}

private suspend fun handleDeviceReconnect(nodeRegistry: NodeRegistry, deviceId: String, authKey: String) {
    println("${Colors.CYAN}Reconnecting device: $deviceId${Colors.RESET}")
    
    val result = nodeRegistry.reconnectDevice(deviceId, authKey)
    when (result) {
        is DeviceOperationResult.Success -> {
            println("${Colors.GREEN}✓ ${result.message}${Colors.RESET}")
        }
        is DeviceOperationResult.Error -> {
            println("${Colors.RED}✗ ${result.message}${Colors.RESET}")
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    if (timestamp == 0L) return "never"
    
    val now = kotlinx.cinterop.memScoped {
        val timespec = kotlinx.cinterop.alloc<platform.posix.timespec>()
        platform.posix.clock_gettime(platform.posix.CLOCK_REALTIME, timespec.ptr)
        timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
    }
    val diffMs = now - timestamp
    val diffSeconds = diffMs / 1000
    val diffMinutes = diffSeconds / 60
    val diffHours = diffMinutes / 60
    val diffDays = diffHours / 24

    return when {
        diffSeconds < 60 -> "${diffSeconds}s ago"
        diffMinutes < 60 -> "${diffMinutes}m ago"
        diffHours < 24 -> "${diffHours}h ago"
        else -> "${diffDays}d ago"
    }
}