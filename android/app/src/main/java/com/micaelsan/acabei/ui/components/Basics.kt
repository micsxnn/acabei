package com.micaelsan.acabei.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.micaelsan.acabei.R
import com.micaelsan.acabei.data.ConnectionState

@Composable
fun BrandMark(
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(R.drawable.ic_splash),
        contentDescription = null,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f)),
    )
}

@Composable
fun StatusPill(state: ConnectionState) {
    val color by animateColorAsState(
        targetValue = when (state) {
            is ConnectionState.Connected -> MaterialTheme.colorScheme.secondary
            is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary
            is ConnectionState.Error -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "status-color",
    )
    val label = when (state) {
        is ConnectionState.Connected -> if (state.remote) "ao vivo · remoto" else "ao vivo"
        is ConnectionState.Connecting -> "conectando"
        is ConnectionState.Error -> "atenção"
        else -> "sem conexão"
    }
    val pulse by rememberInfiniteTransition(label = "status-pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(1500),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "status-alpha",
    )
    val breathing = state is ConnectionState.Connected || state is ConnectionState.Connecting

    Surface(
        modifier = Modifier.animateContentSize(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(if (breathing) color.copy(alpha = pulse) else color, CircleShape),
            )
            AnimatedContent(
                targetState = label,
                transitionSpec = { fadeIn(androidx.compose.animation.core.tween(180)) togetherWith fadeOut(androidx.compose.animation.core.tween(120)) },
                label = "status-label",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun ConnectionOrb(
    state: ConnectionState,
    modifier: Modifier = Modifier,
    orbSize: Dp = 126.dp,
) {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    val accent = when (state) {
        is ConnectionState.Connected -> colors.primary
        is ConnectionState.Connecting -> colors.primary
        is ConnectionState.Error -> colors.error
        else -> colors.onSurfaceVariant
    }

    Box(modifier = modifier.size(orbSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            repeat(3) { index ->
                val progress = (pulse + index / 3f) % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - progress) * 0.18f),
                    radius = radius * (0.62f + 0.36f * progress),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(accent, colors.secondary, colors.primaryContainer, accent),
                ),
                radius = radius * 0.67f,
            )
            drawCircle(
                color = colors.surface,
                radius = radius * 0.57f,
            )
            drawCircle(
                color = accent,
                radius = radius * 0.41f,
            )
            drawArc(
                color = colors.surface.copy(alpha = 0.28f),
                startAngle = 205f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(radius * 0.59f, radius * 0.59f),
                size = androidx.compose.ui.geometry.Size(radius * 0.82f, radius * 0.82f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Icon(
            imageVector = if (state is ConnectionState.Error) Icons.Rounded.ErrorOutline else Icons.Rounded.Check,
            contentDescription = null,
            tint = colors.onPrimary,
            modifier = Modifier.size(34.dp),
        )
    }
}

@Composable
fun LabelValue(label: String, value: String) {
    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
