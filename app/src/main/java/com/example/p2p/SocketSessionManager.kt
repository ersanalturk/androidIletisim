package com.example.p2p

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter

class SocketSessionManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private var activeClosable: Closeable? = null
    private var writer: BufferedWriter? = null
    private var readJob: Job? = null
    private var heartbeatJob: Job? = null

    private val _incomingPackets = MutableSharedFlow<P2pPacket>(extraBufferCapacity = 64)
    val incomingPackets: SharedFlow<P2pPacket> = _incomingPackets.asSharedFlow()

    private val _sessionClosed = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val sessionClosed: SharedFlow<String> = _sessionClosed.asSharedFlow()

    @Volatile
    var isConnected: Boolean = false
        private set

    fun attachStream(
        closable: Closeable,
        inputStream: InputStream,
        outputStream: OutputStream,
        localNodeId: String,
        localDeviceName: String
    ) {
        closeQuietly(notify = false)

        activeClosable = closable
        writer = BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8))
        isConnected = true

        readJob = scope.launch {
            try {
                // Send immediate HELLO handshake
                sendPacket(P2pPacket.Hello(nodeId = localNodeId, name = localDeviceName))

                val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
                while (isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val packet = P2pPacket.fromJsonLine(line) ?: continue
                    if (packet is P2pPacket.Ping) {
                        sendPacket(P2pPacket.Pong)
                    } else if (packet !is P2pPacket.Pong) {
                        _incomingPackets.tryEmit(packet)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Stream read ended: ${e.message}")
            } finally {
                if (isConnected) {
                    closeQuietly(notify = true, reason = "Bağlantı sonlandırıldı")
                }
            }
        }

        heartbeatJob = scope.launch {
            while (isActive && isConnected) {
                delay(12_000L)
                if (isConnected) {
                    val ok = sendPacket(P2pPacket.Ping)
                    if (!ok) break
                }
            }
        }
    }

    suspend fun sendPacket(packet: P2pPacket): Boolean = withContext(Dispatchers.IO) {
        val currentWriter = writer ?: return@withContext false
        if (!isConnected) return@withContext false

        writeMutex.withLock {
            runCatching {
                currentWriter.write(packet.toJsonLine())
                currentWriter.newLine()
                currentWriter.flush()
                true
            }.getOrElse { e ->
                Log.w(TAG, "Failed to write packet: ${e.message}")
                closeQuietly(notify = true, reason = "Veri gönderimi kesildi")
                false
            }
        }
    }

    fun closeQuietly(notify: Boolean = true, reason: String = "Bağlantı kesildi") {
        val wasConnected = isConnected
        isConnected = false
        readJob?.cancel()
        heartbeatJob?.cancel()
        readJob = null
        heartbeatJob = null
        runCatching { writer?.close() }
        runCatching { activeClosable?.close() }
        writer = null
        activeClosable = null
        if (notify && wasConnected) {
            _sessionClosed.tryEmit(reason)
        }
    }

    companion object {
        private const val TAG = "SocketSessionManager"
    }
}
