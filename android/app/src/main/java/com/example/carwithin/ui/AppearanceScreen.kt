package com.example.carwithin.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.carwithin.ui.theme.Appearance
import com.example.carwithin.ui.theme.ThemeMode
import com.example.carwithin.ui.theme.ThemePalette

@Composable
internal fun AppearanceScreen(
    appearance: Appearance,
    dark: Boolean,
    onChange: (Appearance) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("显示模式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        MotionSegments(ThemeMode.entries, appearance.mode, { onChange(appearance.copy(mode = it)) }) { mode ->
            val selected = mode == appearance.mode
            Text(
                mode.title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("主题配色", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val columns = when {
                maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.5f -> 1
                maxWidth >= 670.dp -> 4
                else -> 2
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ThemePalette.entries.chunked(columns).forEach { palettes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        palettes.forEach { palette ->
                            PaletteTile(
                                palette,
                                dark,
                                selected = appearance.palette == palette,
                                onClick = { onChange(appearance.copy(palette = palette)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - palettes.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteTile(
    palette: ThemePalette,
    dark: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = MaterialTheme.colorScheme
    val preview = palette.scheme(dark)
    val shape = RoundedCornerShape(19.dp)
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier.clip(shape)
            .selectable(selected, role = Role.RadioButton, interactionSource = interaction, indication = ripple(), onClick = onClick)
            .pressFeedback(interaction),
        shape = shape,
        color = active.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) active.primary else active.outlineVariant),
    ) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(12.dp)).background(preview.background)) {
                Column(
                    Modifier.align(Alignment.Center).fillMaxWidth(.72f)
                        .clip(RoundedCornerShape(8.dp)).background(preview.surface)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.fillMaxWidth(.54f).height(3.dp).background(preview.onSurface, CircleShape))
                    Box(Modifier.fillMaxWidth(.78f).height(3.dp).background(preview.outline, CircleShape))
                    Box(Modifier.align(Alignment.End).fillMaxWidth(.56f).height(9.dp).background(preview.primary, CircleShape))
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                    enter = fadeIn() + scaleIn(spring(dampingRatio = .48f, stiffness = Spring.StiffnessMedium), initialScale = .55f),
                    exit = fadeOut() + scaleOut(targetScale = .8f),
                ) {
                    Box(Modifier.size(22.dp).background(preview.primary, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = preview.onPrimary)
                    }
                }
            }
            Text(palette.title, Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}
