package com.example.carwithin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun Modifier.pressFeedback(
    source: MutableInteractionSource,
    horizontal: Float = .97f,
    vertical: Float = .95f,
): Modifier {
    val pressed = source.collectIsPressedAsState()
    val progress = animateFloatAsState(
        if (pressed.value) 1f else 0f,
        spring(dampingRatio = .55f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer {
        scaleX = 1f - (1f - horizontal) * progress.value
        scaleY = 1f - (1f - vertical) * progress.value
    }
}

internal data class ActionLabel(
    val text: String,
    val icon: ImageVector,
    val stop: Boolean = false,
    val busy: Boolean = false,
)

@Composable
internal fun MotionAction(
    action: ActionLabel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 58.dp).pressFeedback(interaction, horizontal = .984f, vertical = .90f),
        enabled = enabled,
        interactionSource = interaction,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (action.stop) palette.errorContainer else palette.primary,
            contentColor = if (action.stop) palette.onErrorContainer else palette.onPrimary,
        ),
    ) {
        AnimatedContent(
            targetState = action,
            transitionSpec = {
                (fadeIn(tween(190, delayMillis = 35)) + scaleIn(initialScale = .84f)) togetherWith
                    (fadeOut(tween(105)) + scaleOut(targetScale = .94f))
            },
            label = "action state",
        ) { current ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (current.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = palette.onSurfaceVariant,
                    )
                } else {
                    Icon(current.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Text(current.text, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun <T> MotionSegments(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    content: @Composable RowScope.(T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val index = animateFloatAsState(
        options.indexOf(selected).toFloat(),
        spring(dampingRatio = .78f, stiffness = Spring.StiffnessMediumLow),
        label = "selected segment",
    )
    val stretch = animateFloatAsState(
        options.indexOf(selected).toFloat(),
        spring(dampingRatio = .82f, stiffness = Spring.StiffnessLow),
        label = "segment stretch",
    )
    Surface(modifier = modifier, shape = RoundedCornerShape(24.dp), color = colors.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(5.dp).selectableGroup()) {
            val segmentPixels = constraints.maxWidth / options.size.toFloat()
            Layout(
                content = {
                    Box(Modifier.clip(RoundedCornerShape(19.dp)).background(colors.primaryContainer))
                },
                modifier = Modifier.matchParentSize(),
            ) { measurables, limits ->
                val last = options.lastIndex.toFloat()
                val lead = index.value.coerceIn(0f, last)
                val trail = stretch.value.coerceIn(0f, last)
                val start = minOf(lead, trail)
                val end = maxOf(lead, trail) + 1f
                val left = (start * segmentPixels).roundToInt()
                val right = (end * segmentPixels).roundToInt()
                val indicator = measurables.single().measure(Constraints.fixed(right - left, limits.maxHeight))
                layout(limits.maxWidth, limits.maxHeight) { indicator.placeRelative(left, 0) }
            }
            Row(Modifier.fillMaxWidth()) {
                options.forEach { option ->
                    val interaction = remember(option) { MutableInteractionSource() }
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .selectable(
                                selected = option == selected,
                                role = role,
                                interactionSource = interaction,
                                indication = androidx.compose.material3.ripple(),
                                onClick = { onSelect(option) },
                            )
                            .pressFeedback(interaction)
                            .padding(horizontal = 2.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) { content(option) }
                }
            }
        }
    }
}
