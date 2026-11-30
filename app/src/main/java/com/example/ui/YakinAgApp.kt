package com.example.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.p2p.PermissionHelper
import com.example.ui.components.GuideBottomSheet
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DiscoveryScreen
import java.net.URLDecoder
import java.net.URLEncoder

private object Routes {
    const val DISCOVERY = "discovery"
    const val CHAT = "chat/{peerId}"
    fun chat(peerId: String): String {
        val encoded = URLEncoder.encode(peerId, "UTF-8")
        return "chat/$encoded"
    }
}

@Composable
fun YakinAgApp(
    viewModel: YakinAgViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedChatPeerId by viewModel.selectedChatPeerId.collectAsStateWithLifecycle()
    val activeChatPeer by viewModel.activeChatPeer.collectAsStateWithLifecycle()
    val activeChatMessages by viewModel.activeChatMessages.collectAsStateWithLifecycle()

    var showGuideSheet by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissionsAndRadios()
    }

    val bluetoothIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissionsAndRadios()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsAndRadios()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestPermissions = {
        val perms = PermissionHelper.requiredPermissionsFor(uiState.selectedTransport).toTypedArray()
        permissionLauncher.launch(perms)
    }

    val openWifiSettings = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        Unit
    }

    val enableBluetooth = {
        runCatching {
            bluetoothIntentLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
        Unit
    }

    val makeBluetoothDiscoverable = {
        runCatching {
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            }
            bluetoothIntentLauncher.launch(intent)
        }
        Unit
    }

    if (showGuideSheet) {
        GuideBottomSheet(onDismiss = { showGuideSheet = false })
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isExpandedScreen = maxWidth >= 840.dp

            if (isExpandedScreen) {
                // Canonical List-Detail two-pane layout for tablets & unfolded foldables
                Row(modifier = Modifier.fillMaxSize()) {
                    DiscoveryScreen(
                        uiState = uiState,
                        selectedPeerId = selectedChatPeerId,
                        onSelectTransport = viewModel::selectTransport,
                        onToggleDiscovery = viewModel::toggleDiscovery,
                        onCreateWifiGroup = viewModel::createWifiDirectGroup,
                        onMakeBluetoothDiscoverable = makeBluetoothDiscoverable,
                        onConnectPeer = viewModel::connectToPeer,
                        onOpenChat = { peerId -> viewModel.openChat(peerId) },
                        onUpdateDeviceName = viewModel::updateLocalDeviceName,
                        onRequestPermissions = requestPermissions,
                        onOpenWifiSettings = openWifiSettings,
                        onEnableBluetooth = enableBluetooth,
                        onOpenGuide = { showGuideSheet = true },
                        modifier = Modifier
                            .width(390.dp)
                            .fillMaxHeight()
                    )

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        val activeId = selectedChatPeerId
                        if (activeId != null) {
                            ChatScreen(
                                peerId = activeId,
                                peerEntity = activeChatPeer,
                                activeSession = uiState.activeSession,
                                messages = activeChatMessages,
                                isPeerTyping = uiState.isPeerTyping,
                                showBackButton = false,
                                onBack = { viewModel.closeChatSelection() },
                                onSendMessage = viewModel::sendMessage,
                                onSendImage = viewModel::sendImage,
                                onTypingChanged = viewModel::onTypingChanged,
                                onDisconnect = viewModel::disconnectSession,
                                onClearHistory = { viewModel.clearChatHistory(activeId) }
                            )
                        } else {
                            ExpandedDetailPlaceholder()
                        }
                    }
                }
            } else {
                // Compact / Medium handheld single-pane Navigation Compose flow
                val navController = rememberNavController()

                LaunchedEffect(Unit) {
                    viewModel.navigateToChatEvents.collect { peerId ->
                        navController.navigate(Routes.chat(peerId)) {
                            launchSingleTop = true
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = Routes.DISCOVERY,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(Routes.DISCOVERY) {
                        DiscoveryScreen(
                            uiState = uiState,
                            selectedPeerId = selectedChatPeerId,
                            onSelectTransport = viewModel::selectTransport,
                            onToggleDiscovery = viewModel::toggleDiscovery,
                            onCreateWifiGroup = viewModel::createWifiDirectGroup,
                            onMakeBluetoothDiscoverable = makeBluetoothDiscoverable,
                            onConnectPeer = viewModel::connectToPeer,
                            onOpenChat = { peerId ->
                                viewModel.openChat(peerId)
                                navController.navigate(Routes.chat(peerId))
                            },
                            onUpdateDeviceName = viewModel::updateLocalDeviceName,
                            onRequestPermissions = requestPermissions,
                            onOpenWifiSettings = openWifiSettings,
                            onEnableBluetooth = enableBluetooth,
                            onOpenGuide = { showGuideSheet = true }
                        )
                    }

                    composable(
                        route = Routes.CHAT,
                        arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val encoded = backStackEntry.arguments?.getString("peerId").orEmpty()
                        val peerId = remember(encoded) {
                            runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
                        }

                        LaunchedEffect(peerId) {
                            viewModel.openChat(peerId)
                        }

                        ChatScreen(
                            peerId = peerId,
                            peerEntity = activeChatPeer,
                            activeSession = uiState.activeSession,
                            messages = activeChatMessages,
                            isPeerTyping = uiState.isPeerTyping,
                            showBackButton = true,
                            onBack = {
                                viewModel.closeChatSelection()
                                navController.popBackStack()
                            },
                            onSendMessage = viewModel::sendMessage,
                            onSendImage = viewModel::sendImage,
                            onTypingChanged = viewModel::onTypingChanged,
                            onDisconnect = viewModel::disconnectSession,
                            onClearHistory = { viewModel.clearChatHistory(peerId) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandedDetailPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.Forum,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Sol panelden bir cihaza bağlanın veya kayıtlı çevrimdışı sohbetlerden birini seçin.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
