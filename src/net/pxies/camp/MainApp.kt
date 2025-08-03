package net.pxies.camp

import net.pxies.camp.core.*
import net.pxies.camp.cli.startCliMode
import net.pxies.camp.daemon.startDaemonMode

fun parseArguments(args: Array<String>): ApplicationConfig {
    var mode = ApplicationMode.DAEMON
    var port = 8080
    var debug = false
    
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "cli" -> mode = ApplicationMode.CLI
            "daemon" -> mode = ApplicationMode.DAEMON
            "--port", "-p" -> {
                if (i + 1 < args.size) {
                    port = args[++i].toIntOrNull() ?: 8080
                }
            }
            "--debug", "-d" -> debug = true
            "--help", "-h" -> {
                printUsage()
                kotlin.system.exitProcess(0)
            }
        }
        i++
    }
    
    return ApplicationConfig(mode, port, debug)
}

fun printUsage() {
    println("""
${Colors.BOLD}${Colors.CYAN}Device Controller Application${Colors.RESET}

${Colors.YELLOW}Usage:${Colors.RESET}
  camp [mode] [options]

${Colors.YELLOW}Modes:${Colors.RESET}
  ${Colors.BOLD}cli${Colors.RESET}               Interactive command-line interface
  ${Colors.BOLD}daemon${Colors.RESET}            Network daemon mode (default)

${Colors.YELLOW}Options:${Colors.RESET}
  ${Colors.BOLD}--port, -p${Colors.RESET} PORT   Port for daemon mode (default: 8080)
  ${Colors.BOLD}--debug, -d${Colors.RESET}       Enable debug mode
  ${Colors.BOLD}--help, -h${Colors.RESET}        Show this help message

${Colors.YELLOW}Examples:${Colors.RESET}
  camp                    # Start in daemon mode on port 8080
  camp daemon --port 9000 # Start daemon on port 9000
  camp cli                # Start interactive CLI
  camp cli --debug        # Start CLI with debug logging

${Colors.YELLOW}CLI Mode Commands:${Colors.RESET}
  connect <host> <auth_key>   Connect to a device
  disconnect                  Disconnect from current device
  status                      Show connection status
  power, volup, voldown, etc. Device control commands
  help                        Show available commands
  exit                        Exit application
""")
}

fun main(args: Array<String>) {
    val config = parseArguments(args)
    
    when (config.mode) {
        ApplicationMode.CLI -> startCliMode(config)
        ApplicationMode.DAEMON -> startDaemonMode(config)
    }
}