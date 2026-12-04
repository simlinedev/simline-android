package dev.simline.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes

/** White, 28dp-radius card (dark: night card). Stat tiles pass a 12dp [shape]. */
@Composable
fun SimlineCard(
    modifier: Modifier = Modifier,
    padding: Dp = 20.dp,
    shape: Shape = SimlineShapes.Card,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(Simline.colors.card)
            .padding(padding),
        content = content,
    )
}

/** Full-width 52dp evergreen button with 10dp radius. */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = SimlineShapes.Button,
        modifier = modifier.fillMaxWidth().height(52.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        content = content,
    )
}

@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shape = SimlineShapes.Button,
        modifier = modifier.fillMaxWidth().height(52.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Simline.colors.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        content = content,
    )
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).background(color, CircleShape))
}

/** Round glyph badge used for checklist and activity rows (✓, !, ↗, ↙). */
@Composable
fun GlyphBadge(glyph: String, background: Color, foreground: Color, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(
        modifier = modifier.size(size).background(background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = foreground, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** Status dot with a soft 4dp halo (design: connection card). */
@Composable
fun HaloDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(20.dp).background(color.copy(alpha = 0.28f), CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
    }
}
