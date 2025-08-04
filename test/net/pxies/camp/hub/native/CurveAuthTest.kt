package net.pxies.camp.hub.native

import kotlin.test.*

class CurveAuthTest {

    @Test
    fun `MockCurveAuth should configure server successfully`() {
        val mockAuth = MockCurveAuth(debug = true)
        val mockSocket = MockZMQSocket(ZMQSocketType.ROUTER, debug = true)
        val keyPair = CurveKeyPair(
            publicKey = "server-public-key".encodeToByteArray(),
            secretKey = "server-secret-key".encodeToByteArray()
        )

        val result = mockAuth.configureCurveServer(mockSocket, keyPair)
        assertTrue(result)
    }

    @Test
    fun `MockCurveAuth should fail server configuration when mocked`() {
        val mockAuth = MockCurveAuth(debug = true)
        val mockSocket = MockZMQSocket(ZMQSocketType.ROUTER, debug = true)
        val keyPair = CurveKeyPair(
            publicKey = "server-public-key".encodeToByteArray(),
            secretKey = "server-secret-key".encodeToByteArray()
        )

        mockAuth.mockFailValidation()
        val result = mockAuth.configureCurveServer(mockSocket, keyPair)
        assertFalse(result)
    }

    @Test
    fun `MockCurveAuth should configure client successfully`() {
        val mockAuth = MockCurveAuth(debug = true)
        val mockSocket = MockZMQSocket(ZMQSocketType.DEALER, debug = true)
        val serverPublicKey = "server-public-key".encodeToByteArray()
        val clientKeyPair = CurveKeyPair(
            publicKey = "client-public-key".encodeToByteArray(),
            secretKey = "client-secret-key".encodeToByteArray()
        )

        val result = mockAuth.configureCurveClient(mockSocket, serverPublicKey, clientKeyPair)
        assertTrue(result)
    }

    @Test
    fun `MockCurveAuth should fail client configuration when mocked`() {
        val mockAuth = MockCurveAuth(debug = true)
        val mockSocket = MockZMQSocket(ZMQSocketType.DEALER, debug = true)
        val serverPublicKey = "server-public-key".encodeToByteArray()
        val clientKeyPair = CurveKeyPair(
            publicKey = "client-public-key".encodeToByteArray(),
            secretKey = "client-secret-key".encodeToByteArray()
        )

        mockAuth.mockFailValidation()
        val result = mockAuth.configureCurveClient(mockSocket, serverPublicKey, clientKeyPair)
        assertFalse(result)
    }

    @Test
    fun `MockCurveAuth should validate known public keys`() {
        val mockAuth = MockCurveAuth(debug = true)
        val validKey = "valid-public-key".encodeToByteArray()
        val invalidKey = "invalid-public-key".encodeToByteArray()

        mockAuth.addValidPublicKey(validKey)

        assertTrue(mockAuth.validatePublicKey(validKey))
        assertFalse(mockAuth.validatePublicKey(invalidKey))
    }

    @Test
    fun `MockCurveAuth should validate any key when no specific keys added`() {
        val mockAuth = MockCurveAuth(debug = true)
        val anyKey = "any-public-key".encodeToByteArray()

        // When no specific valid keys are added, any key should be valid
        assertTrue(mockAuth.validatePublicKey(anyKey))
    }

    @Test
    fun `MockCurveAuth should fail validation when mocked`() {
        val mockAuth = MockCurveAuth(debug = true)
        val publicKey = "test-public-key".encodeToByteArray()

        mockAuth.mockFailValidation()
        assertFalse(mockAuth.validatePublicKey(publicKey))
    }

    @Test
    fun `MockCurveAuth should encode and decode Z85 correctly`() {
        val mockAuth = MockCurveAuth(debug = true)
        val originalData = "test-data-for-z85-encoding".encodeToByteArray()

        val encoded = mockAuth.encodeZ85(originalData)
        assertNotNull(encoded)
        assertTrue(encoded.isNotEmpty())

        val decoded = mockAuth.decodeZ85(encoded)
        assertNotNull(decoded)
        assertTrue(originalData.contentEquals(decoded))
    }

    @Test
    fun `MockCurveAuth should fail Z85 operations when mocked`() {
        val mockAuth = MockCurveAuth(debug = true)
        val testData = "test-data".encodeToByteArray()

        mockAuth.mockFailValidation()
        val encoded = mockAuth.encodeZ85(testData)
        assertEquals("", encoded)

        mockAuth.mockFailValidation()
        val decoded = mockAuth.decodeZ85("test-encoded-data")
        assertNull(decoded)
    }

    @Test
    fun `MockCurveAuth should generate key pairs successfully`() {
        val mockAuth = MockCurveAuth(debug = true)

        val keyPair = mockAuth.generateKeyPair()
        assertNotNull(keyPair)
        assertTrue(keyPair.publicKey.isNotEmpty())
        assertTrue(keyPair.secretKey.isNotEmpty())
        assertFalse(keyPair.publicKey.contentEquals(keyPair.secretKey))
    }

    @Test
    fun `MockCurveAuth should fail key generation when mocked`() {
        val mockAuth = MockCurveAuth(debug = true)

        mockAuth.mockFailKeyGeneration()
        val keyPair = mockAuth.generateKeyPair()
        assertNull(keyPair)
    }

    @Test
    fun `MockCurveAuth should generate unique key pairs`() {
        val mockAuth = MockCurveAuth(debug = true)

        val keyPair1 = mockAuth.generateKeyPair()
        val keyPair2 = mockAuth.generateKeyPair()

        assertNotNull(keyPair1)
        assertNotNull(keyPair2)
        assertNotEquals(keyPair1, keyPair2)
        assertFalse(keyPair1.publicKey.contentEquals(keyPair2.publicKey))
        assertFalse(keyPair1.secretKey.contentEquals(keyPair2.secretKey))
    }

    @Test
    fun `CurveKeyPair should handle equality correctly`() {
        val publicKey1 = "public-key-1".encodeToByteArray()
        val secretKey1 = "secret-key-1".encodeToByteArray()
        val publicKey2 = "public-key-2".encodeToByteArray()
        val secretKey2 = "secret-key-2".encodeToByteArray()

        val keyPair1 = CurveKeyPair(publicKey1, secretKey1)
        val keyPair1Copy = CurveKeyPair(publicKey1.copyOf(), secretKey1.copyOf())
        val keyPair2 = CurveKeyPair(publicKey2, secretKey2)

        assertEquals(keyPair1, keyPair1Copy)
        assertNotEquals(keyPair1, keyPair2)
        assertEquals(keyPair1.hashCode(), keyPair1Copy.hashCode())
    }

    @Test
    fun `authentication flow should work with valid keys`() {
        val mockAuth = MockCurveAuth(debug = true)

        // Generate server key pair
        val serverKeyPair = mockAuth.generateKeyPair()
        assertNotNull(serverKeyPair)

        // Generate client key pair
        val clientKeyPair = mockAuth.generateKeyPair()
        assertNotNull(clientKeyPair)

        // Add server public key as valid
        mockAuth.addValidPublicKey(serverKeyPair.publicKey)

        // Create sockets
        val serverSocket = MockZMQSocket(ZMQSocketType.ROUTER, debug = true)
        val clientSocket = MockZMQSocket(ZMQSocketType.DEALER, debug = true)

        // Configure server
        assertTrue(mockAuth.configureCurveServer(serverSocket, serverKeyPair))

        // Configure client
        assertTrue(mockAuth.configureCurveClient(clientSocket, serverKeyPair.publicKey, clientKeyPair))

        // Validate client public key on server side
        assertTrue(mockAuth.validatePublicKey(clientKeyPair.publicKey))
    }

    @Test
    fun `authentication should fail with invalid server key`() {
        val mockAuth = MockCurveAuth(debug = true)

        val serverKeyPair = mockAuth.generateKeyPair()
        val clientKeyPair = mockAuth.generateKeyPair()
        val invalidServerKey = "invalid-server-key".encodeToByteArray()

        assertNotNull(serverKeyPair)
        assertNotNull(clientKeyPair)

        // Add only the real server key as valid
        mockAuth.addValidPublicKey(serverKeyPair.publicKey)

        val clientSocket = MockZMQSocket(ZMQSocketType.DEALER, debug = true)

        // Try to configure client with invalid server key
        assertTrue(mockAuth.configureCurveClient(clientSocket, invalidServerKey, clientKeyPair))

        // But validation of the invalid key should fail
        assertFalse(mockAuth.validatePublicKey(invalidServerKey))
    }
}
