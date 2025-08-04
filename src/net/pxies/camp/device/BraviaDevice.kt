package net.pxies.camp.device

import net.pxies.camp.core.*
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.ktor.utils.io.charsets.Charsets

sealed class BraviaResponse {
    data class Success(val status: HttpStatusCode, val body: String) : BraviaResponse()
    data class Error(val message: String) : BraviaResponse()
}

@Serializable
data class BraviaCommand(val id: Int, val method: String, val params: List<Map<String, String>>, val version: String)

sealed class BraviaRestApi(val endpoint: String, open val method: String, open var params: List<Map<String, String>>) {
    data class AppControl(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/appControl", method, params) {
        companion object {
            val getApplicationList = AppControl("getApplictionList", emptyList())
            val setActiveApp = AppControl("setActiveApp", emptyList())
        }
    }

    data class Audio(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/audio", method, params) {
        companion object {
            val getSoundSettings = Audio("getSoundSettings", emptyList())
            val getSpeakerSettings = Audio("getSpeakerSettings", emptyList())
            val getVolumeInformation = Audio("getVolumeInformation", emptyList())
            val setAudioMute = Audio("setAudioMute", emptyList())
            val setAudioVolume = Audio("setAudioVolume", emptyList())
            val setSoundSettings = Audio("setSoundSettings", emptyList())
            val setSpeakerSettings = Audio("setSpeakerSettings", emptyList())
        }
    }

    data class AvContent(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/avContent", method, params)

    data class Encryption(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/encryption", method, params)

    data class System(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/system", method, params) {
        companion object {
            val getSystemInformation = System("getSystemInformation", emptyList())
            val getWolMode = System("getWolMode", emptyList())
            val getPowerSavingMode = System("getPowerSavingMode", emptyList())
            val getNetworkSettings = System("getNetworkSettings", emptyList())
            val getLEDIndicatorState = System("getLEDIndicatorState", emptyList())
            val getPowerStatus = System("getPowerStatus", emptyList())
            val getRemoteControllerInfo = System("getRemoteControllerInfo", emptyList())
            val setPowerSavingMode = System("setPowerSavingMode", emptyList())
            val setWolMode = System("setWolMode", emptyList())
            val setLEDIndicatorState = System("setLEDIndicatorState", emptyList())
            val setPowerStatus = System("setPowerStatus", emptyList())
        }
    }

    data class Video(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/video", method, params)

    data class VideoScreen(override val method: String, override var params: List<Map<String, String>>) :
        BraviaRestApi("/videoScreen", method, params)
}

enum class BraviaRemoteCode(val data: String) {
    Num0("AAAAAQAAAAEAAAAJAw=="),
    Num1("AAAAAQAAAAEAAAAAAw=="),
    Num2("AAAAAQAAAAEAAAABAw=="),
    Num3("AAAAAQAAAAEAAAACAw=="),
    Num4("AAAAAQAAAAEAAAADAw=="),
    Num5("AAAAAQAAAAEAAAAEAw=="),
    Num6("AAAAAQAAAAEAAAAFAw=="),
    Num7("AAAAAQAAAAEAAAAGAw=="),
    Num8("AAAAAQAAAAEAAAAHAw=="),
    Num9("AAAAAQAAAAEAAAAIAw=="),
    Num11("AAAAAQAAAAEAAAAKAw=="),
    Num12("AAAAAQAAAAEAAAALAw=="),
    Enter("AAAAAQAAAAEAAABlAw=="),

    // Navigation
    Up("AAAAAQAAAAEAAAB0Aw=="),
    Down("AAAAAQAAAAEAAAB1Aw=="),
    Left("AAAAAQAAAAEAAAA0Aw=="),
    Right("AAAAAQAAAAEAAAAzAw=="),
    Confirm("AAAAAQAAAAEAAABlAw=="),
    Home("AAAAAQAAAAEAAABgAw=="),
    Exit("AAAAAQAAAAEAAABjAw=="),
    Return("AAAAAgAAAJcAAAAjAw=="),

    // Media Controls
    Play("AAAAAgAAAJcAAAAaAw=="),
    Pause("AAAAAgAAAJcAAAAZAw=="),
    PlayPause("AAAAAgAAAJcAAAAPAw=="),
    Stop("AAAAAgAAAJcAAAAYAw=="),
    Rewind("AAAAAgAAAJcAAAAbAw=="),
    Forward("AAAAAgAAAJcAAAAcAw=="),
    Prev("AAAAAgAAAJcAAAA8Aw=="),
    Next("AAAAAgAAAJcAAAA9Aw=="),
    Rec("AAAAAgAAAJcAAAAgAw=="),

    // Volume & Channel
    VolumeUp("AAAAAQAAAAEAAAASAw=="),
    VolumeDown("AAAAAQAAAAEAAAATAw=="),
    Mute("AAAAAQAAAAEAAAAUAw=="),
    ChannelUp("AAAAAQAAAAEAAAAQAw=="),
    ChannelDown("AAAAAQAAAAEAAAARAw=="),

    // Power
    TvPower("AAAAAQAAAAEAAAAVAw=="),
    WakeUp("AAAAAQAAAAEAAAAuAw=="),
    Sleep("AAAAAQAAAAEAAAAvAw=="),
    SleepTimer("AAAAAQAAAAEAAAA2Aw=="),

    // Input Selection
    Tv("AAAAAQAAAAEAAAAkAw=="),
    TvInput("AAAAAQAAAAEAAAAlAw=="),
    TvAntennaCable("AAAAAQAAAAEAAAAqAw=="),
    TvAnalog("AAAAAQAAAAEAAAA4Aw=="),
    Hdmi1("AAAAAgAAABoAAABaAw=="),
    Hdmi2("AAAAAgAAABoAAABbAw=="),
    Hdmi3("AAAAAgAAABoAAABcAw=="),
    Hdmi4("AAAAAgAAABoAAABdAw=="),
    Video1("AAAAAQAAAAEAAABAAw=="),
    Video2("AAAAAQAAAAEAAABBAw=="),
    Component1("AAAAAgAAAKQAAAA2Aw=="),
    Component2("AAAAAgAAAKQAAAA3Aw=="),
    AnalogRgb1("AAAAAQAAAAEAAABDAw=="),

    // Color Buttons
    Red("AAAAAgAAAJcAAAAlAw=="),
    Green("AAAAAgAAAJcAAAAmAw=="),
    Yellow("AAAAAgAAAJcAAAAnAw=="),
    Blue("AAAAAgAAAJcAAAAkAw=="),

    // Apps & Services
    Netflix("AAAAAgAAABoAAAB8Aw=="),
    YouTube("AAAAAgAAAMQAAABHAw=="),
    GooglePlay("AAAAAgAAAMQAAABGAw=="),
    AndroidMenu("AAAAAgAAAMQAAABPAw=="),
    ApplicationLauncher("AAAAAgAAAMQAAAAqAw=="),

    // Menu & Options
    Options("AAAAAgAAAJcAAAA2Aw=="),
    TopMenu("AAAAAgAAABoAAABgAw=="),
    PopUpMenu("AAAAAgAAABoAAABhAw=="),
    ControlMenu("AAAAAgAAABoAAAB1Aw=="),
    ActionMenu("AAAAAgAAAMQAAABLAw=="),
    Help("AAAAAgAAAMQAAABNAw=="),

    // Cursor Controls
    DpadCenter("AAAAAgAAAJcAAABKAw=="),
    CursorLeft("AAAAAgAAAJcAAABNAw=="),
    CursorRight("AAAAAgAAAJcAAABOAw=="),
    CursorUp("AAAAAgAAAJcAAABPAw=="),
    CursorDown("AAAAAgAAAJcAAABQAw=="),

    // Digital TV
    GGuide("AAAAAQAAAAEAAAAOAw=="),
    EPG("AAAAAgAAAKQAAABbAw=="),
    Digital("AAAAAgAAAJcAAAAyAw=="),
    Analog("AAAAAgAAAHcAAAANAw=="),
    BS("AAAAAgAAAJcAAAAsAw=="),
    CS("AAAAAgAAAJcAAAArAw=="),
    BSCS("AAAAAgAAAJcAAAAQAw=="),

    // Display & Picture
    Display("AAAAAQAAAAEAAAA6Aw=="),
    PictureMode("AAAAAQAAAAEAAABkAw=="),
    PictureOff("AAAAAQAAAAEAAAA+Aw=="),
    Wide("AAAAAgAAAKQAAAA9Aw=="),
    Mode3D("AAAAAgAAAHcAAABNAw=="),

    // Audio
    MediaAudioTrack("AAAAAQAAAAEAAAAXAw=="),
    SubTitle("AAAAAgAAAJcAAAAoAw=="),
    ClosedCaption("AAAAAgAAAKQAAAAQAw=="),
    AudioMixUp("AAAAAgAAABoAAAA8Aw=="),
    AudioMixDown("AAAAAgAAABoAAAA9Aw=="),

    // Special Functions
    Jump("AAAAAQAAAAEAAAA7Aw=="),
    Teletext("AAAAAQAAAAEAAAA/Aw=="),
    TenKey("AAAAAgAAAJcAAAAMAw=="),
    DOT("AAAAAgAAAJcAAAAdAw=="),
    Media("AAAAAgAAAJcAAAA4Aw=="),

    // Advanced Features
    PhotoFrame("AAAAAgAAABoAAABVAw=="),
    TvRadio("AAAAAgAAABoAAABXAw=="),
    SyncMenu("AAAAAgAAABoAAABYAw=="),
    OneTouchTimeRec("AAAAAgAAABoAAABkAw=="),
    OneTouchView("AAAAAgAAABoAAABlAw=="),
    FootballMode("AAAAAgAAABoAAAB2Aw=="),
    iManual("AAAAAgAAABoAAAB7Aw=="),

    // System & Settings
    Ddata("AAAAAgAAAJcAAAAVAw=="),
    DigitalToggle("AAAAAgAAAHcAAABSAw=="),
    DemoSurround("AAAAAgAAAHcAAAB7Aw=="),
    DemoMode("AAAAAgAAAJcAAAB8Aw=="),
    FlashPlus("AAAAAgAAAJcAAAB4Aw=="),
    FlashMinus("AAAAAgAAAJcAAAB5Aw=="),

    // Audio System
    AudioOutputAudioSystem("AAAAAgAAAMQAAAAiAw=="),
    AudioOutputToggle("AAAAAgAAAMQAAAAkAw=="),
    AcousticCenterSync("AAAAAgAAAMQAAAArAw=="),
    WirelessSubwoofer("AAAAAgAAAMQAAAB+Aw=="),

    // Advanced System
    PAP("AAAAAgAAAKQAAAB3Aw=="),
    AdvancedBSCS("AAAAAgAAAMQAAAAMAw=="),
    DarwinLoop("AAAAAgAAAMQAAAAlAw=="),
    Assists("AAAAAgAAAMQAAAA7Aw=="),
    FeaturedApp("AAAAAgAAAMQAAABEAw=="),
    FeaturedAppVOD("AAAAAgAAAMQAAABFAw=="),
    RecorderMenu("AAAAAgAAAMQAAABIAw=="),
    STBMenu("AAAAAgAAAMQAAABJAw=="),
    TvSatellite("AAAAAgAAAMQAAABOAw=="),

    // Voice & Pairing
    MicPressedFromPairedRC("AAAAAgAAAMQAAABuAw=="),
    MicPressedFromUnpairedRC("AAAAAgAAAMQAAABvAw=="),
    GoogleDashboard("AAAAAgAAAMQAAABwAw=="),
    AutoPairingRequest("AAAAAgAAAMQAAAB7Aw=="),
    B2bCustomizeKey("AAAAAgAAAMQAAAB8Aw=="),

    // Accessibility
    AD("AAAAAgAAABoAAAA7Aw=="),
    ShopRemoteControlForcedDynamic("AAAAAgAAAJcAAABqAw=="),

    // Partner Apps
    PartnerApp1("AAAAAwAACB8AAAAAAw=="),
    PartnerApp2("AAAAAwAACB8AAAABAw=="),
    PartnerApp3("AAAAAwAACB8AAAACAw=="),
    PartnerApp4("AAAAAwAACB8AAAADAw=="),
    PartnerApp5("AAAAAwAACB8AAAAEAw=="),
    PartnerApp6("AAAAAwAACB8AAAAFAw=="),
    PartnerApp7("AAAAAwAACB8AAAAGAw=="),
    PartnerApp8("AAAAAwAACB8AAAAHAw=="),
    PartnerApp9("AAAAAwAACB8AAAAIAw=="),
    PartnerApp10("AAAAAwAACB8AAAAJAw=="),
    PartnerApp11("AAAAAwAACB8AAAAKAw=="),
    PartnerApp12("AAAAAwAACB8AAAALAw=="),
    PartnerApp13("AAAAAwAACB8AAAAMAw=="),
    PartnerApp14("AAAAAwAACB8AAAANAw=="),
    PartnerApp15("AAAAAwAACB8AAAAOAw=="),
    PartnerApp16("AAAAAwAACB8AAAAPAw=="),
    PartnerApp17("AAAAAwAACB8AAAAQAw=="),
    PartnerApp18("AAAAAwAACB8AAAARAw=="),
    PartnerApp19("AAAAAwAACB8AAAASAw=="),
    PartnerApp20("AAAAAwAACB8AAAATAw==")
}

sealed class BraviaRequest(open val host: String, open val authKey: String) {
    data class Control(
        override val host: String,
        override val authKey: String,
        val api: BraviaRestApi
    ) : BraviaRequest(host, authKey)

    data class Remote(override val host: String, override val authKey: String, val code: BraviaRemoteCode) :
        BraviaRequest(host, authKey)
}

class BraviaClient(engine: HttpClientEngine = CIO.create(), private val debug: Boolean = false) {
    private val client = HttpClient(engine) {
        if (debug) {
            install(Logging) {
                logger = Logger.SIMPLE  // Native-compatible logger
                level = LogLevel.ALL    // Full request/response logging
            }
        }
    }

    suspend fun sendControlRequest(control: BraviaRequest.Control): BraviaResponse {
        return try {
            val command = BraviaCommand(30, control.api.method, control.api.params, "1.0")
            val requestBody = Json.encodeToString(command)
            val url = "http://${control.host}/sony${control.api.endpoint}"

            val response: HttpResponse = client.post(url) {
                header("X-Auth-PSK", control.authKey)
                contentType(ContentType.Application.Json)
                setBody(requestBody)
            }
            val responseBody = response.bodyAsText()

            BraviaResponse.Success(response.status, responseBody)
        } catch (e: Exception) {
            BraviaResponse.Error(e.message ?: "Unknown error")
        }
    }

    suspend fun sendRemoteRequest(command: BraviaRequest.Remote): BraviaResponse {
        return try {
            val url = "http://${command.host}/sony/ircc"
            val soapBody = """<?xml version="1.0" encoding="utf-8"?>
                    |<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
                    |    s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                    |    <s:Body>
                    |        <u:X_SendIRCC xmlns:u="urn:schemas-sony-com:service:IRCC:1">
                    |            <IRCCCode>${command.code.data}</IRCCCode>
                    |        </u:X_SendIRCC>
                    |    </s:Body>
                    |</s:Envelope>""".trimMargin()

            val response: HttpResponse = client.post(url) {
                contentType(ContentType.Text.Xml.withCharset(Charsets.UTF_8))
                header("X-Auth-PSK", command.authKey)
                header("SOAPACTION", "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"")
                setBody(soapBody)
            }
            val responseBody = response.bodyAsText()

            BraviaResponse.Success(response.status, responseBody)
        } catch (e: Exception) {
            BraviaResponse.Error(e.message ?: "Unknown error")
        }
    }

    fun close() {
        client.close()
    }
}

class BraviaRemote(private val host: String, private val authKey: String, private val debug: Boolean = false) {
    private val client = BraviaClient(debug = debug)

    suspend fun triggerPower(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.TvPower))
    }

    suspend fun volumeUp(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.VolumeUp))
    }

    suspend fun volumeDown(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.VolumeDown))
    }

    suspend fun mute(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Mute))
    }

    suspend fun up(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Up))
    }

    suspend fun down(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Down))
    }

    suspend fun left(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Left))
    }

    suspend fun right(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Right))
    }

    suspend fun confirm(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, BraviaRemoteCode.Confirm))
    }

    fun close() {
        client.close()
    }
}

class BraviaDeviceController(private val debug: Boolean = false) : DeviceController {
    private var remote: BraviaRemote? = null
    private var currentHost: String? = null

    override suspend fun connect(host: String, authKey: String): ControlResult {
        return try {
            remote?.close()
            val newRemote = BraviaRemote(host, authKey, debug)
            remote = newRemote
            currentHost = host
            ControlResult.Success("Connected to device at $host")
        } catch (e: Exception) {
            ControlResult.Error("Failed to connect: ${e.message}")
        }
    }

    override suspend fun disconnect(): ControlResult {
        remote?.close()
        remote = null
        currentHost = null
        return ControlResult.Success("Disconnected from device")
    }

    override suspend fun executeCommand(command: DeviceCommand): ControlResult {
        val currentRemote = remote ?: return ControlResult.Error("Not connected to any device")

        return try {
            val response = when (command.command.lowercase()) {
                "power" -> currentRemote.triggerPower()
                "volup", "volume_up" -> currentRemote.volumeUp()
                "voldown", "volume_down" -> currentRemote.volumeDown()
                "mute" -> currentRemote.mute()
                "up" -> currentRemote.up()
                "down" -> currentRemote.down()
                "left" -> currentRemote.left()
                "right" -> currentRemote.right()
                "confirm", "enter" -> currentRemote.confirm()
                else -> return ControlResult.Error("Unknown command: ${command.command}")
            }

            when (response) {
                is BraviaResponse.Success -> ControlResult.Success("Command '${command.command}' executed successfully")
                is BraviaResponse.Error -> ControlResult.Error("Command failed: ${response.message}")
            }
        } catch (e: Exception) {
            ControlResult.Error("Failed to execute command: ${e.message}")
        }
    }

    override suspend fun isConnected(): Boolean {
        return remote != null
    }

    override fun close() {
        remote?.close()
        remote = null
        currentHost = null
    }
}

/**
 * Enhanced BraviaDevice implementing Device interface with rate throttling
 * Designed for fire-and-forget command processing in contained environments
 */
class BraviaDevice(
    override val id: String,
    override val name: String,
    override val host: String,
    private val authKey: String,
    override val tags: List<String> = emptyList(),
    private val debug: Boolean = false
) : Device {
    override val type = DeviceType.TV
    
    private val client = BraviaClient(debug = debug)
    private var isConnectedFlag = false
    private var lastCommandTime = 0L
    
    // Rate limiting: 200ms minimum between commands to prevent TV overwhelm
    private val commandThrottleMs = 200L
    
    override suspend fun process(message: DeviceMessage) {
        try {
            // Rate limiting with delay
            val now = System.currentTimeMillis()
            val timeSinceLastCommand = now - lastCommandTime
            if (timeSinceLastCommand < commandThrottleMs) {
                kotlinx.coroutines.delay(commandThrottleMs - timeSinceLastCommand)
            }
            
            val command = TvCommand.fromString(message.command)
            if (command != null) {
                executeCommand(command)
                lastCommandTime = System.currentTimeMillis()
                
                if (debug) {
                    println("${Colors.GREEN}[DEVICE:$id]${Colors.RESET} Executed: ${message.command}")
                }
            } else {
                if (debug) {
                    println("${Colors.RED}[DEVICE:$id]${Colors.RESET} Unknown command: ${message.command}")
                }
            }
        } catch (e: Exception) {
            if (debug) {
                println("${Colors.RED}[DEVICE:$id]${Colors.RESET} Command failed: ${e.message}")
            }
        }
    }
    
    private suspend fun executeCommand(command: TvCommand) {
        val remoteCode = when (command) {
            TvCommand.POWER -> BraviaRemoteCode.TvPower
            TvCommand.UP -> BraviaRemoteCode.Up
            TvCommand.DOWN -> BraviaRemoteCode.Down
            TvCommand.LEFT -> BraviaRemoteCode.Left
            TvCommand.RIGHT -> BraviaRemoteCode.Right
            TvCommand.CONFIRM -> BraviaRemoteCode.Confirm
            TvCommand.BACK -> BraviaRemoteCode.Return
            TvCommand.HOME -> BraviaRemoteCode.Home
            TvCommand.EXIT -> BraviaRemoteCode.Exit
            TvCommand.VOLUME_UP -> BraviaRemoteCode.VolumeUp
            TvCommand.VOLUME_DOWN -> BraviaRemoteCode.VolumeDown
            TvCommand.MUTE -> BraviaRemoteCode.Mute
            TvCommand.NUM_0 -> BraviaRemoteCode.Num0
            TvCommand.NUM_1 -> BraviaRemoteCode.Num1
            TvCommand.NUM_2 -> BraviaRemoteCode.Num2
            TvCommand.NUM_3 -> BraviaRemoteCode.Num3
            TvCommand.NUM_4 -> BraviaRemoteCode.Num4
            TvCommand.NUM_5 -> BraviaRemoteCode.Num5
            TvCommand.NUM_6 -> BraviaRemoteCode.Num6
            TvCommand.NUM_7 -> BraviaRemoteCode.Num7
            TvCommand.NUM_8 -> BraviaRemoteCode.Num8
            TvCommand.NUM_9 -> BraviaRemoteCode.Num9
            TvCommand.RED -> BraviaRemoteCode.Red
            TvCommand.GREEN -> BraviaRemoteCode.Green
            TvCommand.YELLOW -> BraviaRemoteCode.Yellow
            TvCommand.BLUE -> BraviaRemoteCode.Blue
            TvCommand.NETFLIX -> BraviaRemoteCode.Netflix
            TvCommand.YOUTUBE -> BraviaRemoteCode.YouTube
            TvCommand.CHANNEL_UP -> BraviaRemoteCode.ChannelUp
            TvCommand.CHANNEL_DOWN -> BraviaRemoteCode.ChannelDown
        }
        
        // Fire-and-forget command execution (no response waiting)
        client.sendRemoteRequest(BraviaRequest.Remote(host, authKey, remoteCode))
    }
    
    override suspend fun connect(): Boolean {
        return try {
            isConnectedFlag = true
            if (debug) {
                println("${Colors.GREEN}[DEVICE:$id]${Colors.RESET} Connected to $host")
            }
            true
        } catch (e: Exception) {
            isConnectedFlag = false
            if (debug) {
                println("${Colors.RED}[DEVICE:$id]${Colors.RESET} Connection failed: ${e.message}")
            }
            false
        }
    }
    
    override suspend fun disconnect() {
        isConnectedFlag = false
        client.close()
        if (debug) {
            println("${Colors.YELLOW}[DEVICE:$id]${Colors.RESET} Disconnected")
        }
    }
    
    override fun isConnected(): Boolean = isConnectedFlag
    
    override fun close() {
        client.close()
        isConnectedFlag = false
    }
}
