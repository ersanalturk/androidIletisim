package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.p2p.TransportType

@Composable
fun PermissionAndRadioBanner(
    selectedTransport: TransportType,
    hasPermissions: Boolean,
    isWifiEnabled: Boolean,
    isBluetoothEnabled: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!hasPermissions) {
        ActionAlertCard(
            icon = Icons.Rounded.Security,
            title = stringResource(R.string.permissions_required_title),
            body = stringResource(R.string.permissions_required_body),
            buttonText = stringResource(R.string.grant_permissions),
            testTag = "grant_permissions_button",
            onClick = onRequestPermissions,
            modifier = modifier
        )
    } else if (selectedTransport == TransportType.WIFI_DIRECT && !isWifiEnabled) {
        ActionAlertCard(
            icon = Icons.Rounded.WifiOff,
            title = stringResource(R.string.wifi_disabled_title),
            body = stringResource(R.string.wifi_disabled_body),
            buttonText = stringResource(R.string.open_wifi_settings),
            testTag = "open_wifi_settings_button",
            onClick = onOpenWifiSettings,
            modifier = modifier
        )
    } else if (selectedTransport == TransportType.BLUETOOTH && !isBluetoothEnabled) {
        ActionAlertCard(
            icon = Icons.Rounded.BluetoothDisabled,
            title = stringResource(R.string.bluetooth_disabled_title),
            body = stringResource(R.string.bluetooth_disabled_body),
            buttonText = stringResource(R.string.enable_bluetooth),
            testTag = "enable_bluetooth_button",
            onClick = onEnableBluetooth,
            modifier = modifier
        )
    }
}

@Composable
private fun ActionAlertCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    buttonText: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(testTag)
                ) {
                    Text(buttonText)
                }
            }
        }
    }
}
