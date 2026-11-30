package com.example.p2p

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.data.local.MessageDeliveryStatus
import com.example.data.local.MessageEntity
import com.example.data.local.MessagingDao
import com.example.data.local.PeerEntity
import com.example.data.local.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

class P2pCoordinator(
    private val context: Context,
    private val dao: MessagingDao,
    val prefs: UserPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionManager = SocketSessionManager()

    private val wifiEngine = WifiDirectEngine(
        context = context,
        sessionManager = sessionManager,
        getNodeIdentity = { prefs.getOrCreateLocalNodeId() to prefs.getDeviceNameSnapshot() }
    )

    private val bluetoothEngine = BluetoothDirectEngine(
        context = context,
        sessionManager = sessionManager,
        getNodeIdentity = { prefs.getOrCreateLocalNodeId() to prefs.getDeviceNameSnapshot() }
    )

    private val _selectedTransport = MutableStateFlow(TransportType.WIFI_DIRECT)
    val selectedTransport: StateFlow<TransportType> = _selectedTransport.asStateFlow()

    private val _activeSession = MutableStateFlow<ConnectedSessionInfo?>(null)
    val activeSession: StateFlow<ConnectedSessionInfo?> = _activeSession.asStateFlow()

    private val _isPeerTyping = MutableStateFlow(false)
    val isPeerTyping: StateFlow<Boolean> = _isPeerTyping.asStateFlow()

    private var typingResetJob: Job? = null
    private var activeChatPeerId: String? = null

    val wifiPeers: StateFlow<List<DiscoveredPeer>> = wifiEngine.peers
    val wifiPhase: StateFlow<ConnectionPhase> = wifiEngine.phase
    val wifiStatus: StateFlow<String?> = wifiEngine.statusMessage
    val isWifiEnabled: StateFlow<Boolean> = wifiEngine.isWifiEnabled
    val isWifiP2pSupported: StateFlow<Boolean> = wifiEngine.isP2pSupported

    val bluetoothPeers: StateFlow<List<DiscoveredPeer>> = bluetoothEngine.peers
    val bluetoothPhase: StateFlow<ConnectionPhase> = bluetoothEngine.phase
    val bluetoothStatus: StateFlow<String?> = bluetoothEngine.statusMessage
    val isBluetoothEnabled: StateFlow<Boolean> = bluetoothEngine.isBluetoothEnabled
    val isBluetoothSupported: StateFlow<Boolean> = bluetoothEngine.isSupported

    val savedPeers: Flow<List<PeerEntity>> = dao.observePeers()

    init {
        wifiEngine.initialize()
        bluetoothEngine.initialize()

        scope.launch {
            wifiEngine.activeSession.collect { session ->
                if (session != null) {
                    _activeSession.value = session
                    ensurePeerSaved(session)
                } else if (_activeSession.value?.transport == TransportType.WIFI_DIRECT) {
                    _activeSession.value = null
                }
            }
        }

        scope.launch {
            bluetoothEngine.activeSession.collect { session ->
                if (session != null) {
                    _activeSession.value = session
                    ensurePeerSaved(session)
                } else if (_activeSession.value?.transport == TransportType.BLUETOOTH) {
                    _activeSession.value = null
                }
            }
        }

        scope.launch {
            sessionManager.incomingPackets.collect { packet ->
                handleIncomingPacket(packet)
            }
        }

        scope.launch {
            sessionManager.sessionClosed.collect {
                _isPeerTyping.value = false
                wifiEngine.clearSessionUiState()
                bluetoothEngine.clearSessionUiState()
                _activeSession.value = null
            }
        }
    }

    fun observeMessages(peerId: String): Flow<List<MessageEntity>> = dao.observeMessagesForPeer(peerId)

    fun setActiveChatPeer(peerId: String?) {
        activeChatPeerId = peerId
        if (peerId != null) {
            scope.launch { dao.clearUnread(peerId) }
        }
    }

    fun selectTransport(transport: TransportType) {
        _selectedTransport.value = transport
        if (transport == TransportType.BLUETOOTH) {
            bluetoothEngine.refreshBluetoothState()
            bluetoothEngine.startListeningServer()
        } else {
            wifiEngine.refreshWifiState()
        }
    }

    fun refreshRadioStates() {
        wifiEngine.refreshWifiState()
        bluetoothEngine.refreshBluetoothState()
        bluetoothEngine.startListeningServer()
    }

    fun startDiscovery() {
        when (_selectedTransport.value) {
            TransportType.WIFI_DIRECT -> wifiEngine.startDiscovery()
            TransportType.BLUETOOTH -> bluetoothEngine.startDiscovery()
        }
    }

    fun stopDiscovery() {
        when (_selectedTransport.value) {
            TransportType.WIFI_DIRECT -> wifiEngine.stopDiscovery()
            TransportType.BLUETOOTH -> bluetoothEngine.stopDiscovery()
        }
    }

    fun createWifiDirectGroup() {
        wifiEngine.createGroupHost()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        when (peer.transport) {
            TransportType.WIFI_DIRECT -> wifiEngine.connectToPeer(peer)
            TransportType.BLUETOOTH -> bluetoothEngine.connectToPeer(peer)
        }
    }

    fun disconnectActiveSession() {
        when (_activeSession.value?.transport) {
            TransportType.WIFI_DIRECT -> wifiEngine.disconnect()
            TransportType.BLUETOOTH -> bluetoothEngine.disconnect()
            null -> {
                wifiEngine.disconnect()
                bluetoothEngine.disconnect()
            }
        }
        _activeSession.value = null
        _isPeerTyping.value = false
    }

    suspend fun sendTextMessage(peerId: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        val nodeId = prefs.getOrCreateLocalNodeId()
        val myName = prefs.getDeviceNameSnapshot()
        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val entity = MessageEntity(
            id = messageId,
            peerId = peerId,
            senderName = myName,
            text = trimmed,
            imageBase64 = null,
            isFromMe = true,
            timestamp = now,
            status = MessageDeliveryStatus.SENDING.name
        )
        dao.insertMessage(entity)
        updatePeerLastMessage(peerId, trimmed, now, incrementUnread = false)

        val packet = P2pPacket.Message(
            messageId = messageId,
            senderId = nodeId,
            senderName = myName,
            text = trimmed,
            imageBase64 = null,
            timestamp = now
        )
        val sent = sessionManager.sendPacket(packet)
        dao.updateMessageStatus(
            messageId,
            if (sent) MessageDeliveryStatus.SENT.name else MessageDeliveryStatus.FAILED.name
        )
    }

    suspend fun sendImageMessage(peerId: String, imageUri: Uri, caption: String = "") {
        val base64 = compressUriToBase64(imageUri) ?: return
        val nodeId = prefs.getOrCreateLocalNodeId()
        val myName = prefs.getDeviceNameSnapshot()
        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val preview = caption.trim().ifEmpty { "[Fotoğraf]" }

        val entity = MessageEntity(
            id = messageId,
            peerId = peerId,
            senderName = myName,
            text = caption.trim(),
            imageBase64 = base64,
            isFromMe = true,
            timestamp = now,
            status = MessageDeliveryStatus.SENDING.name
        )
        dao.insertMessage(entity)
        updatePeerLastMessage(peerId, preview, now, incrementUnread = false)

        val packet = P2pPacket.Message(
            messageId = messageId,
            senderId = nodeId,
            senderName = myName,
            text = caption.trim(),
            imageBase64 = base64,
            timestamp = now
        )
        val sent = sessionManager.sendPacket(packet)
        dao.updateMessageStatus(
            messageId,
            if (sent) MessageDeliveryStatus.SENT.name else MessageDeliveryStatus.FAILED.name
        )
    }

    fun sendTypingIndicator(isTyping: Boolean) {
        if (!sessionManager.isConnected) return
        scope.launch {
            sessionManager.sendPacket(P2pPacket.Typing(isTyping))
        }
    }

    suspend fun clearConversation(peerId: String) {
        dao.deleteMessagesForPeer(peerId)
        val existing = dao.getPeerById(peerId)
        if (existing != null) {
            dao.upsertPeer(existing.copy(lastMessagePreview = "", unreadCount = 0))
        }
    }

    private suspend fun handleIncomingPacket(packet: P2pPacket) {
        val session = _activeSession.value
        when (packet) {
            is P2pPacket.Hello -> {
                if (session != null) {
                    val stablePeerId = packet.nodeId.ifBlank { session.peerId }
                    val updated = session.copy(
                        peerId = stablePeerId,
                        peerName = packet.name.ifBlank { session.peerName }
                    )
                    _activeSession.value = updated
                    when (session.transport) {
                        TransportType.WIFI_DIRECT ->
                            wifiEngine.updateActiveSessionPeerMeta(stablePeerId, updated.peerName)
                        TransportType.BLUETOOTH ->
                            bluetoothEngine.updateActiveSessionPeerMeta(stablePeerId, updated.peerName)
                    }
                    ensurePeerSaved(updated)
                }
            }

            is P2pPacket.Message -> {
                val peerId = session?.peerId ?: packet.senderId.ifBlank { "unknown-peer" }
                val senderName = packet.senderName.ifBlank { session?.peerName ?: "Cihaz" }
                val entity = MessageEntity(
                    id = packet.messageId.ifBlank { UUID.randomUUID().toString() },
                    peerId = peerId,
                    senderName = senderName,
                    text = packet.text,
                    imageBase64 = packet.imageBase64,
                    isFromMe = false,
                    timestamp = packet.timestamp,
                    status = MessageDeliveryStatus.DELIVERED.name
                )
                dao.insertMessage(entity)
                val preview = packet.text.ifBlank { "[Fotoğraf]" }
                val incrementUnread = activeChatPeerId != peerId
                updatePeerLastMessage(peerId, preview, packet.timestamp, incrementUnread)
                _isPeerTyping.value = false

                // Send delivery confirmation back to sender
                if (packet.messageId.isNotBlank()) {
                    sessionManager.sendPacket(P2pPacket.Ack(packet.messageId))
                }
            }

            is P2pPacket.Ack -> {
                if (packet.messageId.isNotBlank()) {
                    dao.updateMessageStatus(packet.messageId, MessageDeliveryStatus.DELIVERED.name)
                }
            }

            is P2pPacket.Typing -> {
                _isPeerTyping.value = packet.isTyping
                typingResetJob?.cancel()
                if (packet.isTyping) {
                    typingResetJob = scope.launch {
                        delay(4_000L)
                        _isPeerTyping.value = false
                    }
                }
            }

            P2pPacket.Ping, P2pPacket.Pong -> Unit
        }
    }

    private suspend fun ensurePeerSaved(session: ConnectedSessionInfo) {
        val existing = dao.getPeerById(session.peerId)
        dao.upsertPeer(
            PeerEntity(
                peerId = session.peerId,
                displayName = session.peerName,
                deviceAddress = session.peerAddress,
                transportType = session.transport.name,
                lastMessagePreview = existing?.lastMessagePreview ?: "",
                lastMessageTime = existing?.lastMessageTime ?: System.currentTimeMillis(),
                unreadCount = existing?.unreadCount ?: 0
            )
        )
    }

    private suspend fun updatePeerLastMessage(
        peerId: String,
        preview: String,
        timestamp: Long,
        incrementUnread: Boolean
    ) {
        val existing = dao.getPeerById(peerId)
        val session = _activeSession.value
        val displayName = existing?.displayName
            ?: session?.peerName
            ?: "Cihaz"
        val address = existing?.deviceAddress ?: session?.peerAddress ?: peerId
        val transport = existing?.transportType ?: (session?.transport ?: _selectedTransport.value).name

        dao.upsertPeer(
            PeerEntity(
                peerId = peerId,
                displayName = displayName,
                deviceAddress = address,
                transportType = transport,
                lastMessagePreview = preview.take(80),
                lastMessageTime = timestamp,
                unreadCount = if (incrementUnread) (existing?.unreadCount ?: 0) + 1 else 0
            )
        )
    }

    private suspend fun compressUriToBase64(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            val maxDim = 960
            var sampleSize = 1
            while (boundsOptions.outWidth / sampleSize > maxDim ||
                boundsOptions.outHeight / sampleSize > maxDim
            ) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext null

            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 68, out)
            bitmap.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }
}
