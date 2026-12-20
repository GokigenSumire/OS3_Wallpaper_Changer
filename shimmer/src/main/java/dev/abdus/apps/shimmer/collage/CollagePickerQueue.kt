package dev.abdus.apps.shimmer.collage

import dev.abdus.apps.shimmer.database.P1ImageRecordEntity
import dev.abdus.apps.shimmer.database.P1PlaybackImage
import dev.abdus.apps.shimmer.p2.PlaybackItem
import dev.abdus.apps.shimmer.p2.PlaybackOrder
import dev.abdus.apps.shimmer.ui.playback.buildQueueModel

/** 有界图库页投影，重叠来源只选第一次关联；不借用播放授权或过滤已停用来源。 */
object CollagePickerQueue {
    fun model(records: List<P1ImageRecordEntity>, links: List<P1PlaybackImage>) = buildQueueModel(
        links.filter { link -> records.any { it.uri == link.uri } }.distinctBy { it.uri }.map {
            PlaybackItem(it.uri, it.displayName, it.relativePath, it.sourceId, it.sourceOrder, it.sourceKind, it.sourceRootUri)
        }, PlaybackOrder.NATURAL_ASC, null,
        folderNameOf = { dev.abdus.apps.shimmer.p1.SourcePathFormatter.folderName(it) },
        sourcePathOf = { dev.abdus.apps.shimmer.p1.SourcePathFormatter.shorten(it.sourceRootUri.ifBlank { it.sourceId }) },
    )
}
