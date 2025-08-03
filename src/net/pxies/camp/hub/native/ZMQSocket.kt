@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package net.pxies.camp.hub.native

import kotlinx.cinterop.*
import zmq.*
import net.pxies.camp.core.Colors
import platform.posix.size_t

sealed class ZMQResult {
    data class Success(val data: ByteArray) : ZMQResult()
    data class Error(val message: String, val errno: Int) : ZMQResult()
}

enum class ZMQSocketType(val value: Int) {
    DEALER(ZMQ_DEALER),
    ROUTER(ZMQ_ROUTER),
    PUB(ZMQ_PUB),
    SUB(ZMQ_SUB),
    PUSH(ZMQ_PUSH),
    PULL(ZMQ_PULL)
}

class ZMQSocket(
    private val socketType: ZMQSocketType,
    private val debug: Boolean = false
) {
    private var context: COpaquePointer? = null
    private var socket: COpaquePointer? = null
    private var isConnected = false

    init {
        initializeSocket()
    }

    private fun debugLog(message: String) {
        if (debug) {
            println("${Colors.YELLOW}[ZMQ]${Colors.RESET} $message")
        }
    }

    private fun initializeSocket() {
        try {
            // Create ZMQ context
            context = zmq_ctx_new()
            if (context == null) {
                throw RuntimeException("Failed to create ZMQ context")
            }

            // Create socket
            socket = zmq_socket(context, socketType.value)
            if (socket == null) {
                val errno = zmq_errno()
                throw RuntimeException("Failed to create ZMQ socket: errno=$errno")
            }

            debugLog("Created ${socketType.name} socket")
        } catch (e: Exception) {
            cleanup()
            throw e
        }
    }

    fun setSocketOption(option: Int, value: String): Boolean {
        val sock = socket ?: return false
        
        return value.encodeToByteArray().usePinned { pinned ->
            val result = zmq_setsockopt(sock, option, pinned.addressOf(0), value.length.convert<size_t>())
            if (result != 0) {
                val errno = zmq_errno()
                debugLog("Failed to set socket option $option: errno=$errno")
                false
            } else {
                debugLog("Set socket option $option = $value")
                true
            }
        }
    }

    fun setSocketOption(option: Int, value: ByteArray): Boolean {
        val sock = socket ?: return false
        
        return value.usePinned { pinned ->
            val result = zmq_setsockopt(sock, option, pinned.addressOf(0), value.size.convert<size_t>())
            if (result != 0) {
                val errno = zmq_errno()
                debugLog("Failed to set socket option $option: errno=$errno")
                false
            } else {
                debugLog("Set socket option $option (${value.size} bytes)")
                true
            }
        }
    }

    fun setSocketOption(option: Int, value: Int): Boolean {
        val sock = socket ?: return false
        
        return memScoped {
            val intValue = alloc<IntVar>()
            intValue.value = value
            val result = zmq_setsockopt(sock, option, intValue.ptr, sizeOf<IntVar>().convert<size_t>())
            if (result != 0) {
                val errno = zmq_errno()
                debugLog("Failed to set socket option $option: errno=$errno")
                false
            } else {
                debugLog("Set socket option $option = $value")
                true
            }
        }
    }

    fun connect(address: String): Boolean {
        val sock = socket ?: return false
        
        val result = zmq_connect(sock, address)
        if (result != 0) {
            val errno = zmq_errno()
            debugLog("Failed to connect to $address: errno=$errno")
            return false
        }
        
        isConnected = true
        debugLog("Connected to $address")
        return true
    }

    fun bind(address: String): Boolean {
        val sock = socket ?: return false
        
        val result = zmq_bind(sock, address)
        if (result != 0) {
            val errno = zmq_errno()
            debugLog("Failed to bind to $address: errno=$errno")
            return false
        }
        
        isConnected = true
        debugLog("Bound to $address")
        return true
    }

    fun disconnect(address: String): Boolean {
        val sock = socket ?: return false
        
        val result = zmq_disconnect(sock, address)
        if (result != 0) {
            val errno = zmq_errno()
            debugLog("Failed to disconnect from $address: errno=$errno")
            return false
        }
        
        isConnected = false
        debugLog("Disconnected from $address")
        return true
    }

    fun send(data: ByteArray, flags: Int = 0): Boolean {
        val sock = socket ?: return false
        
        return data.usePinned { pinned ->
            val result = zmq_send(sock, pinned.addressOf(0), data.size.convert<size_t>(), flags)
            if (result < 0) {
                val errno = zmq_errno()
                debugLog("Failed to send message: errno=$errno")
                false
            } else {
                debugLog("Sent ${data.size} bytes")
                true
            }
        }
    }

    fun sendString(message: String, flags: Int = 0): Boolean {
        return send(message.encodeToByteArray(), flags)
    }

    fun receive(flags: Int = 0): ZMQResult {
        val sock = socket ?: return ZMQResult.Error("Socket not initialized", -1)
        
        return memScoped {
            // Allocate message structure
            val msg = alloc<zmq_msg_t>()
            
            // Initialize message
            val initResult = zmq_msg_init(msg.ptr)
            if (initResult != 0) {
                val errno = zmq_errno()
                return ZMQResult.Error("Failed to initialize message: errno=$errno", errno)
            }

            try {
                // Receive message
                val recvResult = zmq_msg_recv(msg.ptr, sock, flags)
                if (recvResult < 0) {
                    val errno = zmq_errno()
                    return ZMQResult.Error("Failed to receive message: errno=$errno", errno)
                }

                // Get message data
                val size = zmq_msg_size(msg.ptr).toInt()
                val dataPtr = zmq_msg_data(msg.ptr)
                
                if (dataPtr == null || size == 0) {
                    return ZMQResult.Success(ByteArray(0))
                }

                // Copy data to ByteArray
                val data = ByteArray(size)
                data.usePinned { pinned ->
                    platform.posix.memcpy(pinned.addressOf(0), dataPtr, size.convert<size_t>())
                }

                debugLog("Received $size bytes")
                return ZMQResult.Success(data)
                
            } finally {
                // Clean up message
                zmq_msg_close(msg.ptr)
            }
        }
    }

    fun receiveString(flags: Int = 0): ZMQResult {
        return when (val result = receive(flags)) {
            is ZMQResult.Success -> ZMQResult.Success(result.data.decodeToString().encodeToByteArray())
            is ZMQResult.Error -> result
        }
    }

    fun poll(timeout: Long): Boolean {
        val sock = socket ?: return false
        
        return memScoped {
            val pollItem = alloc<zmq_pollitem_t>()
            pollItem.socket = sock
            pollItem.events = ZMQ_POLLIN.convert()
            pollItem.revents = 0.convert()
            
            val result = zmq_poll(pollItem.ptr, 1, timeout.toInt())
            if (result < 0) {
                val errno = zmq_errno()
                debugLog("Poll failed: errno=$errno")
                return false
            }
            
            result > 0 && (pollItem.revents.toInt() and ZMQ_POLLIN) != 0
        }
    }

    fun isSocketConnected(): Boolean = isConnected

    fun cleanup() {
        socket?.let { sock ->
            zmq_close(sock)
            socket = null
        }
        
        context?.let { ctx ->
            zmq_ctx_term(ctx)
            context = null
        }
        
        isConnected = false
        debugLog("Socket cleaned up")
    }

    fun close() = cleanup()
}