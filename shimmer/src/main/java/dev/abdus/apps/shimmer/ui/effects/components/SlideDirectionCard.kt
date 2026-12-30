package dev.abdus.apps.shimmer.ui.effects.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.abdus.apps.shimmer.p5.SlideDirectionChoice
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.theme.Spacing

/**
 * P9-EFFECTS-01：滑动方向设置。
 *
 * 原先只在旧 P5 过渡页可改，新 UI 靠"过渡诊断与更多设置"按钮跳转过去；该跳转已消除，方向改在特效
 * 页设置。文案与旧页一致，避免两处说法不同。
 *
 * 用于支持方向滑动过渡的目标。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SlideDirectionCard(selected: SlideDirectionChoice, onSelected: (SlideDirectionChoice) -> Unit,
                       modifier: Modifier = Modifier) {
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    BlurredCard(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text("滑动方向", style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.ExposedDropdownMenuBox(expanded, { expanded = it }) {
                androidx.compose.material3.OutlinedTextField(selected.shortLabel(), {}, readOnly = true,
                    trailingIcon = { androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor())
                ExposedDropdownMenu(expanded, { expanded = false }) {
                    SlideDirectionChoice.entries.forEach { choice ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(choice.label()) },
                            leadingIcon = { RadioButton(selected == choice, onClick = null) },
                            onClick = { onSelected(choice); expanded = false })
                    }
                }
            }
            Text("用于方向滑动过渡", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun SlideDirectionChoice.shortLabel(): String = when(this) {
    SlideDirectionChoice.LEFT -> "向左"
    SlideDirectionChoice.RIGHT -> "向右"
    SlideDirectionChoice.UP -> "向上"
    SlideDirectionChoice.DOWN -> "向下"
    else -> label()
}

/** 与旧 P5 过渡页相同的中文标签。 */
private fun SlideDirectionChoice.label(): String = when (this) {
    SlideDirectionChoice.FOLLOW -> "跟随播放方向"
    SlideDirectionChoice.LEFT -> "向左（新图从右侧进入）"
    SlideDirectionChoice.RIGHT -> "向右（新图从左侧进入）"
    SlideDirectionChoice.UP -> "向上（新图从下方进入）"
    SlideDirectionChoice.DOWN -> "向下（新图从上方进入）"
    SlideDirectionChoice.RANDOM -> "每次随机"
}
