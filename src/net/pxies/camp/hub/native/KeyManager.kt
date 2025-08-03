@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.native

import kotlinx.cinterop.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.pxies.camp.core.Colors
import platform.posix.*

@Serializable
data class StoredKeyPair(
    val publicKeyZ85: String,
    val secretKeyZ85: String,
    val created: Long,
    val nodeId: String? = null
)

@Serializable
data class TrustedGateway(
    val publicKeyZ85: String,
    val address: String,
    val name: String? = null,
    val added: Long
)

@Serializable
data class KeyStore(
    val nodeKeyPair: StoredKeyPair? = null,
    val trustedGateways: List<TrustedGateway> = emptyList()
)

class KeyManager(
    private val keyStorePath: String = "./keys",
    private val debug: Boolean = false
) {
    private val curveAuth = CurveAuth(debug)
    private val keyStoreFile = "$keyStorePath/keystore.json"
    private val nodeKeyFile = "$keyStorePath/node.key"
    private val trustedKeysFile = "$keyStorePath/trusted.json"

    private var currentKeyStore: KeyStore = KeyStore()

    init {
        ensureKeyStoreDirectory()
        loadKeyStore()
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[KEYS]${Colors.RESET} $message")
        }
    }

    private fun ensureKeyStoreDirectory() {
        // Create key store directory if it doesn't exist
        memScoped {
            val result = mkdir(keyStorePath, 0x700u) // 0700 octal = user read/write/execute only
            if (result != 0 && errno != EEXIST) {
                throw RuntimeException("Failed to create key store directory: $keyStorePath")
            }
        }
        debugLog("Key store directory ensured: $keyStorePath")
    }

    private fun loadKeyStore() {
        try {
            if (fileExists(keyStoreFile)) {
                val content = readFile(keyStoreFile)
                currentKeyStore = Json.decodeFromString<KeyStore>(content)
                debugLog("Loaded existing key store")
            } else {
                debugLog("No existing key store found, will create new one")
            }
        } catch (e: Exception) {
            debugLog("Failed to load key store: ${e.message}, creating new one")
            currentKeyStore = KeyStore()
        }
    }

    private fun saveKeyStore() {
        try {
            val json = Json { prettyPrint = true }
            val content = json.encodeToString(KeyStore.serializer(), currentKeyStore)
            writeFile(keyStoreFile, content)
            
            // Set restrictive permissions (600 = rw for owner only)
            chmod(keyStoreFile, 0x600u)
            debugLog("Saved key store")
        } catch (e: Exception) {
            throw RuntimeException("Failed to save key store: ${e.message}")
        }
    }

    fun generateNodeKeyPair(nodeId: String? = null): CurveKeyPair {
        val keyPair = curveAuth.generateKeyPair()
        val storedKeyPair = StoredKeyPair(
            publicKeyZ85 = keyPair.publicKeyZ85(),
            secretKeyZ85 = keyPair.secretKeyZ85(),
            created = getCurrentTimeMillis(),
            nodeId = nodeId
        )
        
        currentKeyStore = currentKeyStore.copy(nodeKeyPair = storedKeyPair)
        saveKeyStore()
        
        debugLog("Generated new node keypair for node: ${nodeId ?: "unnamed"}")
        return keyPair
    }

    fun getNodeKeyPair(): CurveKeyPair? {
        val stored = currentKeyStore.nodeKeyPair ?: return null
        
        val publicKey = curveAuth.decodeZ85(stored.publicKeyZ85) ?: return null
        val secretKey = curveAuth.decodeZ85(stored.secretKeyZ85) ?: return null
        
        return CurveKeyPair(publicKey, secretKey)
    }

    fun getNodePublicKeyZ85(): String? {
        return currentKeyStore.nodeKeyPair?.publicKeyZ85
    }

    fun hasNodeKeyPair(): Boolean {
        return currentKeyStore.nodeKeyPair != null
    }

    fun addTrustedGateway(publicKeyZ85: String, address: String, name: String? = null): Boolean {
        // Validate the public key
        val publicKey = curveAuth.decodeZ85(publicKeyZ85)
        if (publicKey == null || !curveAuth.validatePublicKey(publicKey)) {
            debugLog("Invalid gateway public key: $publicKeyZ85")
            return false
        }

        // Check if gateway already exists
        val existing = currentKeyStore.trustedGateways.find { it.publicKeyZ85 == publicKeyZ85 }
        if (existing != null) {
            debugLog("Gateway already trusted: $publicKeyZ85")
            return true
        }

        val trustedGateway = TrustedGateway(
            publicKeyZ85 = publicKeyZ85,
            address = address,
            name = name,
            added = getCurrentTimeMillis()
        )

        currentKeyStore = currentKeyStore.copy(
            trustedGateways = currentKeyStore.trustedGateways + trustedGateway
        )
        saveKeyStore()
        
        debugLog("Added trusted gateway: ${name ?: address}")
        return true
    }

    fun getTrustedGateway(address: String): TrustedGateway? {
        return currentKeyStore.trustedGateways.find { it.address == address }
    }

    fun getTrustedGatewayByKey(publicKeyZ85: String): TrustedGateway? {
        return currentKeyStore.trustedGateways.find { it.publicKeyZ85 == publicKeyZ85 }
    }

    fun listTrustedGateways(): List<TrustedGateway> {
        return currentKeyStore.trustedGateways
    }

    fun removeTrustedGateway(publicKeyZ85: String): Boolean {
        val initialCount = currentKeyStore.trustedGateways.size
        currentKeyStore = currentKeyStore.copy(
            trustedGateways = currentKeyStore.trustedGateways.filter { it.publicKeyZ85 != publicKeyZ85 }
        )
        
        val removed = currentKeyStore.trustedGateways.size < initialCount
        if (removed) {
            saveKeyStore()
            debugLog("Removed trusted gateway: $publicKeyZ85")
        }
        
        return removed
    }

    fun deleteNodeKeyPair() {
        val keyPair = getNodeKeyPair()
        if (keyPair != null) {
            curveAuth.secureEraseKeyPair(keyPair)
        }
        
        currentKeyStore = currentKeyStore.copy(nodeKeyPair = null)
        saveKeyStore()
        debugLog("Deleted node keypair")
    }

    fun backup(backupPath: String): Boolean {
        return try {
            val json = Json { prettyPrint = true }
            val content = json.encodeToString(KeyStore.serializer(), currentKeyStore)
            writeFile(backupPath, content)
            chmod(backupPath, 0x600u)
            debugLog("Backed up key store to: $backupPath")
            true
        } catch (e: Exception) {
            debugLog("Failed to backup key store: ${e.message}")
            false
        }
    }

    fun restore(backupPath: String): Boolean {
        return try {
            if (!fileExists(backupPath)) {
                debugLog("Backup file not found: $backupPath")
                return false
            }
            
            val content = readFile(backupPath)
            val restoredKeyStore = Json.decodeFromString<KeyStore>(content)
            
            currentKeyStore = restoredKeyStore
            saveKeyStore()
            debugLog("Restored key store from: $backupPath")
            true
        } catch (e: Exception) {
            debugLog("Failed to restore key store: ${e.message}")
            false
        }
    }

    private fun fileExists(path: String): Boolean {
        return access(path, F_OK) == 0
    }

    private fun readFile(path: String): String {
        val file = fopen(path, "r") ?: throw RuntimeException("Failed to open file: $path")
        
        return try {
            buildString {
                memScoped {
                    val buffer = allocArray<ByteVar>(1024)
                    var bytesRead: size_t
                    
                    do {
                        bytesRead = fread(buffer, 1u, 1024u, file).convert()
                        if (bytesRead > 0u) {
                            append(buffer.toKString().substring(0, bytesRead.toInt()))
                        }
                    } while (bytesRead == 1024u.convert<size_t>())
                }
            }
        } finally {
            fclose(file)
        }
    }

    private fun writeFile(path: String, content: String) {
        val file = fopen(path, "w") ?: throw RuntimeException("Failed to create file: $path")
        
        try {
            content.encodeToByteArray().usePinned { pinned ->
                val written = fwrite(pinned.addressOf(0), 1u, content.length.convert(), file)
                if (written != content.length.convert<size_t>()) {
                    throw RuntimeException("Failed to write complete file: $path")
                }
            }
        } finally {
            fclose(file)
        }
    }

    private fun getCurrentTimeMillis(): Long {
        return memScoped {
            val timespec = alloc<timespec>()
            clock_gettime(CLOCK_REALTIME, timespec.ptr)
            timespec.tv_sec * 1000L + timespec.tv_nsec / 1000000L
        }
    }

    fun cleanup() {
        // Securely erase any loaded keys
        val keyPair = getNodeKeyPair()
        if (keyPair != null) {
            curveAuth.secureEraseKeyPair(keyPair)
        }
        debugLog("Key manager cleaned up")
    }
}