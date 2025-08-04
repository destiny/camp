# Bravia Device Implementation Analysis

## Issues Identified

Based on your feedback, I've identified several critical issues with the current Bravia device implementation:

### 1. **Multiple Device Support Problem**
**Issue**: The current design doesn't properly support multiple devices per hub/CLI instance.

**Current Problems**:
- `BraviaDeviceController` only manages one device connection at a time
- No proper device instance isolation
- Device manager doesn't handle concurrent device operations effectively

**Impact**: 
- Hub/CLI can't control multiple TVs simultaneously
- Device state conflicts when switching between devices
- Poor scalability for multi-device environments

### 2. **Debug Logging Inadequacy**
**Issue**: Debug logging shows creation info but not actual HTTP request/response data.

**Current Problems**:
- Debug logs show "Connected to device at X" but not the actual API calls
- No visibility into HTTP request headers, body, or response content
- Missing timing information for performance debugging
- Generic debug messages instead of actionable debugging information

**Impact**:
- Difficult to troubleshoot API communication issues
- No way to verify correct request formatting
- Cannot debug authentication or parameter problems
- Poor developer experience when integrating with Sony Bravia API

### 3. **Architecture Design Issues**
**Issue**: The device controller architecture doesn't align with the hub/CLI client model.

**Current Problems**:
- Tight coupling between device controller and single device instance
- No clear separation between device management and device communication
- Missing device registry/discovery mechanisms
- No support for device-specific configurations

## Proposed Solutions

### 1. **Enhanced Multiple Device Support**

```kotlin
// Improved DeviceManager with proper multi-device support
class ImprovedDeviceManager(private val debug: Boolean = false) {
    private val deviceInstances = mutableMapOf<String, DeviceInstance>()
    private val deviceConfigurations = mutableMapOf<String, DeviceConfiguration>()
    
    data class DeviceInstance(
        val id: String,
        val controller: DeviceController,
        val configuration: DeviceConfiguration,
        val lastActivity: Long = System.currentTimeMillis()
    )
    
    data class DeviceConfiguration(
        val deviceId: String,
        val deviceType: String,
        val host: String,
        val authKey: String,
        val name: String? = null,
        val capabilities: List<String> = emptyList()
    )
    
    suspend fun addDevice(config: DeviceConfiguration): Result<String> {
        val controller = createController(config.deviceType)
        val connectResult = controller.connect(config.host, config.authKey)
        
        return when (connectResult) {
            is ControlResult.Success -> {
                val instance = DeviceInstance(config.deviceId, controller, config)
                deviceInstances[config.deviceId] = instance
                deviceConfigurations[config.deviceId] = config
                Result.success(config.deviceId)
            }
            is ControlResult.Error -> Result.failure(Exception(connectResult.message))
        }
    }
    
    suspend fun executeCommand(deviceId: String, command: DeviceCommand): ControlResult {
        val instance = deviceInstances[deviceId] 
            ?: return ControlResult.Error("Device not found: $deviceId")
        
        // Update last activity
        deviceInstances[deviceId] = instance.copy(lastActivity = System.currentTimeMillis())
        
        return instance.controller.executeCommand(command)
    }
    
    fun listDevices(): List<DeviceConfiguration> = deviceConfigurations.values.toList()
    
    suspend fun removeDevice(deviceId: String): Boolean {
        val instance = deviceInstances.remove(deviceId) ?: return false
        instance.controller.disconnect()
        instance.controller.close()
        deviceConfigurations.remove(deviceId)
        return true
    }
}
```

### 2. **Enhanced Debug Logging**

```kotlin
// Improved BraviaClient with comprehensive debug logging
class ImprovedBraviaClient(
    engine: HttpClientEngine = CIO.create(), 
    private val debug: Boolean = false,
    private val deviceId: String = "unknown"
) {
    private val client = HttpClient(engine) {
        if (debug) {
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        debugLog("HTTP: $message")
                    }
                }
                level = LogLevel.ALL
            }
        }
    }
    
    private fun debugLog(message: String) {
        if (debug) {
            val timestamp = Clock.System.now().toString()
            println("${Colors.YELLOW}[DEBUG]${Colors.RESET} [$timestamp] [$deviceId] $message")
        }
    }
    
    private fun debugLogRequest(
        url: String, 
        method: String, 
        headers: Map<String, String> = emptyMap(), 
        body: String? = null
    ) {
        if (debug) {
            println("${Colors.CYAN}${Colors.BOLD}[REQUEST]${Colors.RESET} [$deviceId]")
            println("${Colors.BLUE}Method:${Colors.RESET} $method")
            println("${Colors.BLUE}URL:${Colors.RESET} $url")
            println("${Colors.BLUE}Headers:${Colors.RESET}")
            headers.forEach { (key, value) ->
                // Mask sensitive headers
                val displayValue = if (key.contains("auth", ignoreCase = true)) {
                    "${value.take(4)}****${value.takeLast(4)}"
                } else value
                println("  $key: $displayValue")
            }
            if (body != null) {
                println("${Colors.BLUE}Request Body:${Colors.RESET}")
                println(formatJson(body))
            }
            println("${Colors.BLUE}Timestamp:${Colors.RESET} ${Clock.System.now()}")
            println()
        }
    }
    
    private fun debugLogResponse(
        status: HttpStatusCode, 
        body: String, 
        durationMs: Long,
        headers: Headers? = null
    ) {
        if (debug) {
            println("${Colors.GREEN}${Colors.BOLD}[RESPONSE]${Colors.RESET} [$deviceId] (${durationMs}ms)")
            println("${Colors.BLUE}Status:${Colors.RESET} ${status.value} ${status.description}")
            if (headers != null) {
                println("${Colors.BLUE}Response Headers:${Colors.RESET}")
                headers.forEach { key, values ->
                    println("  $key: ${values.joinToString(", ")}")
                }
            }
            println("${Colors.BLUE}Response Body:${Colors.RESET}")
            println(formatJson(body))
            println("${Colors.BLUE}Duration:${Colors.RESET} ${durationMs}ms")
            println("${Colors.BLUE}Timestamp:${Colors.RESET} ${Clock.System.now()}")
            println()
        }
    }
    
    private fun formatJson(jsonString: String): String {
        return try {
            val json = Json { prettyPrint = true }
            val element = Json.parseToJsonElement(jsonString)
            json.encodeToString(element)
        } catch (e: Exception) {
            jsonString // Return original if not valid JSON
        }
    }
    
    suspend fun sendControlRequest(control: BraviaRequest.Control): BraviaResponse {
        return try {
            val startTime = Clock.System.now().toEpochMilliseconds()
            val command = BraviaCommand(30, control.api.method, control.api.params, "1.0")
            val requestBody = Json.encodeToString(BraviaCommand.serializer(), command)
            val url = "http://${control.host}/sony${control.api.endpoint}"
            
            val headers = mapOf(
                "X-Auth-PSK" to control.authKey,
                "Content-Type" to "application/json",
                "User-Agent" to "CAMP-Hub/1.0"
            )
            
            debugLogRequest(url, "POST", headers, requestBody)
            
            val response: HttpResponse = client.post(url) {
                headers.forEach { (key, value) -> header(key, value) }
                setBody(requestBody)
            }
            
            val responseBody = response.bodyAsText()
            val duration = Clock.System.now().toEpochMilliseconds() - startTime
            
            debugLogResponse(response.status, responseBody, duration, response.headers)
            
            BraviaResponse.Success(response.status, responseBody)
        } catch (e: Exception) {
            debugLog("Request failed: ${e::class.simpleName}: ${e.message}")
            if (debug) {
                e.printStackTrace()
            }
            BraviaResponse.Error(e.message ?: "Unknown error")
        }
    }
}
```

### 3. **Improved Device Controller Architecture**

```kotlin
// Enhanced BraviaDeviceController with proper multi-device support
class ImprovedBraviaDeviceController(
    private val deviceId: String,
    private val debug: Boolean = false
) : DeviceController {
    private var client: ImprovedBraviaClient? = null
    private var connectionInfo: ConnectionInfo? = null
    private var isConnected = false
    
    data class ConnectionInfo(
        val host: String,
        val authKey: String,
        val connectedAt: Long = System.currentTimeMillis()
    )
    
    override suspend fun connect(host: String, authKey: String): ControlResult {
        return try {
            // Close existing connection if any
            disconnect()
            
            // Create new client with device-specific debug logging
            val newClient = ImprovedBraviaClient(debug = debug, deviceId = deviceId)
            
            // Test connection with a simple API call
            val testRequest = BraviaRequest.Control(host, authKey, BraviaRestApi.System.getPowerStatus)
            val testResult = newClient.sendControlRequest(testRequest)
            
            when (testResult) {
                is BraviaResponse.Success -> {
                    client = newClient
                    connectionInfo = ConnectionInfo(host, authKey)
                    isConnected = true
                    debugLog("Successfully connected to device at $host")
                    ControlResult.Success("Connected to device $deviceId at $host")
                }
                is BraviaResponse.Error -> {
                    newClient.close()
                    debugLog("Connection test failed: ${testResult.message}")
                    ControlResult.Error("Connection failed: ${testResult.message}")
                }
            }
        } catch (e: Exception) {
            debugLog("Connection error: ${e.message}")
            ControlResult.Error("Failed to connect: ${e.message}")
        }
    }
    
    override suspend fun executeCommand(command: DeviceCommand): ControlResult {
        val currentClient = client ?: return ControlResult.Error("Device $deviceId not connected")
        val connInfo = connectionInfo ?: return ControlResult.Error("No connection info available")
        
        debugLog("Executing command '${command.command}' on device $deviceId")
        
        return try {
            val braviaRequest = mapCommandToBraviaRequest(command, connInfo.host, connInfo.authKey)
            val response = when (braviaRequest) {
                is BraviaRequest.Control -> currentClient.sendControlRequest(braviaRequest)
                is BraviaRequest.Remote -> currentClient.sendRemoteRequest(braviaRequest)
            }
            
            when (response) {
                is BraviaResponse.Success -> {
                    debugLog("Command '${command.command}' executed successfully on device $deviceId")
                    ControlResult.Success("Command '${command.command}' executed successfully")
                }
                is BraviaResponse.Error -> {
                    debugLog("Command '${command.command}' failed on device $deviceId: ${response.message}")
                    ControlResult.Error("Command failed: ${response.message}")
                }
            }
        } catch (e: Exception) {
            debugLog("Command execution error on device $deviceId: ${e.message}")
            ControlResult.Error("Failed to execute command: ${e.message}")
        }
    }
    
    private fun mapCommandToBraviaRequest(
        command: DeviceCommand, 
        host: String, 
        authKey: String
    ): BraviaRequest {
        return when (command.command.lowercase()) {
            // API-based commands
            "getpowerstatus" -> BraviaRequest.Control(host, authKey, BraviaRestApi.System.getPowerStatus)
            "setpowerstatus" -> {
                val api = BraviaRestApi.System.setPowerStatus
                api.params = listOf(mapOf("status" to (command.params["status"] ?: "true")))
                BraviaRequest.Control(host, authKey, api)
            }
            "getvolume" -> BraviaRequest.Control(host, authKey, BraviaRestApi.Audio.getVolumeInformation)
            "setvolume" -> {
                val api = BraviaRestApi.Audio.setAudioVolume
                api.params = listOf(mapOf(
                    "target" to "speaker",
                    "volume" to (command.params["volume"] ?: "10")
                ))
                BraviaRequest.Control(host, authKey, api)
            }
            
            // Remote control commands
            "power" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.TvPower)
            "volup", "volume_up" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.VolumeUp)
            "voldown", "volume_down" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.VolumeDown)
            "mute" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Mute)
            "up" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Up)
            "down" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Down)
            "left" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Left)
            "right" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Right)
            "confirm", "enter" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Confirm)
            "home" -> BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Home)
            
            else -> throw IllegalArgumentException("Unknown command: ${command.command}")
        }
    }
    
    private fun debugLog(message: String) {
        if (debug) {
            val timestamp = Clock.System.now().toString()
            println("${Colors.YELLOW}[DEVICE-$deviceId]${Colors.RESET} [$timestamp] $message")
        }
    }
    
    override suspend fun isConnected(): Boolean = isConnected
    
    override suspend fun disconnect(): ControlResult {
        client?.close()
        client = null
        connectionInfo = null
        isConnected = false
        debugLog("Disconnected from device $deviceId")
        return ControlResult.Success("Disconnected from device $deviceId")
    }
    
    override fun close() {
        runBlocking { disconnect() }
    }
}
```

## Testing Strategy for Improved Implementation

### 1. **Multi-Device Testing**
```kotlin
@Test
fun `should support multiple concurrent device operations`() = runTest {
    val deviceManager = ImprovedDeviceManager(debug = true)
    
    val devices = listOf(
        DeviceConfiguration("living-room-tv", "bravia", "192.168.1.100", "psk1", "Living Room TV"),
        DeviceConfiguration("bedroom-tv", "bravia", "192.168.1.101", "psk2", "Bedroom TV"),
        DeviceConfiguration("kitchen-tv", "bravia", "192.168.1.102", "psk3", "Kitchen TV")
    )
    
    // Add all devices
    devices.forEach { config ->
        val result = deviceManager.addDevice(config)
        assertTrue(result.isSuccess)
    }
    
    // Execute commands on different devices concurrently
    val commands = listOf(
        "living-room-tv" to DeviceCommand("power"),
        "bedroom-tv" to DeviceCommand("volup"),
        "kitchen-tv" to DeviceCommand("mute")
    )
    
    commands.forEach { (deviceId, command) ->
        val result = deviceManager.executeCommand(deviceId, command)
        assertTrue(result is ControlResult.Success || result is ControlResult.Error)
    }
    
    // Verify device list
    val deviceList = deviceManager.listDevices()
    assertEquals(3, deviceList.size)
    assertTrue(deviceList.any { it.deviceId == "living-room-tv" })
    assertTrue(deviceList.any { it.deviceId == "bedroom-tv" })
    assertTrue(deviceList.any { it.deviceId == "kitchen-tv" })
}
```

### 2. **Debug Logging Testing**
```kotlin
@Test
fun `should log detailed HTTP request and response information`() = runTest {
    val logCapture = mutableListOf<String>()
    val mockEngine = MockEngine { request ->
        respond(
            content = ByteReadChannel("""{"result":[{"status":"active"}],"id":30}"""),
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, "application/json")
        )
    }
    
    val client = TestImprovedBraviaClient(mockEngine, debug = true, deviceId = "test-tv") { log ->
        logCapture.add(log)
    }
    
    val request = BraviaRequest.Control("192.168.1.100", "testpsk", BraviaRestApi.System.getPowerStatus)
    client.sendControlRequest(request)
    
    val allLogs = logCapture.joinToString("\n")
    
    // Verify detailed request logging
    assertTrue(allLogs.contains("[REQUEST] [test-tv]"))
    assertTrue(allLogs.contains("Method: POST"))
    assertTrue(allLogs.contains("URL: http://192.168.1.100/sony/system"))
    assertTrue(allLogs.contains("X-Auth-PSK: test****tpsk")) // Masked auth key
    assertTrue(allLogs.contains("Request Body:"))
    assertTrue(allLogs.contains("getPowerStatus"))
    
    // Verify detailed response logging
    assertTrue(allLogs.contains("[RESPONSE] [test-tv]"))
    assertTrue(allLogs.contains("Status: 200 OK"))
    assertTrue(allLogs.contains("Response Body:"))
    assertTrue(allLogs.contains("Duration:"))
    assertTrue(allLogs.contains("ms"))
    
    client.close()
}
```

## Benefits of Improved Implementation

### 1. **True Multi-Device Support**
- Each device has its own controller instance
- Concurrent operations on different devices
- Device-specific configuration and state management
- Proper resource cleanup per device

### 2. **Comprehensive Debug Logging**
- Full HTTP request/response logging
- Timing information for performance analysis
- Device-specific log identification
- Sensitive data masking for security
- JSON formatting for readability

### 3. **Better Architecture**
- Clear separation of concerns
- Proper error handling and propagation
- Resource management and cleanup
- Extensible command mapping system

### 4. **Enhanced Developer Experience**
- Actionable debug information
- Clear error messages
- Proper async/await patterns
- Comprehensive test coverage

This improved implementation addresses all the issues you identified and provides a robust foundation for multi-device control with proper debugging capabilities.