package dev.abdus.apps.shimmer.ui.playback.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.effects.GlassEffectDefaults
import dev.abdus.apps.shimmer.ui.theme.Spacing

/**
 * 当前媒体信息卡片
 */
@Composable
fun CurrentImageCard(
    imageUri: String,
    imageName: String,
    resolution: String,
    fileSize: String,
    modifier: Modifier = Modifier,
    title: String = "当前媒体",
    hint: String? = null,
    previewHeight: Dp = 180.dp,
    animatePreview: Boolean = true,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BlurredCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(previewHeight)
                    .clip(MaterialTheme.shapes.medium)
                    .background(GlassEffectDefaults.cardContainerColor()),
                contentAlignment = Alignment.Center
            ) {
                QueueMediaPreview(imageUri, imageName, "$title：$imageName", animatePreview)
            }

            // 图片信息
            Column(
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    text = imageName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    Text(
                        text = resolution,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = fileSize,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            actions?.invoke(this)
        }
    }
}
