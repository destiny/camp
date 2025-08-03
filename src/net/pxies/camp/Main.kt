package net.pxies.camp

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

// ANSI color codes for terminal output
object Colors {
    const val RESET = "\u001B[0m"
    const val RED = "\u001B[31m"
    const val GREEN = "\u001B[32m"
    const val YELLOW = "\u001B[33m"
    const val BLUE = "\u001B[34m"
    const val CYAN = "\u001B[36m"
    const val BOLD = "\u001B[1m"
}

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

fun printWelcome() {
    println("""
${Colors.BOLD}${Colors.CYAN}╔══════════════════════════════════════╗
║          BRAVIA TV REMOTE            ║
║        Interactive Controller        ║
╚══════════════════════════════════════╝${Colors.RESET}

${Colors.YELLOW}Available Commands:${Colors.RESET}
  ${Colors.BOLD}1${Colors.RESET} or ${Colors.BOLD}power${Colors.RESET}    - Toggle TV power
  ${Colors.BOLD}2${Colors.RESET} or ${Colors.BOLD}volup${Colors.RESET}    - Volume up
  ${Colors.BOLD}3${Colors.RESET} or ${Colors.BOLD}voldown${Colors.RESET}  - Volume down
  ${Colors.BOLD}4${Colors.RESET} or ${Colors.BOLD}mute${Colors.RESET}     - Toggle mute
  ${Colors.BOLD}5${Colors.RESET} or ${Colors.BOLD}up${Colors.RESET}       - Navigate up
  ${Colors.BOLD}6${Colors.RESET} or ${Colors.BOLD}down${Colors.RESET}     - Navigate down
  ${Colors.BOLD}7${Colors.RESET} or ${Colors.BOLD}left${Colors.RESET}     - Navigate left
  ${Colors.BOLD}8${Colors.RESET} or ${Colors.BOLD}right${Colors.RESET}    - Navigate right
  ${Colors.BOLD}9${Colors.RESET} or ${Colors.BOLD}confirm${Colors.RESET}  - Confirm selection
  
  ${Colors.BOLD}help${Colors.RESET}             - Show this help
  ${Colors.BOLD}clear${Colors.RESET}            - Clear screen
  ${Colors.BOLD}exit${Colors.RESET}             - Exit application

${Colors.YELLOW}Debug Mode:${Colors.RESET}
  Use ${Colors.BOLD}--debug${Colors.RESET} or ${Colors.BOLD}-d${Colors.RESET} flag to enable verbose request/response logging
  Example: ${Colors.CYAN}camp --debug 192.168.1.100 mykey${Colors.RESET}

""")
}

fun clearScreen() {
    print("\u001B[2J\u001B[H")
}

suspend fun processCommand(input: String, remote: BraviaRemote): Boolean {
    val command = input.trim().lowercase()
    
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
        "help" -> {
            printWelcome()
            true
        }
        "clear" -> {
            clearScreen()
            printWelcome()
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

fun main(args: Array<String>) {
    // Parse command line arguments
    var host = "192.168.50.254"
    var psk = "sba123"
    var debug = false
    
    // Parse arguments
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--debug", "-d" -> debug = true
            "--help", "-h" -> {
                println("""
Usage: camp [options] [host] [psk]

Options:
  --debug, -d    Enable debug/verbose mode (shows request/response details)
  --help, -h     Show this help message

Arguments:
  host           Bravia TV IP address (default: 192.168.50.254)
  psk            Pre-shared key for authentication (default: sba123)

Examples:
  camp                          # Use default host and PSK
  camp 192.168.1.100 mykey      # Use custom host and PSK
  camp --debug 192.168.1.100    # Enable debug mode with custom host
                """.trimIndent())
                return
            }
            else -> {
                if (!args[i].startsWith("-")) {
                    if (host == "192.168.50.254") {
                        host = args[i]
                    } else if (psk == "sba123") {
                        psk = args[i]
                    }
                }
            }
        }
        i++
    }
    
    clearScreen()
    printWelcome()
    
    println("${Colors.BLUE}Connecting to Bravia TV at $host${if (debug) " (debug mode enabled)" else ""}...${Colors.RESET}")
    
    runBlocking {
        val remote = BraviaRemote(host, psk, debug)
        
        try {
            // Test connection
            showProgress("${Colors.CYAN}Testing connection...${Colors.RESET}", 1000)
            println("${Colors.GREEN}Connected successfully!${Colors.RESET}\n")
            
            var running = true
            while (running) {
                print("${Colors.BOLD}${Colors.BLUE}bravia> ${Colors.RESET}")
                val input = readlnOrNull() ?: "exit"
                
                if (input.isNotBlank()) {
                    running = processCommand(input, remote)
                    if (running) println() // Add spacing between commands
                }
            }
        } catch (e: Exception) {
            println("${Colors.RED}Failed to connect: ${e.message}${Colors.RESET}")
        } finally {
            remote.close()
        }
    }
}