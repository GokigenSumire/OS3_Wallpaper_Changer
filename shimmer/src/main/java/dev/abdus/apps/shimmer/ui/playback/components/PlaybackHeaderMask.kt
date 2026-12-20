package dev.abdus.apps.shimmer.ui.playback.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

val PlaybackSelectorHeight = 56.dp

/** 只遮住胶囊本身，栏外与圆角外的滚动卡片继续显示。 */
fun Modifier.playbackHeaderMask(): Modifier = drawWithCache {
    val margin = 12.dp.toPx().coerceAtMost(size.width / 2)
    val height = PlaybackSelectorHeight.toPx()
    val cutout = Path().apply {
        addRoundRect(RoundRect(Rect(margin, 0f, size.width - margin, height), CornerRadius(height / 2)))
    }
    onDrawWithContent { clipPath(cutout, ClipOp.Difference) { this@onDrawWithContent.drawContent() } }
}
