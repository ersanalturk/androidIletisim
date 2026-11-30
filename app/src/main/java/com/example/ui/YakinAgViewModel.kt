package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.MessageEntity
import com.example.data.local.PeerEntity
import com.example.p2p.ConnectedSessionInfo
import com.example.p2p.ConnectionPhase
import com.example.p2p.DiscoveredPeer
import com.example.p2p.PermissionHelper
import com.example.p2p.TransportType
import com.example.YakinAgApplication
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val localDeviceName: String = "Android Cihaz",
    val selectedTransport: TransportType = TransportType.WIFI_DIRECT,
    val phase: ConnectionPhase = ConnectionPhase.IDLE,
    val statusMessage: String? = null,
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val savedPeers: List<PeerEntity> = emptyList(),
    val activeSession: ConnectedSessionInfo? = null,
    val isPeerTyping: Boolean = false,
    val isWifiEnabled: Boolean = false,
    val isWifiP2pSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val isBluetoothSupported: Boolean = true,
    val hasRequiredPermissions: Boolean = false
)

class YakinAgViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as YakinAgApplication
    private val coordinator = app.coordinator
    private val prefs = app.preferencesRepository

    private val _permissionRefreshTick = MutableStateFlow(0)
    private val _selectedChatPeerId = MutableStateFlow<String?>(null)
    val selectedChatPeerId: StateFlow<String?> = _selectedChatPeerId.asStateFlow()

    private val _navigateToChatEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val navigateToChatEvents: SharedFlow<String> = _navigateToChatEvents.asSharedFlow()

    private var lastAutoOpenedSessionPeerId: String? = null

    private val transportDataFlow = combine(
        coordinator.selectedTransport,
        coordinator.wifiPeers,
        coordinator.wifiPhase,
        coordinator.wifiStatus,
        coordinator.bluetoothPeers,
        coordinator.bluetoothPhase,
        coordinator.bluetoothStatus
    ) { values ->
        val transport = values[0] as TransportType
        @Suppress("UNCHECKED_CAST")
        val wifiPeers = values[1] as List<DiscoveredPeer>
        val wifiPhase = values[2] as ConnectionPhase
        val wifiStatus = values[3] as String?
        @Suppress("UNCHECKED_CAST")
        val btPeers = values[4] as List<DiscoveredPeer>
        val btPhase = values[5] as ConnectionPhase
        val btStatus = values[6] as String?

        TransportSnapshot(
            transport = transport,
            peers = if (transport == TransportType.WIFI_DIRECT) wifiPeers else btPeers,
            phase = if (transport == TransportType.WIFI_DIRECT) wifiPhase else btPhase,
            status = if (transport == TransportType.WIFI_DIRECT) wifiStatus else btStatus
        )
    }

    private val radioStateFlow = combine(
        coordinator.isWifiEnabled,
        coordinator.isWifiP2pSupported,
        coordinator.isBluetoothEnabled,
        coordinator.isBluetoothSupported,
        _permissionRefreshTick
    ) { wifiOn, wifiSupported, btOn, btSupported, _ ->
        RadioSnapshot(wifiOn, wifiSupported, btOn, btSupported)
    }

    val uiState: StateFlow<MainUiState> = combine(
        prefs.deviceNameFlow,
        transportDataFlow,
        coordinator.savedPeers,
        coordinator.activeSession,
        coordinator.isPeerTyping,
        radioStateFlow
    ) { values ->
        val deviceName = values[0] as String
        val tSnap = values[1] as TransportSnapshot
        @Suppress("UNCHECKED_CAST")
        val saved = values[2] as List<PeerEntity>
        val session = values[3] as ConnectedSessionInfo?
        val typing = values[4] as Boolean
        val rSnap = values[5] as RadioSnapshot

        MainUiState(
            localDeviceName = deviceName,
            selectedTransport = tSnap.transport,
            phase = tSnap.phase,
            statusMessage = tSnap.status,
            discoveredPeers = tSnap.peers,
            savedPeers = saved,
            activeSession = session,
            isPeerTyping = typing,
            isWifiEnabled = rSnap.wifiEnabled,
            isWifiP2pSupported = rSnap.wifiSupported,
            isBluetoothEnabled = rSnap.btEnabled,
            isBluetoothSupported = rSnap.btSupported,
            hasRequiredPermissions = PermissionHelper.hasPermissions(app, tSnap.transport)
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState()
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeChatMessages: StateFlow<List<MessageEntity>> = _selectedChatPeerId
        .flatMapLatest { peerId ->
            if (peerId == null) flowOf(emptyList())
            else coordinator.observeMessages(peerId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val activeChatPeer: StateFlow<PeerEntity?> = combine(
        _selectedChatPeerId,
        coordinator.savedPeers
    ) { peerId, peers ->
        if (peerId == null) null else peers.firstOrNull { it.peerId == peerId }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    init {
        viewModelScope.launch {
            coordinator.activeSession.collect { session ->
                if (session != null && session.peerId != lastAutoOpenedSessionPeerId) {
                    lastAutoOpenedSessionPeerId = session.peerId
                    _selectedChatPeerId.value = session.peerId
                    coordinator.setActiveChatPeer(session.peerId)
                    _navigateToChatEvents.tryEmit(session.peerId)
                } else if (session == null) {
                    lastAutoOpenedSessionPeerId = null
                }
            }
        }
    }

    fun refreshPermissionsAndRadios() {
        coordinator.refreshRadioStates()
        _permissionRefreshTick.value += 1
    }

    fun selectTransport(transport: TransportType) {
        coordinator.selectTransport(transport)
        _permissionRefreshTick.value += 1
    }

    fun updateLocalDeviceName(newName: String) {
        viewModelScope.launch {
            prefs.setDeviceName(newName)
        }
    }

    fun toggleDiscovery() {
        val currentPhase = uiState.value.phase
        if (currentPhase == ConnectionPhase.DISCOVERING) {
            coordinator.stopDiscovery()
        } else {
            coordinator.startDiscovery()
        }
    }

    fun createWifiDirectGroup() {
        coordinator.createWifiDirectGroup()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        coordinator.connectToPeer(peer)
    }

    fun openChat(peerId: String) {
        _selectedChatPeerId.value = peerId
        coordinator.setActiveChatPeer(peerId)
    }

    fun closeChatSelection() {
        _selectedChatPeerId.value = null
        coordinator.setActiveChatPeer(null)
    }

    fun disconnectSession() {
        coordinator.disconnectActiveSession()
    }

    fun sendMessage(text: String) {
        val peerId = _selectedChatPeerId.value ?: uiState.value.activeSession?.peerId ?: return
        viewModelScope.launch {
            coordinator.sendTextMessage(peerId, text)
        }
    }

    fun sendImage(uri: Uri) {
        val peerId = _selectedChatPeerId.value ?: uiState.value.activeSession?.peerId ?: return
        viewModelScope.launch {
            coordinator.sendImageMessage(peerId, uri)
        }
    }

    fun onTypingChanged(isTyping: Boolean) {
        coordinator.sendTypingIndicator(isTyping)
    }

    fun clearChatHistory(peerId: String) {
        viewModelScope.launch {
            coordinator.clearConversation(peerId)
        }
    }

    private data class TransportSnapshot(
        val transport: TransportType,
        val peers: List<DiscoveredPeer>,
        val phase: ConnectionPhase,
        val status: String?
    )

    private data class RadioSnapshot(
        val wifiEnabled: Boolean,
        val wifiSupported: Boolean,
        val btEnabled: Boolean,
        val btSupported: Boolean
    )
}
