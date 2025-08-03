package net.pxies.camp.gateway

import kotlinx.coroutines.*
import net.pxies.camp.core.*

class GatewayMode(private val config: ApplicationConfig) {
    private val gatewayConfig = config.gatewayConfig ?: GatewayConfig()
    private lateinit var gatewayServer: GatewayServer
    private lateinit var httpApi: GatewayHttpApi
    private var isRunning = false

    fun start() {
        if (isRunning) {
            println("${Colors.YELLOW}Gateway mode already running${Colors.RESET}")
            return
        }

        try {
            printGatewayWelcome()
            
            if (config.debug) {
                println("${Colors.CYAN}Starting Gateway Mode in debug mode${Colors.RESET}")
                println("  ZMQ Port: ${gatewayConfig.zmqPort}")
                println("  HTTP Port: ${gatewayConfig.httpPort}")
                println("  Key Store: ${gatewayConfig.keyStorePath}")
                println()
            }

            // Initialize gateway server
            gatewayServer = GatewayServer(gatewayConfig, config.debug)
            
            // Initialize HTTP API
            httpApi = GatewayHttpApi(gatewayServer, gatewayConfig, config.debug)
            
            // Start both servers
            println("${Colors.CYAN}Starting ZeroMQ server on port ${gatewayConfig.zmqPort}...${Colors.RESET}")
            gatewayServer.start()
            
            println("${Colors.CYAN}Starting HTTP API on port ${gatewayConfig.httpPort}...${Colors.RESET}")
            
            runBlocking {
                httpApi.start()
                isRunning = true
                
                println("${Colors.GREEN}✓ Gateway ready - accepting hub connections${Colors.RESET}")
                println("${Colors.BLUE}ZeroMQ:${Colors.RESET} tcp://*:${gatewayConfig.zmqPort}")
                println("${Colors.BLUE}HTTP API:${Colors.RESET} http://localhost:${gatewayConfig.httpPort}/api/v1")
                println()
                println("Press Ctrl+C to stop the gateway")
                
                // Keep running until interrupted
                try {
                    while (isRunning) {
                        delay(1000)
                    }
                } catch (e: CancellationException) {
                    println("${Colors.YELLOW}Gateway shutting down...${Colors.RESET}")
                }
            }
            
        } catch (e: Exception) {
            println("${Colors.RED}Failed to start gateway mode: ${e.message}${Colors.RESET}")
            if (config.debug) {
                e.printStackTrace()
            }
            cleanup()
        }
    }

    private fun printGatewayWelcome() {
        println("""
${Colors.BOLD}${Colors.CYAN}╔══════════════════════════════════════╗
║         DEVICE CONTROLLER            ║
║       Gateway Mode - ZeroMQ          ║
╚══════════════════════════════════════╝${Colors.RESET}

${Colors.YELLOW}Gateway Functions:${Colors.RESET}
  • Accept encrypted hub connections via ZeroMQ
  • Provide REST API for device command forwarding
  • Route commands between HTTP clients and hub nodes
  • Monitor hub node status and health

${Colors.YELLOW}API Endpoints:${Colors.RESET}
  ${Colors.BOLD}GET  /api/v1/gateway/nodes${Colors.RESET}                    - List connected nodes
  ${Colors.BOLD}GET  /api/v1/gateway/nodes/{node}/devices${Colors.RESET}      - List node devices  
  ${Colors.BOLD}POST /api/v1/gateway/{node}/{device}/{command}${Colors.RESET} - Execute command
  ${Colors.BOLD}GET  /api/v1/health${Colors.RESET}                          - Gateway health

${Colors.YELLOW}Hub Connection:${Colors.RESET}
  Hubs connect using: ${Colors.BOLD}camp hub --gateway tcp://gateway:${gatewayConfig.zmqPort}${Colors.RESET}

""")
    }

    fun stop() {
        if (!isRunning) return
        
        isRunning = false
        cleanup()
    }

    private fun cleanup() {
        if (config.debug) {
            println("${Colors.YELLOW}[GATEWAY]${Colors.RESET} Cleaning up gateway mode")
        }

        try {
            if (::httpApi.isInitialized) {
                httpApi.stop()
            }
        } catch (e: Exception) {
            if (config.debug) {
                println("${Colors.RED}Error stopping HTTP API: ${e.message}${Colors.RESET}")
            }
        }

        try {
            if (::gatewayServer.isInitialized) {
                gatewayServer.stop()
            }
        } catch (e: Exception) {
            if (config.debug) {
                println("${Colors.RED}Error stopping gateway server: ${e.message}${Colors.RESET}")
            }
        }

        if (config.debug) {
            println("${Colors.YELLOW}[GATEWAY]${Colors.RESET} Cleanup completed")
        }
    }
}

// Entry point function for MainApp.kt
fun startGatewayMode(config: ApplicationConfig) {
    val gatewayMode = GatewayMode(config)
    
    try {
        gatewayMode.start()
    } catch (e: Exception) {
        println("${Colors.RED}Gateway mode failed: ${e.message}${Colors.RESET}")
        gatewayMode.stop()
    }
}