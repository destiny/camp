package net.pxies.camp

class BraviaRemote(private val host: String, private val psk: String, private val debug: Boolean = false) {
    private val client = BraviaClient(debug = debug)
    
    suspend fun triggerPower(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.TvPower))
    }
    
    suspend fun volumeUp(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.VolumeUp))
    }
    
    suspend fun volumeDown(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.VolumeDown))
    }
    
    suspend fun mute(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Mute))
    }
    
    suspend fun up(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Up))
    }
    
    suspend fun down(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Down))
    }
    
    suspend fun left(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Left))
    }
    
    suspend fun right(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Right))
    }
    
    suspend fun confirm(): BraviaResponse {
        return client.sendRemoteRequest(BraviaRequest.Remote(host, psk, BraviaRemoteCode.Confirm))
    }
    
    fun close() {
        client.close()
    }
}