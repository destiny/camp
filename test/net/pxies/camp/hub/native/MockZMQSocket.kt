package net.pxies.camp.hub.native

import net.pxies.camp.core.*

class MockZMQSocket(
    private val socketType: ZMQSocketType,
    private val debug: Boolean = false
) {
    private var isConnected = false
    private var isBound = false
    private var boundAddress: String? = null
    private var connectedAddress: String? = null
    private val receivedMessages = mutableListOf<ByteArray>()
    private val messagesToReceive = mutableListOf<ByteArray>()
    private val sentMessages = mutableListOf<ByteArray>()
    private var shouldFailOnNextOperation = false
    private var pollResult = false
    private val socketOptions = mutableMapOf<String, Any>()

    fun mockReceiveMessage(message: ByteArray) {
        messagesToReceive.add(message)
    }

    fun mockPollResult(result: Boolean) {
        pollResult = result
    }

    fun mockFailNextOperation() {
        shouldFailOnNextOperation = true
    }

    fun getSentMessages(): List<ByteArray> = sentMessages.toList()

    fun getLastSentMessage(): ByteArray? = sentMessages.lastOrNull()

    fun clearSentMessages() = sentMessages.clear()

    fun isConnected(): Boolean = isConnected

    fun isBound(): Boolean = isBound

    fun getBoundAddress(): String? = boundAddress

    fun getConnectedAddress(): String? = connectedAddress

    fun getSocketOption(option: String): Any? = socketOptions[option]

    fun bind(address: String): Boolean {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return false
        }

        isBound = true
        boundAddress = address
        debugLog("Mock socket bound to: $address")
        return true
    }

    fun connect(address: String): Boolean {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return false
        }

        isConnected = true
        connectedAddress = address
        debugLog("Mock socket connected to: $address")
        return true
    }

    fun disconnect(address: String): Boolean {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return false
        }

        if (connectedAddress == address) {
            isConnected = false
            connectedAddress = null
            debugLog("Mock socket disconnected from: $address")
            return true
        }
        return false
    }

    fun send(data: ByteArray, flags: Int = 0): Boolean {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return false
        }

        if (!isConnected && !isBound) {
            debugLog("Cannot send: socket not connected or bound")
            return false
        }

        sentMessages.add(data.copyOf())
        debugLog("Mock socket sent ${data.size} bytes")
        return true
    }

    fun receive(): ZMQResult {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return ZMQResult.Error("Mock error")
        }

        if (messagesToReceive.isEmpty()) {
            return ZMQResult.Error("No messages available")
        }

        val message = messagesToReceive.removeAt(0)
        receivedMessages.add(message.copyOf())
        debugLog("Mock socket received ${message.size} bytes")
        return ZMQResult.Success(message)
    }

    fun poll(timeoutMs: Long): Boolean {
        debugLog("Mock socket poll called with timeout: ${timeoutMs}ms")
        return pollResult && messagesToReceive.isNotEmpty()
    }

    fun setSocketOption(option: String, value: Any): Boolean {
        if (shouldFailOnNextOperation) {
            shouldFailOnNextOperation = false
            return false
        }

        socketOptions[option] = value
        debugLog("Mock socket option set: $option = $value")
        return true
    }

    fun cleanup() {
        isConnected = false
        isBound = false
        boundAddress = null
        connectedAddress = null
        receivedMessages.clear()
        messagesToReceive.clear()
        sentMessages.clear()
        socketOptions.clear()
        debugLog("Mock socket cleaned up")
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[MOCK-ZMQ]${Colors.RESET} $message")
        }
    }
}

class MockCurveAuth(private val debug: Boolean = false) {
    private var shouldFailValidation = false
    private var shouldFailKeyGeneration = false
    private val validPublicKeys = mutableSetOf<ByteArray>()

    fun mockFailValidation() {
        shouldFailValidation = true
    }

    fun mockFailKeyGeneration() {
        shouldFailKeyGeneration = true
    }

    fun addValidPublicKey(publicKey: ByteArray) {
        validPublicKeys.add(publicKey)
    }

    fun configureCurveServer(socket: MockZMQSocket, keyPair: CurveKeyPair): Boolean {
        if (shouldFailValidation) {
            shouldFailValidation = false
            debugLog("Mock CurveAuth server configuration failed")
            return false
        }

        debugLog("Mock CurveAuth server configured")
        return true
    }

    fun configureCurveClient(socket: MockZMQSocket, serverPublicKey: ByteArray, clientKeyPair: CurveKeyPair): Boolean {
        if (shouldFailValidation) {
            shouldFailValidation = false
            debugLog("Mock CurveAuth client configuration failed")
            return false
        }

        debugLog("Mock CurveAuth client configured")
        return true
    }

    fun validatePublicKey(publicKey: ByteArray): Boolean {
        if (shouldFailValidation) {
            shouldFailValidation = false
            return false
        }

        return validPublicKeys.any { it.contentEquals(publicKey) } || validPublicKeys.isEmpty()
    }

    fun decodeZ85(encoded: String): ByteArray? {
        if (shouldFailValidation) {
            shouldFailValidation = false
            return null
        }

        // Mock Z85 decoding - just return the string as bytes for testing
        return encoded.encodeToByteArray()
    }

    fun encodeZ85(data: ByteArray): String {
        if (shouldFailValidation) {
            shouldFailValidation = false
            return ""
        }

        // Mock Z85 encoding - just return the bytes as string for testing
        return data.decodeToString()
    }

    fun generateKeyPair(): CurveKeyPair? {
        if (shouldFailKeyGeneration) {
            shouldFailKeyGeneration = false
            return null
        }

        // Mock key pair generation
        val publicKey = "mock-public-key-${System.currentTimeMillis()}".encodeToByteArray()
        val secretKey = "mock-secret-key-${System.currentTimeMillis()}".encodeToByteArray()

        debugLog("Mock key pair generated")
        return CurveKeyPair(publicKey, secretKey)
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[MOCK-CURVE]${Colors.RESET} $message")
        }
    }
}

class MockKeyManager(
    private val keyStorePath: String,
    private val debug: Boolean = false
) {
    private var nodeKeyPair: CurveKeyPair? = null
    private val trustedGateways = mutableMapOf<String, TrustedGateway>()
    private var shouldFailOperations = false

    fun mockFailOperations() {
        shouldFailOperations = true
    }

    fun mockNodeKeyPair(keyPair: CurveKeyPair) {
        nodeKeyPair = keyPair
    }

    fun mockTrustedGateway(address: String, gateway: TrustedGateway) {
        trustedGateways[address] = gateway
    }

    fun hasNodeKeyPair(): Boolean {
        return nodeKeyPair != null
    }

    fun getNodeKeyPair(): CurveKeyPair? {
        if (shouldFailOperations) {
            shouldFailOperations = false
            return null
        }
        return nodeKeyPair
    }

    fun getNodePublicKeyZ85(): String? {
        if (shouldFailOperations) {
            shouldFailOperations = false
            return null
        }
        return nodeKeyPair?.publicKey?.decodeToString()
    }

    fun generateNodeKeyPair(nodeId: String): Boolean {
        if (shouldFailOperations) {
            shouldFailOperations = false
            return false
        }

        val publicKey = "mock-node-public-$nodeId".encodeToByteArray()
        val secretKey = "mock-node-secret-$nodeId".encodeToByteArray()
        nodeKeyPair = CurveKeyPair(publicKey, secretKey)

        debugLog("Mock node key pair generated for: $nodeId")
        return true
    }

    fun getTrustedGateway(address: String): TrustedGateway? {
        if (shouldFailOperations) {
            shouldFailOperations = false
            return null
        }
        return trustedGateways[address]
    }

    fun addTrustedGateway(address: String, publicKeyZ85: String, name: String?): Boolean {
        if (shouldFailOperations) {
            shouldFailOperations = false
            return false
        }

        trustedGateways[address] = TrustedGateway(address, publicKeyZ85, name)
        debugLog("Mock trusted gateway added: $address")
        return true
    }

    fun listTrustedGateways(): List<TrustedGateway> {
        return trustedGateways.values.toList()
    }

    fun cleanup() {
        debugLog("Mock key manager cleaned up")
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[MOCK-KEYMGR]${Colors.RESET} $message")
        }
    }
}

// Mock data classes to match the real implementations
data class CurveKeyPair(
    val publicKey: ByteArray,
    val secretKey: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CurveKeyPair) return false
        return publicKey.contentEquals(other.publicKey) && secretKey.contentEquals(other.secretKey)
    }

    override fun hashCode(): Int {
        var result = publicKey.contentHashCode()
        result = 31 * result + secretKey.contentHashCode()
        return result
    }
}

data class TrustedGateway(
    val address: String,
    val publicKeyZ85: String,
    val name: String? = null
)

// Constants for testing
const val ZMQ_IDENTITY = "ZMQ_IDENTITY"
const val ZMQ_SNDMORE = 2
