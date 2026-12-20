package dev.abdus.apps.shimmer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

@Composable
fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit,
               modifier: Modifier = Modifier, enabled: Boolean = true, multiple: Boolean = false,
               compact: Boolean = false) {
    val shape = RoundedCornerShape(16.dp)
    Surface(modifier.defaultMinSize(minWidth = if (compact) 0.dp else 72.dp, minHeight = 48.dp)
        .clip(shape)
        .selectable(selected, enabled = enabled, role = if (multiple) Role.Checkbox else Role.RadioButton, onClick = onClick)
        .semantics { stateDescription = if (selected) "已选择" else "未选择" },
        shape = shape,
        color = if (selected) Color(0xFF8DD7FA).copy(alpha = if (enabled) 0.9f else 0.58f)
            else MaterialTheme.colorScheme.surface.copy(alpha = 0.10f),
        border = BorderStroke(if (selected) 1.8.dp else 1.dp,
            if (selected) Color(0xFF268EC5) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))) {
        val style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        val text: @Composable (TextUnit) -> Unit = { fontSize ->
            Text(label, textAlign = TextAlign.Center,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color(0xFF153F56) else MaterialTheme.colorScheme.onSurface,
                style = style, fontSize = fontSize, maxLines = if (compact) 1 else Int.MAX_VALUE,
                softWrap = !compact)
        }
        if (compact) {
            BoxWithConstraints(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                val measuredWidth = rememberTextMeasurer().measure(label, style, softWrap = false).size.width
                val fontSize = if (measuredWidth > 0 && constraints.hasBoundedWidth)
                    style.fontSize * (constraints.maxWidth.toFloat() / measuredWidth).coerceAtMost(1f)
                    else TextUnit.Unspecified
                text(fontSize)
            }
        } else {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) { text(TextUnit.Unspecified) }
        }
    }
}
