package net.pxies.camp.hub.native

import kotlin.test.*

class KeyManagerTest {

    @Test
    fun `MockKeyManager should handle node key pair operations`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        // Initially no key pair
        assertFalse(mockKeyManager.hasNodeKeyPair())
        assertNull(mockKeyManager.getNodeKeyPair())
        assertNull(mockKeyManager.getNodePublicKeyZ85())

        // Generate key pair
        assertTrue(mockKeyManager.generateNodeKeyPair("test-node-123"))
        assertTrue(mockKeyManager.hasNodeKeyPair())

        val keyPair = mockKeyManager.getNodeKeyPair()
        assertNotNull(keyPair)
        assertTrue(keyPair.publicKey.isNotEmpty())
        assertTrue(keyPair.secretKey.isNotEmpty())

        val publicKeyZ85 = mockKeyManager.getNodePublicKeyZ85()
        assertNotNull(publicKeyZ85)
        assertTrue(publicKeyZ85.isNotEmpty())
    }

    @Test
    fun `MockKeyManager should fail operations when mocked`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        mockKeyManager.mockFailOperations()
        assertFalse(mockKeyManager.generateNodeKeyPair("test-node"))

        mockKeyManager.mockFailOperations()
        assertNull(mockKeyManager.getNodeKeyPair())

        mockKeyManager.mockFailOperations()
        assertNull(mockKeyManager.getNodePublicKeyZ85())
    }

    @Test
    fun `MockKeyManager should handle trusted gateways`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        // Initially no trusted gateways
        assertTrue(mockKeyManager.listTrustedGateways().isEmpty())
        assertNull(mockKeyManager.getTrustedGateway("tcp://gateway1:5555"))

        // Add trusted gateway
        val gateway1 = TrustedGateway(
            address = "tcp://gateway1:5555",
            publicKeyZ85 = "gateway1-public-key-z85",
            name = "Main Gateway"
        )
        mockKeyManager.mockTrustedGateway("tcp://gateway1:5555", gateway1)

        val retrievedGateway = mockKeyManager.getTrustedGateway("tcp://gateway1:5555")
        assertNotNull(retrievedGateway)
        assertEquals(gateway1.address, retrievedGateway.address)
        assertEquals(gateway1.publicKeyZ85, retrievedGateway.publicKeyZ85)
        assertEquals(gateway1.name, retrievedGateway.name)

        // Add via method
        assertTrue(mockKeyManager.addTrustedGateway(
            "tcp://gateway2:5555",
            "gateway2-public-key-z85",
            "Secondary Gateway"
        ))

        val gateways = mockKeyManager.listTrustedGateways()
        assertEquals(2, gateways.size)
    }

    @Test
    fun `MockKeyManager should fail trusted gateway operations when mocked`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        mockKeyManager.mockFailOperations()
        assertNull(mockKeyManager.getTrustedGateway("tcp://gateway:5555"))

        mockKeyManager.mockFailOperations()
        assertFalse(mockKeyManager.addTrustedGateway(
            "tcp://gateway:5555",
            "public-key",
            "Gateway"
        ))
    }

    @Test
    fun `MockKeyManager should handle multiple trusted gateways`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        val gateway1 = TrustedGateway("tcp://gateway1:5555", "key1", "Gateway 1")
        val gateway2 = TrustedGateway("tcp://gateway2:5555", "key2", "Gateway 2")
        val gateway3 = TrustedGateway("tcp://gateway3:5555", "key3", null)

        mockKeyManager.mockTrustedGateway(gateway1.address, gateway1)
        mockKeyManager.mockTrustedGateway(gateway2.address, gateway2)
        mockKeyManager.mockTrustedGateway(gateway3.address, gateway3)

        val gateways = mockKeyManager.listTrustedGateways()
        assertEquals(3, gateways.size)

        assertTrue(gateways.any { it.address == gateway1.address && it.name == "Gateway 1" })
        assertTrue(gateways.any { it.address == gateway2.address && it.name == "Gateway 2" })
        assertTrue(gateways.any { it.address == gateway3.address && it.name == null })
    }

    @Test
    fun `MockKeyManager should handle node key pair mocking`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        val customKeyPair = CurveKeyPair(
            publicKey = "custom-public-key".encodeToByteArray(),
            secretKey = "custom-secret-key".encodeToByteArray()
        )

        mockKeyManager.mockNodeKeyPair(customKeyPair)

        assertTrue(mockKeyManager.hasNodeKeyPair())
        val retrievedKeyPair = mockKeyManager.getNodeKeyPair()
        assertNotNull(retrievedKeyPair)
        assertEquals(customKeyPair, retrievedKeyPair)

        val publicKeyZ85 = mockKeyManager.getNodePublicKeyZ85()
        assertEquals("custom-public-key", publicKeyZ85)
    }

    @Test
    fun `TrustedGateway should store information correctly`() {
        val gateway1 = TrustedGateway(
            address = "tcp://192.168.1.100:5555",
            publicKeyZ85 = "ABCDEF1234567890ABCDEF1234567890ABCDEF12",
            name = "Living Room Gateway"
        )

        assertEquals("tcp://192.168.1.100:5555", gateway1.address)
        assertEquals("ABCDEF1234567890ABCDEF1234567890ABCDEF12", gateway1.publicKeyZ85)
        assertEquals("Living Room Gateway", gateway1.name)

        val gateway2 = TrustedGateway(
            address = "tcp://192.168.1.200:5555",
            publicKeyZ85 = "1234567890ABCDEF1234567890ABCDEF12345678"
        )

        assertEquals("tcp://192.168.1.200:5555", gateway2.address)
        assertEquals("1234567890ABCDEF1234567890ABCDEF12345678", gateway2.publicKeyZ85)
        assertNull(gateway2.name)
    }

    @Test
    fun `MockKeyManager cleanup should work correctly`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        // Add some data
        mockKeyManager.generateNodeKeyPair("test-node")
        mockKeyManager.addTrustedGateway("tcp://gateway:5555", "key", "Gateway")

        // Cleanup should not affect mock data (as it's in-memory)
        mockKeyManager.cleanup()

        // Data should still be there in mock
        assertTrue(mockKeyManager.hasNodeKeyPair())
        assertEquals(1, mockKeyManager.listTrustedGateways().size)
    }

    @Test
    fun `key pair generation should create unique keys for different nodes`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        assertTrue(mockKeyManager.generateNodeKeyPair("node-1"))
        val keyPair1 = mockKeyManager.getNodeKeyPair()
        assertNotNull(keyPair1)

        // Generate for different node (in real implementation this would be separate instances)
        val mockKeyManager2 = MockKeyManager("/tmp/test-keys-2", debug = true)
        assertTrue(mockKeyManager2.generateNodeKeyPair("node-2"))
        val keyPair2 = mockKeyManager2.getNodeKeyPair()
        assertNotNull(keyPair2)

        // Keys should be different
        assertNotEquals(keyPair1, keyPair2)
        assertFalse(keyPair1.publicKey.contentEquals(keyPair2.publicKey))
        assertFalse(keyPair1.secretKey.contentEquals(keyPair2.secretKey))
    }

    @Test
    fun `trusted gateway operations should be idempotent`() {
        val mockKeyManager = MockKeyManager("/tmp/test-keys", debug = true)

        val gatewayAddress = "tcp://gateway:5555"
        val publicKey = "gateway-public-key"
        val name = "Test Gateway"

        // Add gateway multiple times
        assertTrue(mockKeyManager.addTrustedGateway(gatewayAddress, publicKey, name))
        assertTrue(mockKeyManager.addTrustedGateway(gatewayAddress, publicKey, name))
        assertTrue(mockKeyManager.addTrustedGateway(gatewayAddress, publicKey, name))

        // Should still have only one gateway (last one overwrites)
        val gateways = mockKeyManager.listTrustedGateways()
        assertEquals(1, gateways.size)
        assertEquals(gatewayAddress, gateways[0].address)
        assertEquals(publicKey, gateways[0].publicKeyZ85)
        assertEquals(name, gateways[0].name)
    }

    @Test
    fun `key manager should handle edge cases`() {
        val mockKeyManager = MockKeyManager("", debug = true)

        // Empty node ID
        assertTrue(mockKeyManager.generateNodeKeyPair(""))
        assertTrue(mockKeyManager.hasNodeKeyPair())

        // Empty gateway address
        assertTrue(mockKeyManager.addTrustedGateway("", "key", "name"))
        assertNotNull(mockKeyManager.getTrustedGateway(""))

        // Empty public key
        assertTrue(mockKeyManager.addTrustedGateway("tcp://gateway:5555", "", null))
        val gateway = mockKeyManager.getTrustedGateway("tcp://gateway:5555")
        assertNotNull(gateway)
        assertEquals("", gateway.publicKeyZ85)
    }
}
