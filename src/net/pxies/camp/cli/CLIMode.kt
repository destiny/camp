package net.pxies.camp.cli

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.pxies.camp.core.*
import net.pxies.camp.device.BraviaRemote
import net.pxies.camp.device.BraviaResponse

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

// Command execution with progress
suspend fun executeWithProgress(command: String, action: suspend () -> BraviaResponse): Boolean {
    showProgress("${Colors.CYAN}Sending $command command...${Colors.RESET}", 800)
    
    return try {
        val response = action()
        when (response) {
            is BraviaResponse.Success -> {
                println("${Colors.GREEN}${Colors.BOLD}✓ Command executed successfully${Colors.RESET}")
                true
            }
            is BraviaResponse.Error -> {
                println("${Colors.RED}${Colors.BOLD}✗ Error: ${response.message}${Colors.RESET}")
                false
            }
        }
    } catch (e: Exception) {
        println("${Colors.RED}${Colors.BOLD}✗ Failed: ${e.message}${Colors.RESET}")
        false
    }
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

${Colors.YELLOW}Device Commands (when connected):${Colors.RESET}
  ${Colors.BOLD}1${Colors.RESET} or ${Colors.BOLD}power${Colors.RESET}    - Toggle device power
  ${Colors.BOLD}2${Colors.RESET} or ${Colors.BOLD}volup${Colors.RESET}    - Volume up
  ${Colors.BOLD}3${Colors.RESET} or ${Colors.BOLD}voldown${Colors.RESET}  - Volume down
  ${Colors.BOLD}4${Colors.RESET} or ${Colors.BOLD}mute${Colors.RESET}     - Toggle mute
  ${Colors.BOLD}5${Colors.RESET} or ${Colors.BOLD}up${Colors.RESET}       - Navigate up
  ${Colors.BOLD}6${Colors.RESET} or ${Colors.BOLD}down${Colors.RESET}     - Navigate down
  ${Colors.BOLD}7${Colors.RESET} or ${Colors.BOLD}left${Colors.RESET}     - Navigate left
  ${Colors.BOLD}8${Colors.RESET} or ${Colors.BOLD}right${Colors.RESET}    - Navigate right
  ${Colors.BOLD}9${Colors.RESET} or ${Colors.BOLD}confirm${Colors.RESET}  - Confirm selection
  
${Colors.YELLOW}General Commands:${Colors.RESET}
  ${Colors.BOLD}help${Colors.RESET}             - Show this help
  ${Colors.BOLD}clear${Colors.RESET}            - Clear screen
  ${Colors.BOLD}exit${Colors.RESET}             - Exit application

""")
}

suspend fun processCliCommand(
    input: String, 
    currentRemote: BraviaRemote?, 
    config: ApplicationConfig,
    updateRemote: (BraviaRemote?) -> Unit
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
                val newRemote = BraviaRemote(host, authKey, config.debug)
                updateRemote(newRemote)
                println("${Colors.GREEN}Connected successfully to $host!${Colors.RESET}")
            } catch (e: Exception) {
                println("${Colors.RED}Failed to connect: ${e.message}${Colors.RESET}")
            }
            true
        }
        "disconnect" -> {
            if (currentRemote != null) {
                updateRemote(null)
                println("${Colors.YELLOW}Disconnected from device${Colors.RESET}")
            } else {
                println("${Colors.YELLOW}No active connection${Colors.RESET}")
            }
            true
        }
        "status" -> {
            if (currentRemote != null) {
                println("${Colors.GREEN}Connected to device${Colors.RESET}")
            } else {
                println("${Colors.YELLOW}Not connected to any device${Colors.RESET}")
            }
            true
        }
        "help" -> {
            printCliWelcome()
            true
        }
        "clear" -> {
            clearScreen()
            printCliWelcome()
            true
        }
        "exit", "quit", "q" -> {
            println("${Colors.YELLOW}Goodbye!${Colors.RESET}")
            false
        }
        "" -> true // Empty input, just continue
        // Device commands (require connection)
        "1", "power", "2", "volup", "3", "voldown", "4", "mute", 
        "5", "up", "6", "down", "7", "left", "8", "right", "9", "confirm" -> {
            if (currentRemote == null) {
                println("${Colors.RED}Not connected to any device. Use 'connect <host> <auth_key>' first.${Colors.RESET}")
                return true
            }
            processDeviceCommand(command, currentRemote)
        }
        else -> {
            println("${Colors.RED}Unknown command: '$input'. Type 'help' for available commands.${Colors.RESET}")
            true
        }
    }
}

suspend fun processDeviceCommand(command: String, remote: BraviaRemote): Boolean {
    return when (command) {
        "1", "power" -> executeWithProgress("power") { remote.triggerPower() }
        "2", "volup" -> executeWithProgress("volume up") { remote.volumeUp() }
        "3", "voldown" -> executeWithProgress("volume down") { remote.volumeDown() }
        "4", "mute" -> executeWithProgress("mute") { remote.mute() }
        "5", "up" -> executeWithProgress("up") { remote.up() }
        "6", "down" -> executeWithProgress("down") { remote.down() }
        "7", "left" -> executeWithProgress("left") { remote.left() }
        "8", "right" -> executeWithProgress("right") { remote.right() }
        "9", "confirm" -> executeWithProgress("confirm") { remote.confirm() }
        else -> {
            println("${Colors.RED}Unknown device command: '$command'${Colors.RESET}")
            true
        }
    }
}

fun startCliMode(config: ApplicationConfig) {
    clearScreen()
    printCliWelcome()
    
    runBlocking {
        var currentRemote: BraviaRemote? = null
        var running = true
        
        while (running) {
            val prompt = if (currentRemote != null) {
                "${Colors.BOLD}${Colors.GREEN}device> ${Colors.RESET}"
            } else {
                "${Colors.BOLD}${Colors.BLUE}camp> ${Colors.RESET}"
            }
            
            print(prompt)
            val input = readlnOrNull() ?: "exit"
            
            if (input.isNotBlank()) {
                running = processCliCommand(input, currentRemote, config) { newRemote ->
                    currentRemote?.close()
                    currentRemote = newRemote
                }
                if (running) println()
            }
        }
        
        currentRemote?.close()
    }
}