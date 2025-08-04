package net.pxies.camp.core

import kotlinx.serialization.Serializable

/**
 * Configuration structure for hub-config.yaml
 * Designed for contained environments with direct key management
 */
@Serializable
data class HubConfigFile(
    val hub: HubSettings,
    val gateway: GatewaySettings,
    val devices: List<DeviceSettings>
)

@Serializable
data class HubSettings(
    val nodeId: String,
    val keys: HubKeys
)

@Serializable
data class HubKeys(
    val publicKey: String,  // Hub's Curve25519 public key (Z85 encoded)
    val privateKey: String  // Hub's Curve25519 private key (Z85 encoded)
)

@Serializable
data class GatewaySettings(
    val address: String,     // Gateway ZMQ address (e.g., "tcp://192.168.1.10:5555")
    val publicKey: String    // Gateway's public key (Z85 encoded) - NEVER store gateway's private key
)

@Serializable
data class DeviceSettings(
    val id: String,
    val name: String,
    val type: String,        // Device type (e.g., "bravia")
    val host: String,        // Device IP/hostname
    val authKey: String,     // Device-specific authentication key
    val enabled: Boolean = true,
    val tags: List<String> = emptyList()
)