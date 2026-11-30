package com.example.p2p

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

class BluetoothDirectEngine(
    private val context: Context,
    private val sessionManager: SocketSessionManager,
    private val getNodeIdentity: suspend () -> Pair<String, String>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager =
        context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var acceptJob: Job? = null
    private var connectJob: Job? = null
    private var serverSocket: BluetoothServerSocket? = null
    private var isReceiverRegistered = false

    private val _isBluetoothEnabled = MutableStateFlow(adapter?.isEnabled == true)
    val isBluetoothEnabled: StateFlow<Boolean> = _isBluetoothEnabled.asStateFlow()

    private val _isSupported = MutableStateFlow(adapter != null)
    val isSupported: StateFlow<Boolean> = _isSupported.asStateFlow()

    private val _phase = MutableStateFlow(ConnectionPhase.IDLE)
    val phase: StateFlow<ConnectionPhase> = _phase.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _activeSession = MutableStateFlow<ConnectedSessionInfo?>(null)
    val activeSession: StateFlow<ConnectedSessionInfo?> = _activeSession.asStateFlow()

    private val discoveredMap = LinkedHashMap<String, DiscoveredPeer>()

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    val enabled = state == BluetoothAdapter.STATE_ON
                    _isBluetoothEnabled.value = enabled
                    if (enabled) {
                        startListeningServer()
                    } else {
                        stopListeningServer()
                    }
                }

                BluetoothDevice.ACTION_FOUND -> {
                    if (!PermissionHelper.hasBluetoothConnect(context)) return
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    ) ?: return
                    val address = device.address ?: return
                    val name = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Cihaz"
                    val isPaired = device.bondState == BluetoothDevice.BOND_BONDED
                    discoveredMap[address] = DiscoveredPeer(
                        id = address,
                        name = name,
                        address = address,
                        transport = TransportType.BLUETOOTH,
                        statusLabel = if (isPaired) "Eşleşmiş • Müsait" else "Müsait",
                        isPaired = isPaired
                    )
                    _peers.value = discoveredMap.values.toList()
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    if (_phase.value == ConnectionPhase.DISCOVERING) {
                        _phase.value = ConnectionPhase.IDLE
                        _statusMessage.value = if (_peers.value.isEmpty()) {
                            "Tarama tamamlandı, cihaz bulunamadı."
                        } else {
                            "${_peers.value.size} Bluetooth cihazı listelendi."
                        }
                    }
                }
            }
        }
    }

    fun initialize() {
        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isReceiverRegistered = true
        }
        refreshBluetoothState()
        if (_isBluetoothEnabled.value && PermissionHelper.hasBluetoothConnect(context)) {
            startListeningServer()
        }
    }

    fun refreshBluetoothState() {
        _isBluetoothEnabled.value = adapter?.isEnabled == true
    }

    @SuppressLint("MissingPermission")
    fun startListeningServer() {
        val btAdapter = adapter ?: return
        if (!btAdapter.isEnabled || !PermissionHelper.hasBluetoothConnect(context)) return
        if (acceptJob?.isActive == true) return

        acceptJob = scope.launch {
            while (isActive && btAdapter.isEnabled) {
                try {
                    val srv = btAdapter.listenUsingInsecureRfcommWithServiceRecord(
                        SERVICE_NAME,
                        APP_UUID
                    )
                    serverSocket = srv
                    Log.i(TAG, "Bluetooth RFCOMM server listening")
                    val socket = srv.accept()
                    runCatching { srv.close() }
                    serverSocket = null

                    if (socket != null) {
                        handleConnectedSocket(socket, isHost = true, fallbackPeer = null)
                    }
                } catch (e: IOException) {
                    if (isActive) {
                        Log.w(TAG, "Bluetooth accept loop ended: ${e.message}")
                    }
                    break
                }
            }
        }
    }

    private fun stopListeningServer() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        if (!PermissionHelper.hasPermissions(context, TransportType.BLUETOOTH)) {
            _statusMessage.value = "Bluetooth taraması için yakın cihaz izni gerekli."
            return
        }
        val btAdapter = adapter ?: run {
            _statusMessage.value = "Bu cihaz Bluetooth desteklemiyor."
            return
        }
        refreshBluetoothState()
        if (!btAdapter.isEnabled) {
            _statusMessage.value = "Lütfen önce Bluetooth'u açın."
            return
        }

        startListeningServer()
        discoveredMap.clear()

        // Seed with already bonded devices immediately
        btAdapter.bondedDevices?.forEach { device ->
            val address = device.address ?: return@forEach
            val name = device.name?.takeIf { it.isNotBlank() } ?: "Eşleşmiş Cihaz"
            discoveredMap[address] = DiscoveredPeer(
                id = address,
                name = name,
                address = address,
                transport = TransportType.BLUETOOTH,
                statusLabel = "Eşleşmiş • Müsait",
                isPaired = true
            )
        }
        _peers.value = discoveredMap.values.toList()

        if (btAdapter.isDiscovering) {
            btAdapter.cancelDiscovery()
        }
        val started = btAdapter.startDiscovery()
        if (started) {
            _phase.value = ConnectionPhase.DISCOVERING
            _statusMessage.value = "Bluetooth cihazları taranıyor…"
        } else {
            _phase.value = ConnectionPhase.ERROR
            _statusMessage.value = "Bluetooth taraması başlatılamadı."
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        if (!PermissionHelper.hasBluetoothScan(context)) return
        val btAdapter = adapter ?: return
        if (btAdapter.isDiscovering) {
            btAdapter.cancelDiscovery()
        }
        if (_phase.value == ConnectionPhase.DISCOVERING) {
            _phase.value = ConnectionPhase.IDLE
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(peer: DiscoveredPeer) {
        if (!PermissionHelper.hasPermissions(context, TransportType.BLUETOOTH)) {
            _statusMessage.value = "Bluetooth bağlantısı için izin gerekli."
            return
        }
        val btAdapter = adapter ?: return
        if (!btAdapter.isEnabled) {
            _statusMessage.value = "Bluetooth kapalı."
            return
        }

        connectJob?.cancel()
        connectJob = scope.launch {
            _phase.value = ConnectionPhase.CONNECTING
            _statusMessage.value = "${peer.name} cihazına Bluetooth ile bağlanılıyor…"

            if (PermissionHelper.hasBluetoothScan(context) && btAdapter.isDiscovering) {
                btAdapter.cancelDiscovery()
            }

            val device = btAdapter.getRemoteDevice(peer.address)
            var socket: BluetoothSocket? = null
            try {
                socket = device.createInsecureRfcommSocketToServiceRecord(APP_UUID)
                socket.connect()
            } catch (e: Exception) {
                Log.w(TAG, "Insecure RFCOMM failed, trying secure RFCOMM: ${e.message}")
                runCatching { socket?.close() }
                socket = try {
                    device.createRfcommSocketToServiceRecord(APP_UUID).also { it.connect() }
                } catch (e2: Exception) {
                    runCatching { socket?.close() }
                    null
                }
            }

            if (socket != null) {
                handleConnectedSocket(socket, isHost = false, fallbackPeer = peer)
            } else {
                _phase.value = ConnectionPhase.ERROR
                _statusMessage.value = "Bağlanılamadı. Karşı telefonda da YakınAğ'ın Bluetooth modunda açık olduğundan emin olun."
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleConnectedSocket(
        socket: BluetoothSocket,
        isHost: Boolean,
        fallbackPeer: DiscoveredPeer?
    ) {
        val remote = socket.remoteDevice
        val remoteAddr = remote?.address ?: fallbackPeer?.address ?: "bt-peer"
        val remoteName = if (PermissionHelper.hasBluetoothConnect(context)) {
            remote?.name?.takeIf { it.isNotBlank() } ?: fallbackPeer?.name ?: "Bluetooth Cihaz"
        } else {
            fallbackPeer?.name ?: "Bluetooth Cihaz"
        }

        val (nodeId, deviceName) = getNodeIdentity()
        _activeSession.value = ConnectedSessionInfo(
            peerId = remoteAddr,
            peerName = remoteName,
            peerAddress = remoteAddr,
            transport = TransportType.BLUETOOTH,
            hostIp = null,
            isHost = isHost
        )
        _phase.value = ConnectionPhase.CONNECTED
        _statusMessage.value = "Bluetooth doğrudan bağlantısı kuruldu!"
        sessionManager.attachStream(
            closable = socket,
            inputStream = socket.inputStream,
            outputStream = socket.outputStream,
            localNodeId = nodeId,
            localDeviceName = deviceName
        )
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        sessionManager.closeQuietly(notify = false)
        _activeSession.value = null
        _phase.value = ConnectionPhase.IDLE
        _statusMessage.value = null
        if (_isBluetoothEnabled.value && PermissionHelper.hasBluetoothConnect(context)) {
            startListeningServer()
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
        if (_isBluetoothEnabled.value && PermissionHelper.hasBluetoothConnect(context)) {
            startListeningServer()
        }
    }

    fun release() {
        if (isReceiverRegistered) {
            runCatching { context.applicationContext.unregisterReceiver(receiver) }
            isReceiverRegistered = false
        }
        stopListeningServer()
        disconnect()
    }

    companion object {
        private const val TAG = "BluetoothDirectEngine"
        private const val SERVICE_NAME = "YakinAgOfflineChat"
        private val APP_UUID: UUID = UUID.fromString("fa87c0d0-afac-11de-8a39-0800200c9a66")
    }
}
