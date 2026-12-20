package dev.abdus.apps.shimmer.ui.playback.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.effects.GlassEffectDefaults

/** 保持整行宽度的双段胶囊；只改变播放页的显示面板。 */
@Composable
fun PlaybackPageSelector(settings: Boolean, onSelected: (Boolean) -> Unit) {
    val progress by animateFloatAsState(if (settings) 1f else 0f, tween(180), label = "playback-page-pill")
    BoxWithConstraints(Modifier.fillMaxWidth().height(PlaybackSelectorHeight).padding(horizontal = 12.dp)
        .clip(CircleShape).background(GlassEffectDefaults.bottomBarContainerColor()).padding(4.dp)) {
        val segmentWidth = maxWidth / 2
        Box(Modifier.offset(x = segmentWidth * progress).width(segmentWidth).fillMaxHeight()
            .clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)))
        Row(Modifier.fillMaxSize().selectableGroup()) {
            listOf("播放队列", "播放设置").forEachIndexed { index, title ->
                val selected = settings == (index == 1)
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelected(index == 1) })
                    .semantics { stateDescription = if (selected) "当前页面" else "切换页面" }, contentAlignment = Alignment.Center) {
                    Text(title, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
