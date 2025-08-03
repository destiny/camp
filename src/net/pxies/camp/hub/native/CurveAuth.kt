@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.native

import kotlinx.cinterop.*
import sodium.*
import zmq.*
import net.pxies.camp.core.Colors
import platform.posix.memcpy
import platform.posix.size_t

data class CurveKeyPair(
    val publicKey: ByteArray,
    val secretKey: ByteArray
) {
    fun publicKeyZ85(): String {
        return encodeZ85(publicKey)
    }

    fun secretKeyZ85(): String {
        return encodeZ85(secretKey)
    }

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

class CurveAuth(private val debug: Boolean = false) {

    companion object {
        const val CURVE_KEYSIZE = 32
        const val CURVE_KEYSIZE_Z85 = 40
        
        private var sodiumInitialized = false

        fun initializeSodium(): Boolean {
            if (sodiumInitialized) return true
            
            val result = sodium_init()
            if (result < 0) {
                return false
            }
            
            sodiumInitialized = true
            return true
        }
    }

    init {
        if (!initializeSodium()) {
            throw RuntimeException("Failed to initialize libsodium")
        }
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[CURVE]${Colors.RESET} $message")
        }
    }

    fun generateKeyPair(): CurveKeyPair {
        return memScoped {
            val publicKey = ByteArray(CURVE_KEYSIZE)
            val secretKey = ByteArray(CURVE_KEYSIZE)

            publicKey.usePinned { pubPinned ->
                secretKey.usePinned { secPinned ->
                    val result = crypto_box_keypair(
                        pubPinned.addressOf(0).reinterpret<UByteVar>(),
                        secPinned.addressOf(0).reinterpret<UByteVar>()
                    )
                    
                    if (result != 0) {
                        throw RuntimeException("Failed to generate Curve25519 keypair")
                    }
                }
            }

            debugLog("Generated new Curve25519 keypair")
            CurveKeyPair(publicKey, secretKey)
        }
    }

    fun configureCurveClient(socket: ZMQSocket, serverPublicKey: ByteArray, clientKeyPair: CurveKeyPair): Boolean {
        if (serverPublicKey.size != CURVE_KEYSIZE) {
            debugLog("Invalid server public key size: ${serverPublicKey.size}, expected $CURVE_KEYSIZE")
            return false
        }

        try {
            // Set client long-term public key
            if (!socket.setSocketOption(ZMQ_CURVE_PUBLICKEY, clientKeyPair.publicKey)) {
                debugLog("Failed to set client public key")
                return false
            }

            // Set client long-term secret key
            if (!socket.setSocketOption(ZMQ_CURVE_SECRETKEY, clientKeyPair.secretKey)) {
                debugLog("Failed to set client secret key")
                return false
            }

            // Set server public key
            if (!socket.setSocketOption(ZMQ_CURVE_SERVERKEY, serverPublicKey)) {
                debugLog("Failed to set server public key")
                return false
            }

            debugLog("Configured CurveZMQ client authentication")
            return true

        } catch (e: Exception) {
            debugLog("Failed to configure CurveZMQ client: ${e.message}")
            return false
        }
    }

    fun configureCurveServer(socket: ZMQSocket, serverKeyPair: CurveKeyPair): Boolean {
        try {
            // Enable CURVE security as server
            if (!socket.setSocketOption(ZMQ_CURVE_SERVER, 1)) {
                debugLog("Failed to enable CURVE server")
                return false
            }

            // Set server long-term secret key
            if (!socket.setSocketOption(ZMQ_CURVE_SECRETKEY, serverKeyPair.secretKey)) {
                debugLog("Failed to set server secret key")
                return false
            }

            debugLog("Configured CurveZMQ server authentication")
            return true

        } catch (e: Exception) {
            debugLog("Failed to configure CurveZMQ server: ${e.message}")
            return false
        }
    }

    fun encodeZ85(data: ByteArray): String {
        if (data.size != CURVE_KEYSIZE) {
            throw IllegalArgumentException("Data must be exactly $CURVE_KEYSIZE bytes for Z85 encoding")
        }

        return memScoped {
            val encoded = allocArray<ByteVar>(CURVE_KEYSIZE_Z85 + 1) // +1 for null terminator
            
            data.usePinned { pinned ->
                zmq_z85_encode(encoded, pinned.addressOf(0).reinterpret<UByteVar>(), CURVE_KEYSIZE.convert())
            }
            
            encoded.toKString()
        }
    }

    fun decodeZ85(encoded: String): ByteArray? {
        if (encoded.length != CURVE_KEYSIZE_Z85) {
            debugLog("Invalid Z85 encoded string length: ${encoded.length}, expected $CURVE_KEYSIZE_Z85")
            return null
        }

        return memScoped {
            val decoded = ByteArray(CURVE_KEYSIZE)
            
            decoded.usePinned { pinned ->
                val result = zmq_z85_decode(pinned.addressOf(0).reinterpret<UByteVar>(), encoded)
                if (result == null) {
                    debugLog("Failed to decode Z85 string")
                    return null
                }
            }
            
            decoded
        }
    }

    fun validatePublicKey(publicKey: ByteArray): Boolean {
        if (publicKey.size != CURVE_KEYSIZE) {
            return false
        }

        // Check if it's a valid curve25519 public key by attempting to use it
        // A valid public key should not be all zeros or all 0xFF
        val allZeros = publicKey.all { it == 0.toByte() }
        val allOnes = publicKey.all { it == 0xFF.toByte() }
        
        return !allZeros && !allOnes
    }

    fun secureErase(data: ByteArray) {
        // Use libsodium's secure memory clearing
        data.usePinned { pinned ->
            sodium_memzero(pinned.addressOf(0), data.size.convert())
        }
    }

    fun secureEraseKeyPair(keyPair: CurveKeyPair) {
        secureErase(keyPair.secretKey)
        secureErase(keyPair.publicKey)
        debugLog("Securely erased keypair")
    }
}