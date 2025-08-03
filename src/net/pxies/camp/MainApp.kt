package net.pxies.camp

import net.pxies.camp.core.*
import net.pxies.camp.cli.startCliMode
import net.pxies.camp.daemon.startDaemonMode
import net.pxies.camp.hub.startHubMode
import net.pxies.camp.gateway.startGatewayMode

fun parseArguments(args: Array<String>): ApplicationConfig {
    var mode = ApplicationMode.DAEMON
    var port = 8080
    var debug = false
    var gatewayAddress: String? = null
    var nodeId: String? = null
    var keyStorePath = "./keys"
    
    // Gateway-specific options
    var zmqPort = 5555
    var httpPort = 8080
    var gatewayKeyStorePath = "./gateway-keys"
    var maxConnections = 100
    
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "cli" -> mode = ApplicationMode.CLI
            "daemon" -> mode = ApplicationMode.DAEMON
            "hub" -> mode = ApplicationMode.HUB
            "gateway" -> mode = ApplicationMode.GATEWAY
            "--port", "-p" -> {
                if (i + 1 < args.size) {
                    port = args[++i].toIntOrNull() ?: 8080
                }
            }
            "--gateway", "-g" -> {
                if (i + 1 < args.size) {
                    gatewayAddress = args[++i]
                }
            }
            "--node-id", "-n" -> {
                if (i + 1 < args.size) {
                    nodeId = args[++i]
                }
            }
            "--keys", "-k" -> {
                if (i + 1 < args.size) {
                    keyStorePath = args[++i]
                }
            }
            "--zmq-port" -> {
                if (i + 1 < args.size) {
                    zmqPort = args[++i].toIntOrNull() ?: 5555
                }
            }
            "--http-port" -> {
                if (i + 1 < args.size) {
                    httpPort = args[++i].toIntOrNull() ?: 8080
                }
            }
            "--gateway-keys" -> {
                if (i + 1 < args.size) {
                    gatewayKeyStorePath = args[++i]
                }
            }
            "--max-connections" -> {
                if (i + 1 < args.size) {
                    maxConnections = args[++i].toIntOrNull() ?: 100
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
    
    val hubConfig = if (mode == ApplicationMode.HUB) {
        HubConfig(gatewayAddress, nodeId, keyStorePath)
    } else null
    
    val gatewayConfig = if (mode == ApplicationMode.GATEWAY) {
        GatewayConfig(zmqPort, httpPort, gatewayKeyStorePath, maxConnections)
    } else null
    
    return ApplicationConfig(mode, port, debug, hubConfig, gatewayConfig)
}

fun printUsage() {
    println("""
${Colors.BOLD}${Colors.CYAN}Device Controller Application${Colors.RESET}

${Colors.YELLOW}Usage:${Colors.RESET}
  camp [mode] [options]

${Colors.YELLOW}Modes:${Colors.RESET}
  ${Colors.BOLD}cli${Colors.RESET}               Interactive command-line interface
  ${Colors.BOLD}daemon${Colors.RESET}            Network daemon mode (default)
  ${Colors.BOLD}hub${Colors.RESET}               ZeroMQ hub node with CurveZMQ security
  ${Colors.BOLD}gateway${Colors.RESET}           ZeroMQ gateway server with HTTP API

${Colors.YELLOW}Options:${Colors.RESET}
  ${Colors.BOLD}--port, -p${Colors.RESET} PORT         Port for daemon mode (default: 8080)
  ${Colors.BOLD}--gateway, -g${Colors.RESET} ADDR      Gateway address for hub mode (e.g., tcp://gateway:5555)
  ${Colors.BOLD}--node-id, -n${Colors.RESET} ID        Unique node identifier for hub mode
  ${Colors.BOLD}--keys, -k${Colors.RESET} PATH         Key storage directory for hub mode (default: ./keys)
  ${Colors.BOLD}--zmq-port${Colors.RESET} PORT         ZeroMQ port for gateway mode (default: 5555)
  ${Colors.BOLD}--http-port${Colors.RESET} PORT        HTTP API port for gateway mode (default: 8080)
  ${Colors.BOLD}--gateway-keys${Colors.RESET} PATH     Gateway key storage directory (default: ./gateway-keys)
  ${Colors.BOLD}--max-connections${Colors.RESET} NUM   Maximum hub connections for gateway (default: 100)
  ${Colors.BOLD}--debug, -d${Colors.RESET}             Enable debug mode
  ${Colors.BOLD}--help, -h${Colors.RESET}              Show this help message

${Colors.YELLOW}Examples:${Colors.RESET}
  camp                                    # Start in daemon mode on port 8080
  camp daemon --port 9000                 # Start daemon on port 9000
  camp cli                                # Start interactive CLI
  camp hub --gateway tcp://gw:5555        # Start hub node
  camp hub --node-id node001 --debug      # Start hub with custom node ID
  camp gateway --zmq-port 5555 --http-port 8080  # Start gateway server
  camp gateway --debug                    # Start gateway in debug mode

${Colors.YELLOW}CLI Mode Commands:${Colors.RESET}
  connect <host> <auth_key>   Connect to a device
  disconnect                  Disconnect from current device
  status                      Show connection status
  power, volup, voldown, etc. Device control commands
  help                        Show available commands
  exit                        Exit application

${Colors.YELLOW}Hub Mode Commands:${Colors.RESET}
  keygen                      Generate new Curve25519 keypair
  pubkey                      Display node's public key
  connect <gateway_addr>      Connect to gateway
  disconnect                  Disconnect from gateway
  devices                     List managed devices
  status                      Show hub connection status

${Colors.YELLOW}Gateway Mode:${Colors.RESET}
  Provides ZeroMQ server for hub connections and HTTP API for command forwarding
  HTTP API endpoints:
    GET  /api/v1/gateway/nodes                       - List connected nodes
    GET  /api/v1/gateway/nodes/{node}/devices        - List node devices
    POST /api/v1/gateway/{node}/{device}/{command}   - Execute command
""")
}

fun main(args: Array<String>) {
    val config = parseArguments(args)
    
    when (config.mode) {
        ApplicationMode.CLI -> startCliMode(config)
        ApplicationMode.DAEMON -> startDaemonMode(config)
        ApplicationMode.HUB -> startHubMode(config)
        ApplicationMode.GATEWAY -> startGatewayMode(config)
    }
}

