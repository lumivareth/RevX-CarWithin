package com.example.carwithin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.carwithin.R

@Composable
internal fun DashboardColumns(
    main: @Composable () -> Unit,
    side: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 680.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(14.dp)) { main() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { side() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                main()
                side()
            }
        }
    }
}

@Composable
internal fun InstrumentSelectorPill(
    title: String,
    connected: Boolean,
    connecting: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pulseAlpha = if (connecting) {
        val pulse = rememberInfiniteTransition(label = "pill pulse")
        val animatedAlpha by pulse.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
            label = "dot alpha",
        )
        animatedAlpha
    } else {
        1f
    }
    val dotColor = when {
        connected -> colors.primary
        connecting -> colors.primary.copy(alpha = pulseAlpha)
        else -> colors.outline
    }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.pressFeedback(interaction, horizontal = .97f, vertical = .94f),
        shape = CircleShape,
        color = colors.surface,
        border = BorderStroke(1.dp, if (connected) colors.primary.copy(alpha = .45f) else colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 38.dp).padding(start = 12.dp, end = 9.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(8.dp).background(dotColor, CircleShape))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = "切换仪表",
                modifier = Modifier.size(18.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ConsoleStatusCard(
    presentation: ConsolePresentation,
    modelTitle: String,
    warningTitle: String? = null,
    warningDetail: String? = null,
    warningAction: String? = null,
    onWarningClick: (() -> Unit)? = null,
    onBluetoothClick: (() -> Unit)? = null,
    keepAliveWarningTitle: String? = null,
    keepAliveWarningDetail: String? = null,
    keepAliveWarningAction: String? = null,
    onKeepAliveClick: (() -> Unit)? = null,
    preview: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LinkStatusStrip(
                phoneStatus = presentation.phoneStatus,
                modelTitle = modelTitle,
                dashboardStatus = presentation.dashboardStatus,
                active = presentation.activeLink,
                busy = presentation.busyLink,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    presentation.stageBadge,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
                AnimatedContent(
                    targetState = presentation.headline,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(95)) },
                    label = "console headline",
                ) { current ->
                    Text(
                        current,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                }
                Text(
                    presentation.guidance,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceContainer,
            ) {
                Text(
                    presentation.specLine,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            if (presentation.bluetoothAudioStatus.isNotEmpty()) {
                val btInteraction = remember { MutableInteractionSource() }
                val btClickable = if (onBluetoothClick == null) Modifier else {
                    Modifier.clickable(
                        interactionSource = btInteraction,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onBluetoothClick,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(btClickable),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(8.dp).background(
                                if (presentation.bluetoothAudioConnected) colors.primary else colors.outline,
                                CircleShape,
                            ),
                        )
                        Text(
                            presentation.bluetoothAudioStatus,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (onBluetoothClick != null) {
                            Text(
                                "蓝牙设置",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                            )
                        }
                    }
                }
            }
            if (keepAliveWarningTitle != null && keepAliveWarningDetail != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.secondaryContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.onSecondaryContainer,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                keepAliveWarningTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSecondaryContainer,
                            )
                            Text(
                                keepAliveWarningDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSecondaryContainer,
                            )
                        }
                        if (keepAliveWarningAction != null && onKeepAliveClick != null) {
                            TextButton(onClick = onKeepAliveClick) {
                                Text(
                                    keepAliveWarningAction,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
            if (warningTitle != null && warningDetail != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.errorContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.onErrorContainer,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                warningTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onErrorContainer,
                            )
                            Text(
                                warningDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer,
                            )
                        }
                        if (warningAction != null && onWarningClick != null) {
                            TextButton(onClick = onWarningClick) {
                                Text(
                                    warningAction,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            }
            preview?.invoke()
        }
    }
}

@Composable
private fun LinkStatusStrip(
    phoneStatus: String,
    modelTitle: String,
    dashboardStatus: String,
    active: Boolean,
    busy: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val lineColor = if (active || busy) colors.primary else colors.outlineVariant
    val phase = if (active || busy) {
        val flowTransition = rememberInfiniteTransition(label = "link flow")
        val animatedPhase by flowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 24f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "link phase",
        )
        animatedPhase
    } else {
        0f
    }
    val strength by animateFloatAsState(if (active) 1f else if (busy) .6f else .25f, tween(320), label = "link strength")

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.primaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(36.dp).background(colors.surface, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Phone, null, Modifier.size(18.dp), tint = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "手机端",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                    )
                    Text(
                        phoneStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onPrimaryContainer.copy(alpha = .82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Canvas(Modifier.width(34.dp).height(14.dp)) {
                val y = size.height / 2f
                val effect = if (active || busy) {
                    PathEffect.dashPathEffect(floatArrayOf(8f, 6f), -phase)
                } else {
                    null
                }
                drawLine(
                    color = lineColor.copy(alpha = strength),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = effect,
                )
            }
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(
                        modelTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        dashboardStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onPrimaryContainer.copy(alpha = .82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier.size(36.dp).background(colors.surface, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        ImageVector.vectorResource(R.drawable.ic_output_screen),
                        null,
                        Modifier.size(18.dp),
                        tint = colors.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConsoleSecondaryButton(
    text: String,
    icon: ImageVector? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.heightIn(min = 48.dp)
            .pressFeedback(interaction, horizontal = .98f, vertical = .92f)
            .semantics { role = Role.Button },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (danger) colors.errorContainer else colors.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (danger) colors.errorContainer else colors.surface,
            contentColor = if (danger) colors.onErrorContainer else colors.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
