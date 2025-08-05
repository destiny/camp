package net.pxies.camp.gateway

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
data class GatewayHealthResponse(
    val status: String,
    val version: String = "1.0.0",
    val uptime: Long,
    val connectedNodes: Int,
    val zmqPort: Int,
    val httpPort: Int
)

@Serializable
data class NodeListResponse(
    val nodes: List<NodeInfo>
)

@Serializable
data class NodeInfo(
    val nodeId: String,
    val publicKey: String,
    val lastSeen: Long,
    val deviceCount: Int,
    val status: String = "connected"
)

@Serializable
data class DeviceListResponse(
    val nodeId: String,
    val devices: List<DeviceInfo>
)

@Serializable
data class DeviceInfo(
    val deviceId: String,
    val deviceType: String,
    val host: String,
    val name: String?,
    val connected: Boolean,
    val lastSeen: Long
)

@Serializable
data class CommandRequest(
    val params: Map<String, String> = emptyMap()
)

@Serializable
data class CommandResponse(
    val success: Boolean,
    val message: String,
    val nodeId: String,
    val deviceId: String,
    val command: String,
    val timestamp: Long
)

@Serializable
data class ErrorResponse(
    val error: String,
    val message: String,
    val timestamp: Long = Clock.System.now().toEpochMilliseconds()
)

class GatewayHttpApi(
    private val gatewayServer: GatewayServer,
    private val config: GatewayConfig,
    private val debug: Boolean = false
) {
    private var server: ApplicationEngine? = null
    private val startTime = Clock.System.now().toEpochMilliseconds()

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[HTTP-API]${Colors.RESET} $message")
        }
    }

    private fun Application.configureRouting() {
        routing {
            // API v1 routes
            route("/api/v1") {

                // Health check
                get("/health") {
                    val uptime = Clock.System.now().toEpochMilliseconds() - startTime
                    val connectedNodes = gatewayServer.getConnectedNodes().size

                    call.respond(HttpStatusCode.OK, GatewayHealthResponse(
                        status = "healthy",
                        uptime = uptime,
                        connectedNodes = connectedNodes,
                        zmqPort = config.zmqPort,
                        httpPort = config.httpPort
                    ))
                }

                // Gateway routes
                route("/gateway") {

                    // List connected nodes
                    get("/nodes") {
                        val nodes = gatewayServer.getConnectedNodes().map { connectedNode ->
                            NodeInfo(
                                nodeId = connectedNode.nodeId,
                                publicKey = connectedNode.publicKeyZ85,
                                lastSeen = connectedNode.lastSeen,
                                deviceCount = connectedNode.devices.size
                            )
                        }

                        call.respond(HttpStatusCode.OK, NodeListResponse(nodes))
                    }

                    // List devices on a specific node
                    get("/nodes/{nodeId}/devices") {
                        val nodeId = call.parameters["nodeId"]
                        if (nodeId == null) {
                            call.respond(HttpStatusCode.BadRequest,
                                ErrorResponse("bad_request", "Missing node ID"))
                            return@get
                        }

                        val node = gatewayServer.getNode(nodeId)
                        if (node == null) {
                            call.respond(HttpStatusCode.NotFound,
                                ErrorResponse("node_not_found", "Node not connected: $nodeId"))
                            return@get
                        }

                        val devices = node.devices.values.map { device ->
                            DeviceInfo(
                                deviceId = device.deviceId,
                                deviceType = device.deviceType,
                                host = device.host,
                                name = device.name,
                                connected = device.connected,
                                lastSeen = device.lastSeen
                            )
                        }

                        call.respond(HttpStatusCode.OK, DeviceListResponse(nodeId, devices))
                    }

                    // Execute command on device
                    post("/{nodeId}/{deviceId}/{command}") {
                        val nodeId = call.parameters["nodeId"]
                        val deviceId = call.parameters["deviceId"]
                        val command = call.parameters["command"]

                        if (nodeId == null || deviceId == null || command == null) {
                            call.respond(HttpStatusCode.BadRequest,
                                ErrorResponse("bad_request", "Missing required path parameters"))
                            return@post
                        }

                        // Authenticate user with Bearer token
                        val bearerToken = call.request.header("Authorization")?.removePrefix("Bearer ")
                        if (bearerToken == null) {
                            call.respond(HttpStatusCode.Unauthorized,
                                ErrorResponse("unauthorized", "Missing Bearer token"))
                            return@post
                        }

                        val user = gatewayServer.getUserByBearerToken(bearerToken)
                        if (user == null) {
                            call.respond(HttpStatusCode.Unauthorized,
                                ErrorResponse("unauthorized", "Invalid Bearer token"))
                            return@post
                        }

                        debugLog("Command request from user ${user.userId}: $nodeId/$deviceId/$command")

                        // Find which hub has this device, or use provided nodeId
                        val targetHubId = nodeId
                        
                        // Check if user owns the hub
                        if (!gatewayServer.checkUserHubOwnership(user.userId, targetHubId)) {
                            call.respond(HttpStatusCode.Forbidden,
                                ErrorResponse("forbidden", "User does not own hub $targetHubId"))
                            return@post
                        }

                        // Check if node is connected
                        val node = gatewayServer.getNode(nodeId)
                        if (node == null) {
                            call.respond(HttpStatusCode.NotFound,
                                ErrorResponse("node_not_found", "Node not connected: $nodeId"))
                            return@post
                        }

                        // Check if device exists on the node
                        val device = node.devices[deviceId]
                        if (device == null) {
                            call.respond(HttpStatusCode.NotFound,
                                ErrorResponse("device_not_found", "Device not found on node: $deviceId"))
                            return@post
                        }

                        try {
                            // Parse request body for parameters
                            val commandRequest = try {
                                call.receive<CommandRequest>()
                            } catch (e: Exception) {
                                // If no body or parsing fails, use empty params
                                CommandRequest()
                            }

                            // Create device command
                            val deviceCommand = DeviceCommand(command, commandRequest.params)

                            // Send command to node (simplified - no correlation)
                            val success = gatewayServer.sendCommandToNode(nodeId, deviceId, deviceCommand)

                            if (success) {
                                // Command was sent successfully
                                call.respond(HttpStatusCode.OK, CommandResponse(
                                    success = true,
                                    message = "Command sent successfully",
                                    nodeId = nodeId,
                                    deviceId = deviceId,
                                    command = command,
                                    timestamp = Clock.System.now().toEpochMilliseconds()
                                ))
                            } else {
                                call.respond(HttpStatusCode.InternalServerError,
                                    ErrorResponse("send_failed", "Failed to send command to node"))
                            }

                        } catch (e: Exception) {
                            debugLog("Error processing command: ${e.message}")
                            call.respond(HttpStatusCode.InternalServerError,
                                ErrorResponse("internal_error", e.message ?: "Unknown error"))
                        }
                    }
                }

                // User management routes
                route("/users") {
                    
                    // Get user's owned hubs and devices
                    get("/me/hubs") {
                        val bearerToken = call.request.header("Authorization")?.removePrefix("Bearer ")
                        if (bearerToken == null) {
                            call.respond(HttpStatusCode.Unauthorized,
                                ErrorResponse("unauthorized", "Missing Bearer token"))
                            return@get
                        }

                        val user = gatewayServer.getUserByBearerToken(bearerToken)
                        if (user == null) {
                            call.respond(HttpStatusCode.Unauthorized,
                                ErrorResponse("unauthorized", "Invalid Bearer token"))
                            return@get
                        }

                        val ownedHubs = gatewayServer.getUserOwnedHubs(user.userId)
                        val hubsList = ownedHubs.mapNotNull { hubId ->
                            val node = gatewayServer.getNode(hubId)
                            if (node != null) {
                                mapOf(
                                    "hubId" to hubId,
                                    "connected" to true,
                                    "deviceCount" to node.devices.size,
                                    "devices" to node.devices.values.map { device ->
                                        mapOf(
                                            "deviceId" to device.deviceId,
                                            "deviceType" to device.deviceType,
                                            "host" to device.host,
                                            "name" to (device.name ?: ""),
                                            "connected" to device.connected
                                        )
                                    }
                                )
                            } else {
                                mapOf(
                                    "hubId" to hubId,
                                    "connected" to false,
                                    "deviceCount" to 0,
                                    "devices" to emptyList<Map<String, Any>>()
                                )
                            }
                        }

                        call.respond(HttpStatusCode.OK, mapOf(
                            "userId" to user.userId,
                            "ownedHubs" to hubsList
                        ))
                    }

                    // Assign hub to user (admin only)
                    post("/{userId}/hubs") {
                        val targetUserId = call.parameters["userId"]
                        if (targetUserId == null) {
                            call.respond(HttpStatusCode.BadRequest,
                                ErrorResponse("bad_request", "Missing user ID"))
                            return@post
                        }

                        // Admin authentication
                        val bearerToken = call.request.header("Authorization")?.removePrefix("Bearer ")
                        if (bearerToken == null) {
                            call.respond(HttpStatusCode.Unauthorized,
                                ErrorResponse("unauthorized", "Missing Bearer token"))
                            return@post
                        }

                        val adminUser = gatewayServer.getUserByBearerToken(bearerToken)
                        // For now, check if it's the admin user by ID (in real implementation, you'd have proper admin flags)
                        if (adminUser == null || adminUser.userId != "admin") {
                            call.respond(HttpStatusCode.Forbidden,
                                ErrorResponse("forbidden", "Admin privileges required"))
                            return@post
                        }

                        try {
                            val assignRequest = call.receive<Map<String, Any>>()
                            val hubId = assignRequest["hubId"] as? String

                            if (hubId == null) {
                                call.respond(HttpStatusCode.BadRequest,
                                    ErrorResponse("bad_request", "Missing hubId"))
                                return@post
                            }

                            val success = gatewayServer.assignHubToUser(targetUserId, hubId)
                            if (success) {
                                call.respond(HttpStatusCode.OK, mapOf(
                                    "success" to true,
                                    "message" to "Hub $hubId assigned to user $targetUserId"
                                ))
                            } else {
                                call.respond(HttpStatusCode.NotFound,
                                    ErrorResponse("user_not_found", "User $targetUserId not found"))
                            }

                        } catch (e: Exception) {
                            call.respond(HttpStatusCode.BadRequest,
                                ErrorResponse("bad_request", "Invalid request body"))
                        }
                    }
                }


            }

            // Root endpoint with API documentation
            get("/") {
                val apiDocs = """
                    Device Controller Gateway API v1 (Simplified)

                    Base URL: /api/v1
                    
                    Authentication: Use Bearer token in Authorization header: 'Authorization: Bearer <token>'
                    Default Bearer tokens for testing:
                    - Admin: admin-bearer-token-12345
                    - User1: user1-bearer-token-67890

                    Available endpoints:
                    GET  /api/v1/health                              - Gateway health status
                    GET  /api/v1/gateway/nodes                       - List connected hub nodes
                    GET  /api/v1/gateway/nodes/{nodeId}/devices      - List devices on node
                    POST /api/v1/gateway/{nodeId}/{deviceId}/{command} - Execute device command (requires auth)
                    GET  /api/v1/users/me/hubs                       - Get user's owned hubs and devices
                    POST /api/v1/users/{userId}/hubs                 - Assign hub to user (admin only)

                    Command execution example:
                    POST /api/v1/gateway/living-room/tv01/power
                    Authorization: Bearer user1-bearer-token-67890
                    Content-Type: application/json
                    {
                        "params": {
                            "level": "50"
                        }
                    }

                    Hub assignment example:
                    POST /api/v1/users/user1/hubs
                    Authorization: Bearer admin-bearer-token-12345
                    Content-Type: application/json
                    {
                        "hubId": "living-room"
                    }

                    Response:
                    {
                        "success": true,
                        "message": "Command sent successfully",
                        "nodeId": "living-room",
                        "deviceId": "tv01",
                        "command": "power",
                        "timestamp": 1640995200000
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

    suspend fun start() {
        if (server != null) {
            debugLog("HTTP API already running")
            return
        }

        debugLog("Starting HTTP API on port ${config.httpPort}")

        server = embeddedServer(CIO, port = config.httpPort) {
            configureSerialization()
            configureRouting()
        }

        server!!.start(wait = false)
        debugLog("HTTP API started successfully")
    }

    fun stop() {
        server?.let {
            debugLog("Stopping HTTP API")
            it.stop(1000, 2000)
            server = null
        }
    }
}
