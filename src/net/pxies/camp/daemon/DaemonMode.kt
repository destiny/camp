package net.pxies.camp.daemon

import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.datetime.Clock
import net.pxies.camp.core.*

@Serializable
data class HealthResponse(
    val status: String,
    val version: String = "1.0.0",
    val uptime: Long
)

@Serializable
data class ErrorResponse(
    val error: String,
    val message: String
)

class DaemonServer(private val config: ApplicationConfig) {
    private val deviceManager = DeviceManager(config.debug)
    private val startTime = Clock.System.now().toEpochMilliseconds()
    
    private fun Application.configureRouting() {
        routing {
            // Health check endpoint
            get("/health") {
                val uptime = Clock.System.now().toEpochMilliseconds() - startTime
                call.respond(HttpStatusCode.OK, HealthResponse("healthy", uptime = uptime))
            }
            
            // Device control endpoint
            post("/device/control") {
                try {
                    val request = call.receive<DeviceRequest>()
                    
                    if (config.debug) {
                        println("${Colors.CYAN}[DAEMON]${Colors.RESET} Received control request: ${request.command.command} for ${request.targetHost}")
                    }
                    
                    // Create a temporary controller for this request
                    val controller = deviceManager.createController("bravia")
                    
                    try {
                        // Connect to the device
                        val connectResult = controller.connect(request.targetHost, request.authKey)
                        if (connectResult is ControlResult.Error) {
                            call.respond(
                                HttpStatusCode.BadRequest,
                                DeviceResponse(false, connectResult.message)
                            )
                            return@post
                        }
                        
                        // Execute the command
                        val commandResult = controller.executeCommand(request.command)
                        when (commandResult) {
                            is ControlResult.Success -> {
                                call.respond(
                                    HttpStatusCode.OK,
                                    DeviceResponse(true, commandResult.message)
                                )
                            }
                            is ControlResult.Error -> {
                                call.respond(
                                    HttpStatusCode.BadRequest,
                                    DeviceResponse(false, commandResult.message)
                                )
                            }
                        }
                    } finally {
                        controller.close()
                    }
                    
                } catch (e: Exception) {
                    if (config.debug) {
                        println("${Colors.RED}[DAEMON ERROR]${Colors.RESET} ${e.message}")
                    }
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        ErrorResponse("internal_error", e.message ?: "Unknown error")
                    )
                }
            }
            
            // List supported commands
            get("/device/commands") {
                val commands = mapOf(
                    "available_commands" to listOf(
                        mapOf("command" to "power", "description" to "Toggle device power"),
                        mapOf("command" to "volup", "description" to "Volume up"),
                        mapOf("command" to "voldown", "description" to "Volume down"),
                        mapOf("command" to "mute", "description" to "Toggle mute"),
                        mapOf("command" to "up", "description" to "Navigate up"),
                        mapOf("command" to "down", "description" to "Navigate down"),
                        mapOf("command" to "left", "description" to "Navigate left"),
                        mapOf("command" to "right", "description" to "Navigate right"),
                        mapOf("command" to "confirm", "description" to "Confirm selection")
                    )
                )
                call.respond(HttpStatusCode.OK, commands)
            }
            
            // API documentation
            get("/") {
                val apiDocs = """
                    Device Controller Daemon API
                    
                    Available endpoints:
                    GET  /health                 - Health check
                    GET  /device/commands        - List available commands
                    POST /device/control         - Execute device command
                    
                    Example request to /device/control:
                    {
                        "targetHost": "192.168.1.100",
                        "authKey": "your_device_key",
                        "command": {
                            "command": "power",
                            "params": {}
                        }
                    }
                """.trimIndent()
                
                call.respondText(apiDocs, ContentType.Text.Plain)
            }
        }
    }
    
    private fun Application.configureSerialization() {
        install(ContentNegotiation) {
            json()
        }
    }
    
    fun start() {
        println("${Colors.CYAN}Starting Device Controller Daemon on port ${config.port}${Colors.RESET}")
        if (config.debug) {
            println("${Colors.YELLOW}Debug mode enabled${Colors.RESET}")
        }
        
        embeddedServer(CIO, port = config.port) {
            configureSerialization()
            configureRouting()
        }.start(wait = true)
    }
    
    fun stop() {
        deviceManager.closeAll()
    }
}

fun startDaemonMode(config: ApplicationConfig) {
    val server = DaemonServer(config)
    
    try {
        server.start()
    } catch (e: Exception) {
        println("${Colors.RED}Failed to start daemon: ${e.message}${Colors.RESET}")
        server.stop()
    }
}