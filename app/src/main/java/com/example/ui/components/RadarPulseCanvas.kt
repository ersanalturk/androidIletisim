package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.p2p.ConnectionPhase
import com.example.p2p.TransportType
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RadarHeroCard(
    transport: TransportType,
    phase: ConnectionPhase,
    statusText: String?,
    peerCount: Int,
    modifier: Modifier = Modifier
) {
    val isScanning = phase == ConnectionPhase.DISCOVERING || phase == ConnectionPhase.CONNECTING
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.09f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isScanning) {
                    AnimatedSonarVisual(
                        transport = transport,
                        primaryColor = primaryColor,
                        accentColor = secondaryColor,
                        modifier = Modifier.size(164.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp)
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_radar_empty_1796037038875),
                            contentDescription = stringResource(R.string.app_tagline),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = when {
                        phase == ConnectionPhase.CONNECTING -> "Doğrudan Bağlantı Kuruluyor…"
                        phase == ConnectionPhase.DISCOVERING -> stringResource(R.string.scanning_active)
                        peerCount > 0 -> "$peerCount Yakın Cihaz Hazır"
                        else -> stringResource(R.string.ready_to_scan)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = statusText ?: if (transport == TransportType.WIFI_DIRECT) {
                        stringResource(R.string.transport_wifi_direct_desc)
                    } else {
                        stringResource(R.string.transport_bluetooth_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun AnimatedSonarVisual(
    transport: TransportType,
    primaryColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            // Static guide rings
            listOf(0.35f, 0.65f, 0.95f).forEach { fraction ->
                drawCircle(
                    color = primaryColor.copy(alpha = 0.16f),
                    radius = maxRadius * fraction,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Two staggered expanding sonar waves
            listOf(pulseProgress, (pulseProgress + 0.5f) % 1f).forEach { wave ->
                val radius = maxRadius * (0.22f + 0.75f * wave)
                val alpha = (1f - wave) * 0.65f
                drawCircle(
                    color = primaryColor.copy(alpha = alpha),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }

            // Sweep radar ray + ping dot
            val rad = Math.toRadians(sweepAngle.toDouble())
            val endX = center.x + (maxRadius * 0.88f) * cos(rad).toFloat()
            val endY = center.y + (maxRadius * 0.88f) * sin(rad).toFloat()
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.7f), Color.Transparent),
                    start = center,
                    end = Offset(endX, endY)
                ),
                start = center,
                end = Offset(endX, endY),
                strokeWidth = 2.dp.toPx()
            )

            drawCircle(
                color = accentColor,
                radius = 4.dp.toPx(),
                center = Offset(
                    center.x + (maxRadius * 0.62f) * cos(rad - 0.6).toFloat(),
                    center.y + (maxRadius * 0.62f) * sin(rad - 0.6).toFloat()
                )
            )
        }

        Surface(
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            color = primaryColor.copy(alpha = 0.18f),
            tonalElevation = 4.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (transport == TransportType.WIFI_DIRECT) {
                        Icons.Rounded.WifiTethering
                    } else {
                        Icons.Rounded.BluetoothSearching
                    },
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
