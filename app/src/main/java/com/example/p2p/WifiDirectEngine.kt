package com.example.p2p

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

class WifiDirectEngine(
    private val context: Context,
    private val sessionManager: SocketSessionManager,
    private val getNodeIdentity: suspend () -> Pair<String, String>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val manager = context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null

    private var socketJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var isReceiverRegistered = false

    private val _isWifiEnabled = MutableStateFlow(wifiManager?.isWifiEnabled == true)
    val isWifiEnabled: StateFlow<Boolean> = _isWifiEnabled.asStateFlow()

    private val _isP2pSupported = MutableStateFlow(manager != null)
    val isP2pSupported: StateFlow<Boolean> = _isP2pSupported.asStateFlow()

    private val _phase = MutableStateFlow(ConnectionPhase.IDLE)
    val phase: StateFlow<ConnectionPhase> = _phase.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _activeSession = MutableStateFlow<ConnectedSessionInfo?>(null)
    val activeSession: StateFlow<ConnectedSessionInfo?> = _activeSession.asStateFlow()

    private var pendingTargetPeer: DiscoveredPeer? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    _isWifiEnabled.value = (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) ||
                        (wifiManager?.isWifiEnabled == true)
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeersSafe()
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val p2pInfo = IntentCompat.getParcelableExtra(
                        intent,
                        WifiP2pManager.EXTRA_WIFI_P2P_INFO,
                        WifiP2pInfo::class.java
                    )
                    if (p2pInfo != null) {
                        handleConnectionInfo(p2pInfo)
                    } else {
                        requestConnectionInfoSafe()
                    }
                }

                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    // Local device state refreshed
                }

                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    _isWifiEnabled.value = wifiManager?.isWifiEnabled == true
                }
            }
        }
    }

    fun initialize() {
        if (manager != null && channel == null) {
            channel = manager.initialize(context.applicationContext, Looper.getMainLooper(), null)
        }
        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isReceiverRegistered = true
        }
        refreshWifiState()
    }

    fun refreshWifiState() {
        _isWifiEnabled.value = wifiManager?.isWifiEnabled == true
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        if (!PermissionHelper.hasPermissions(context, TransportType.WIFI_DIRECT)) {
            _statusMessage.value = "Wi-Fi Direct için yakın cihaz izni gerekli."
            return
        }
        val mgr = manager ?: run {
            _statusMessage.value = "Bu cihaz Wi-Fi Direct desteklemiyor."
            return
        }
        val ch = channel ?: mgr.initialize(context.applicationContext, Looper.getMainLooper(), null).also {
            channel = it
        }
        refreshWifiState()
        if (!_isWifiEnabled.value) {
            _statusMessage.value = "Lütfen önce Wi-Fi'ı açın (bir ağa bağlı olmanız gerekmez)."
            return
        }

        _phase.value = ConnectionPhase.DISCOVERING
        _statusMessage.value = "Yakındaki Wi-Fi Direct cihazları taranıyor…"
        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                requestPeersSafe()
            }

            override fun onFailure(reason: Int) {
                _phase.value = ConnectionPhase.ERROR
                _statusMessage.value = when (reason) {
                    WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct desteklenmiyor."
                    WifiP2pManager.BUSY -> "Wi-Fi radyo meşgul, birkaç saniye sonra tekrar deneyin."
                    else -> "Tarama başlatılamadı (kod: $reason)."
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.stopPeerDiscovery(ch, null)
        if (_phase.value == ConnectionPhase.DISCOVERING) {
            _phase.value = ConnectionPhase.IDLE
        }
    }

    @SuppressLint("MissingPermission")
    fun createGroupHost() {
        if (!PermissionHelper.hasPermissions(context, TransportType.WIFI_DIRECT)) {
            _statusMessage.value = "Grup kurmak için yakın cihaz izni gerekli."
            return
        }
        val mgr = manager ?: return
        val ch = channel ?: return
        _phase.value = ConnectionPhase.DISCOVERING
        _statusMessage.value = "Doğrudan grup oluşturuluyor…"

        mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _statusMessage.value = "Grup kuruldu! Diğer telefondan bu cihaza bağlanabilirsiniz."
                requestConnectionInfoSafe()
            }

            override fun onFailure(reason: Int) {
                if (reason == WifiP2pManager.BUSY) {
                    // Often already in a group; refresh info
                    requestConnectionInfoSafe()
                } else {
                    _statusMessage.value = "Grup kurulamadı (kod: $reason)."
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(peer: DiscoveredPeer) {
        if (!PermissionHelper.hasPermissions(context, TransportType.WIFI_DIRECT)) {
            _statusMessage.value = "Bağlanmak için yakın cihaz izni gerekli."
            return
        }
        val mgr = manager ?: return
        val ch = channel ?: return

        pendingTargetPeer = peer
        _phase.value = ConnectionPhase.CONNECTING
        _statusMessage.value = "${peer.name} cihazına bağlanılıyor…"

        val config = WifiP2pConfig().apply {
            deviceAddress = peer.address
            wps.setup = WpsInfo.PBC
        }

        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _statusMessage.value = "Bağlantı daveti gönderildi, karşı onay bekleniyor…"
            }

            override fun onFailure(reason: Int) {
                _phase.value = ConnectionPhase.ERROR
                _statusMessage.value = "Wi-Fi Direct bağlantısı başlatılamadı (kod: $reason)."
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        socketJob?.cancel()
        socketJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessionManager.closeQuietly(notify = false)
        _activeSession.value = null
        pendingTargetPeer = null

        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            mgr.cancelConnect(ch, null)
            mgr.removeGroup(ch, null)
        }
        _phase.value = ConnectionPhase.IDLE
        _statusMessage.value = null
    }

    @SuppressLint("MissingPermission")
    private fun requestPeersSafe() {
        if (!PermissionHelper.hasPermissions(context, TransportType.WIFI_DIRECT)) return
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestPeers(ch) { peerList ->
            val mapped = peerList.deviceList.map { device ->
                DiscoveredPeer(
                    id = device.deviceAddress,
                    name = device.deviceName.takeIf { it.isNotBlank() } ?: "Android Cihaz",
                    address = device.deviceAddress,
                    transport = TransportType.WIFI_DIRECT,
                    statusLabel = mapDeviceStatus(device.status),
                    isGroupOwner = device.isGroupOwner
                )
            }
            _peers.value = mapped
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfoSafe() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestConnectionInfo(ch) { info ->
            if (info != null) {
                handleConnectionInfo(info)
            }
        }
    }

    private fun handleConnectionInfo(info: WifiP2pInfo) {
        if (!info.groupFormed) {
            if (_activeSession.value != null) {
                socketJob?.cancel()
                runCatching { serverSocket?.close() }
                serverSocket = null
                sessionManager.closeQuietly(notify = true, reason = "Wi-Fi Direct grubu kapandı")
                _activeSession.value = null
                _phase.value = ConnectionPhase.IDLE
            }
            return
        }

        if (sessionManager.isConnected) return
        val ownerIp = info.groupOwnerAddress?.hostAddress

        if (info.isGroupOwner) {
            startGroupOwnerServer(ownerIp)
        } else if (!ownerIp.isNullOrBlank()) {
            startClientSocket(ownerIp)
        }
    }

    private fun startGroupOwnerServer(ownerIp: String?) {
        socketJob?.cancel()
        socketJob = scope.launch {
            try {
                runCatching { serverSocket?.close() }
                val srv = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(SOCKET_PORT))
                }
                serverSocket = srv
                Log.i(TAG, "Group owner TCP server listening on port $SOCKET_PORT")

                while (isActive) {
                    val client = srv.accept()
                    val (nodeId, deviceName) = getNodeIdentity()
                    val remoteAddr = client.inetAddress?.hostAddress ?: "peer"
                    val target = pendingTargetPeer
                    _activeSession.value = ConnectedSessionInfo(
                        peerId = target?.id ?: remoteAddr,
                        peerName = target?.name ?: "Bağlı Cihaz",
                        peerAddress = target?.address ?: remoteAddr,
                        transport = TransportType.WIFI_DIRECT,
                        hostIp = ownerIp ?: "192.168.49.1",
                        isHost = true
                    )
                    _phase.value = ConnectionPhase.CONNECTED
                    _statusMessage.value = "Wi-Fi Direct bağlantısı kuruldu!"
                    sessionManager.attachStream(
                        closable = client,
                        inputStream = client.getInputStream(),
                        outputStream = client.getOutputStream(),
                        localNodeId = nodeId,
                        localDeviceName = deviceName
                    )
                    break
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.w(TAG, "ServerSocket error: ${e.message}")
                    _phase.value = ConnectionPhase.ERROR
                    _statusMessage.value = "Soket sunucusu başlatılamadı: ${e.message}"
                }
            }
        }
    }

    private fun startClientSocket(hostAddress: String) {
        socketJob?.cancel()
        socketJob = scope.launch {
            var connectedSocket: Socket? = null
            var lastError: Exception? = null
            for (attempt in 1..10) {
                if (!isActive) break
                try {
                    val socket = Socket()
                    socket.connect(InetSocketAddress(hostAddress, SOCKET_PORT), 3000)
                    connectedSocket = socket
                    break
                } catch (e: Exception) {
                    lastError = e
                    delay(600L)
                }
            }

            val socket = connectedSocket
            if (socket != null) {
                val (nodeId, deviceName) = getNodeIdentity()
                val target = pendingTargetPeer
                _activeSession.value = ConnectedSessionInfo(
                    peerId = target?.id ?: hostAddress,
                    peerName = target?.name ?: "Grup Sahibi",
                    peerAddress = target?.address ?: hostAddress,
                    transport = TransportType.WIFI_DIRECT,
                    hostIp = hostAddress,
                    isHost = false
                )
                _phase.value = ConnectionPhase.CONNECTED
                _statusMessage.value = "Wi-Fi Direct bağlantısı kuruldu!"
                sessionManager.attachStream(
                    closable = socket,
                    inputStream = socket.getInputStream(),
                    outputStream = socket.getOutputStream(),
                    localNodeId = nodeId,
                    localDeviceName = deviceName
                )
            } else {
                Log.w(TAG, "Client socket failed: ${lastError?.message}")
                _phase.value = ConnectionPhase.ERROR
                _statusMessage.value = "Karşı cihaz soketine ulaşılamadı. Tekrar deneyin."
            }
        }
    }

    fun updateActiveSessionPeerMeta(peerId: String, peerName: String) {
        _activeSession.value = _activeSession.value?.copy(
            peerId = peerId,
            peerName = peerName
        )
    }

    fun clearSessionUiState() {
        _activeSession.value = null
        if (_phase.value == ConnectionPhase.CONNECTED) {
            _phase.value = ConnectionPhase.IDLE
        }
    }

    fun release() {
        if (isReceiverRegistered) {
            runCatching { context.applicationContext.unregisterReceiver(receiver) }
            isReceiverRegistered = false
        }
        disconnect()
    }

    private fun mapDeviceStatus(status: Int): String = when (status) {
        WifiP2pDevice.AVAILABLE -> "Müsait"
        WifiP2pDevice.INVITED -> "Davet Edildi"
        WifiP2pDevice.CONNECTED -> "Doğrudan Bağlı"
        WifiP2pDevice.FAILED -> "Başarısız"
        WifiP2pDevice.UNAVAILABLE -> "Kullanılamıyor"
        else -> "Bilinmiyor"
    }

    companion object {
        private const val TAG = "WifiDirectEngine"
        private const val SOCKET_PORT = 8988
    }
}
