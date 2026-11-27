package com.jarvisassistant.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvisassistant.features.dashboard.AssistantMode
import com.jarvisassistant.features.dashboard.PendingConfirmation
import com.jarvisassistant.ui.theme.JarvisAlert
import com.jarvisassistant.ui.theme.JarvisAmber
import com.jarvisassistant.ui.theme.JarvisBlue
import com.jarvisassistant.ui.theme.JarvisBorder
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisNominal
import com.jarvisassistant.ui.theme.JarvisSurface
import com.jarvisassistant.ui.theme.JarvisSurfaceElevated
import com.jarvisassistant.ui.theme.JarvisTextMuted

@Composable
fun JarvisReactorOrb(
    mode: AssistantMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp,
) {
    val transition = rememberInfiniteTransition(label = "jarvis_orb")
    val outerAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == AssistantMode.LISTENING || mode == AssistantMode.THINKING) 3200 else 9000,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "outer_angle",
    )
    val innerAngle by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "inner_angle",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == AssistantMode.LISTENING) 700 else 1800,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    val coreColor = when (mode) {
        AssistantMode.IDLE -> JarvisCyan
        AssistantMode.LISTENING -> JarvisNominal
        AssistantMode.THINKING -> JarvisBlue
        AssistantMode.SPEAKING -> JarvisCyan
        AssistantMode.ERROR -> JarvisAlert
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val diameter = this.size.minDimension
            val radius = diameter / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.28f * pulse),
                        JarvisBlue.copy(alpha = 0.09f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )

            val outerPad = diameter * 0.08f
            drawArc(
                color = coreColor.copy(alpha = 0.85f),
                startAngle = outerAngle,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(outerPad, outerPad),
                size = Size(diameter - outerPad * 2, diameter - outerPad * 2),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = JarvisBlue.copy(alpha = 0.75f),
                startAngle = outerAngle + 180f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(outerPad, outerPad),
                size = Size(diameter - outerPad * 2, diameter - outerPad * 2),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )

            val midPad = diameter * 0.19f
            drawArc(
                color = coreColor.copy(alpha = 0.55f),
                startAngle = innerAngle,
                sweepAngle = 220f,
                useCenter = false,
                topLeft = Offset(midPad, midPad),
                size = Size(diameter - midPad * 2, diameter - midPad * 2),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )

            drawCircle(
                color = coreColor.copy(alpha = 0.24f * pulse),
                radius = radius * 0.42f,
                center = center,
            )
            drawCircle(
                color = coreColor.copy(alpha = 0.9f),
                radius = radius * 0.28f,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when (mode) {
                    AssistantMode.IDLE -> "TAP TO SPEAK"
                    AssistantMode.LISTENING -> "LISTENING"
                    AssistantMode.THINKING -> "PROCESSING"
                    AssistantMode.SPEAKING -> "SPEAKING"
                    AssistantMode.ERROR -> "ATTENTION"
                },
                style = MaterialTheme.typography.labelSmall,
                color = coreColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun HudCard(
    modifier: Modifier = Modifier,
    borderColor: Color = JarvisBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = JarvisSurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content,
        )
    }
}

@Composable
fun StatusChip(
    label: String,
    active: Boolean,
    activeColor: Color = JarvisNominal,
    modifier: Modifier = Modifier,
) {
    val color = if (active) activeColor else JarvisTextMuted
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
    }
}

@Composable
fun AudioWaveBars(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "wave_phase",
    )

    Row(
        modifier = modifier.height(24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val weights = listOf(0.35f, 0.7f, 1.0f, 0.6f, 0.9f, 0.45f, 0.75f)
        weights.forEachIndexed { idx, w ->
            val factor = if (active) {
                if (idx % 2 == 0) 0.35f + (w * phase * 0.65f) else 0.35f + (w * (1f - phase) * 0.65f)
            } else {
                0.2f
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((22.dp * factor))
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (active) JarvisCyan else JarvisBorder),
            )
        }
    }
}

@Composable
fun JarvisConfirmationDialog(
    pending: PendingConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisSurfaceElevated,
        titleContentColor = JarvisAmber,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = pending.title,
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = pending.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Target: ${pending.targetDevice.uppercase()} • Action: ${pending.action}",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisCyan,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan),
            ) {
                Text("Confirm", color = Color(0xFF00141A))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
