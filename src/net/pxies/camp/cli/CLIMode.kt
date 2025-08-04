package net.pxies.camp.cli

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.pxies.camp.core.*
import net.pxies.camp.device.BraviaDevice
import net.pxies.camp.device.BraviaResponse
import kotlinx.coroutines.launch

// Progress bar utility
suspend fun showProgress(message: String, durationMs: Long = 1500) {
    val steps = 20
    val stepDuration = durationMs / steps
    
    print("$message [")
    repeat(steps) { step ->
        delay(stepDuration)
        print("█")
    }
    println("] ${Colors.GREEN}✓${Colors.RESET}")
}

fun printCliWelcome() {
    println("""
${Colors.BOLD}${Colors.CYAN}╔══════════════════════════════════════╗
║         DEVICE CONTROLLER            ║
║        Interactive CLI Mode          ║
╚══════════════════════════════════════╝${Colors.RESET}

${Colors.YELLOW}Connection Commands:${Colors.RESET}
  ${Colors.BOLD}connect <host> <auth_key>${Colors.RESET} - Connect to a device
  ${Colors.BOLD}disconnect${Colors.RESET}               - Disconnect from current device
  ${Colors.BOLD}status${Colors.RESET}                   - Show connection status

${Colors.YELLOW}Navigation Commands:${Colors.RESET}
  ${Colors.BOLD}5${Colors.RESET} or ${Colors.BOLD}up${Colors.RESET}        - Navigate up
  ${Colors.BOLD}6${Colors.RESET} or ${Colors.BOLD}down${Colors.RESET}      - Navigate down
  ${Colors.BOLD}7${Colors.RESET} or ${Colors.BOLD}left${Colors.RESET}      - Navigate left
  ${Colors.BOLD}8${Colors.RESET} or ${Colors.BOLD}right${Colors.RESET}     - Navigate right
  ${Colors.BOLD}9${Colors.RESET} or ${Colors.BOLD}confirm${Colors.RESET}   - Confirm selection
  ${Colors.BOLD}back${Colors.RESET}                    - Go back
  ${Colors.BOLD}home${Colors.RESET}                    - Go to home screen
  ${Colors.BOLD}exit${Colors.RESET}                    - Exit current app

${Colors.YELLOW}Power & Volume:${Colors.RESET}
  ${Colors.BOLD}1${Colors.RESET} or ${Colors.BOLD}power${Colors.RESET}     - Toggle device power
  ${Colors.BOLD}2${Colors.RESET} or ${Colors.BOLD}volup${Colors.RESET}     - Volume up
  ${Colors.BOLD}3${Colors.RESET} or ${Colors.BOLD}voldown${Colors.RESET}   - Volume down
  ${Colors.BOLD}4${Colors.RESET} or ${Colors.BOLD}mute${Colors.RESET}      - Toggle mute

${Colors.YELLOW}Numbers:${Colors.RESET}
  ${Colors.BOLD}0-9${Colors.RESET}                     - Number buttons

${Colors.YELLOW}Apps & Colors:${Colors.RESET}
  ${Colors.BOLD}netflix${Colors.RESET}                 - Open Netflix
  ${Colors.BOLD}youtube${Colors.RESET}                 - Open YouTube
  ${Colors.BOLD}red${Colors.RESET}, ${Colors.BOLD}green${Colors.RESET}, ${Colors.BOLD}yellow${Colors.RESET}, ${Colors.BOLD}blue${Colors.RESET} - Color buttons

${Colors.YELLOW}General Commands:${Colors.RESET}
  ${Colors.BOLD}help${Colors.RESET}                    - Show this help
  ${Colors.BOLD}clear${Colors.RESET}                   - Clear screen
  ${Colors.BOLD}quit${Colors.RESET}                    - Exit application

""")
}

suspend fun processCliCommand(
    input: String,
    connectedDevice: Device?,
    config: ApplicationConfig,
    updateDevice: (Device?) -> Unit
): Boolean {
    val parts = input.trim().split(" ")
    val command = parts[0].lowercase()
    
    return when (command) {
        "connect" -> {
            if (parts.size < 3) {
                println("${Colors.RED}Usage: connect <host> <auth_key>${Colors.RESET}")
                return true
            }
            
            val host = parts[1]
            val authKey = parts[2]
            
            try {
                showProgress("${Colors.CYAN}Connecting to device at $host...${Colors.RESET}", 1000)
                val device = BraviaDevice(
                    id = "cli-device",
                    name = "CLI Connected Device",
                    host = host,
                    authKey = authKey,
                    tags = listOf("cli"),
                    debug = config.debug
                )
                
                if (device.connect()) {
                    updateDevice(device)
                    println("${Colors.GREEN}✓ Connected to device at $host${Colors.RESET}")
                } else {
                    println("${Colors.RED}✗ Failed to connect to device${Colors.RESET}")
                }
            } catch (e: Exception) {
                println("${Colors.RED}Connection failed: ${e.message}${Colors.RESET}")
            }
            true
        }
        "disconnect" -> {
            if (connectedDevice != null) {
                connectedDevice.disconnect()
                updateDevice(null)
                println("${Colors.YELLOW}Disconnected from device${Colors.RESET}")
            } else {
                println("${Colors.YELLOW}No active connection${Colors.RESET}")
            }
            true
        }
        "status" -> {
            if (connectedDevice != null) {
                println("${Colors.GREEN}✓ Device connected: ${connectedDevice.name}${Colors.RESET}")
            } else {
                println("${Colors.YELLOW}No device connected${Colors.RESET}")
            }
            true
        }
        
        // Navigation commands (fire-and-forget)
        "up", "5" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("up"))
                println("${Colors.CYAN}↑ Up${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "down", "6" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("down"))
                println("${Colors.CYAN}↓ Down${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "left", "7" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("left"))
                println("${Colors.CYAN}← Left${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "right", "8" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("right"))
                println("${Colors.CYAN}→ Right${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "confirm", "9" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("confirm"))
                println("${Colors.CYAN}✓ Confirm${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        
        // NEW COMMANDS
        "back" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("back"))
                println("${Colors.CYAN}← Back${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "home" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("home"))
                println("${Colors.CYAN}🏠 Home${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "exit" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("exit"))
                println("${Colors.CYAN}❌ Exit App${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        
        // Power & Volume
        "power", "1" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("power"))
                println("${Colors.CYAN}⚡ Power${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "volup", "2" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("volup"))
                println("${Colors.CYAN}🔊+ Volume Up${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "voldown", "3" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("voldown"))
                println("${Colors.CYAN}🔉- Volume Down${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "mute", "4" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("mute"))
                println("${Colors.CYAN}🔇 Mute${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        
        // Numbers
        "0" -> { connectedDevice?.process(DeviceMessage("0"))?.let { println("${Colors.CYAN}0${Colors.RESET}") }; true }
        "1" -> { connectedDevice?.process(DeviceMessage("1"))?.let { println("${Colors.CYAN}1${Colors.RESET}") }; true }
        "2" -> { connectedDevice?.process(DeviceMessage("2"))?.let { println("${Colors.CYAN}2${Colors.RESET}") }; true }
        "3" -> { connectedDevice?.process(DeviceMessage("3"))?.let { println("${Colors.CYAN}3${Colors.RESET}") }; true }
        "4" -> { connectedDevice?.process(DeviceMessage("4"))?.let { println("${Colors.CYAN}4${Colors.RESET}") }; true }
        "5" -> { connectedDevice?.process(DeviceMessage("5"))?.let { println("${Colors.CYAN}5${Colors.RESET}") }; true }
        "6" -> { connectedDevice?.process(DeviceMessage("6"))?.let { println("${Colors.CYAN}6${Colors.RESET}") }; true }
        "7" -> { connectedDevice?.process(DeviceMessage("7"))?.let { println("${Colors.CYAN}7${Colors.RESET}") }; true }
        "8" -> { connectedDevice?.process(DeviceMessage("8"))?.let { println("${Colors.CYAN}8${Colors.RESET}") }; true }
        "9" -> { connectedDevice?.process(DeviceMessage("9"))?.let { println("${Colors.CYAN}9${Colors.RESET}") }; true }
        
        // Apps
        "netflix" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("netflix"))
                println("${Colors.RED}📺 Netflix${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "youtube" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("youtube"))
                println("${Colors.RED}📺 YouTube${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        
        // Color buttons
        "red" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("red"))
                println("${Colors.RED}🔴 Red${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "green" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("green"))
                println("${Colors.GREEN}🟢 Green${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "yellow" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("yellow"))
                println("${Colors.YELLOW}🟡 Yellow${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        "blue" -> {
            connectedDevice?.let {
                it.process(DeviceMessage("blue"))
                println("${Colors.BLUE}🔵 Blue${Colors.RESET}")
            } ?: println("${Colors.RED}No device connected${Colors.RESET}")
            true
        }
        
        // System commands
        "help" -> {
            printCliWelcome()
            true
        }
        "clear" -> {
            clearScreen()
            printCliWelcome()
            true
        }
        "quit", "q" -> {
            println("${Colors.YELLOW}Goodbye!${Colors.RESET}")
            false
        }
        "" -> true // Empty input
        
        else -> {
            println("${Colors.RED}Unknown command: '$command'. Type 'help' for available commands.${Colors.RESET}")
            true
        }
    }
}

fun startCliMode(config: ApplicationConfig) {
    clearScreen()
    printCliWelcome()
    
    runBlocking {
        var connectedDevice: Device? = null
        var running = true
        
        while (running) {
            val prompt = if (connectedDevice != null) {
                "${Colors.BOLD}${Colors.GREEN}device> ${Colors.RESET}"
            } else {
                "${Colors.BOLD}${Colors.BLUE}camp> ${Colors.RESET}"
            }
            
            print(prompt)
            val input = readlnOrNull() ?: "quit"
            
            if (input.isNotBlank()) {
                running = processCliCommand(input, connectedDevice, config) { newDevice ->
                    connectedDevice?.close()
                    connectedDevice = newDevice
                }
                if (running) println()
            }
        }
        
        connectedDevice?.close()
    }
}