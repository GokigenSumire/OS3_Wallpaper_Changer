package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.net.Uri
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import dev.abdus.apps.shimmer.p2.currentEntryTransform
import dev.abdus.apps.shimmer.p2.withTransformAtCursor
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.P3Defaults
import dev.abdus.apps.shimmer.p3.ResolvedTransform
import dev.abdus.apps.shimmer.p3.TransformResolution
import dev.abdus.apps.shimmer.ui.playback.displayedItemId

internal data class RearMediaProfile(val dimensions: RearImageDimensions, val moving: Boolean)

internal fun rearMediaProfile(
    context: Context,
    uri: Uri,
    video: RearVideoPlan? = runCatching { RearVideoPackage.plan(context, uri) }.getOrNull(),
): RearMediaProfile? {
    if (video != null) {
        return RearMediaProfile(RearImageDimensions(video.info.width, video.info.height), moving = true)
    }
    return RearImageDimensionsReader.read(context, uri)?.let { RearMediaProfile(it, moving = false) }
}

/** Pure placement resolution shared by delivery, inheritance and REAR editing tests. */
internal object RearPlacementResolver {
    fun resolve(
        freshAdvance: Boolean,
        targetEntry: ImageTransform?,
        targetSaved: ImageTransform?,
        defaults: P3Defaults,
        previousDisplayed: ImageTransform?,
        imageWidth: Int?,
        imageHeight: Int?,
        viewWidth: Int,
        viewHeight: Int,
        inheritFitMode: Boolean = true,
    ): ResolvedTransform {
        var resolved = TransformResolution.resolve(
            freshAdvance = freshAdvance,
            entryTransform = targetEntry,
            saved = targetSaved,
            defaults = defaults,
            previousDisplayed = previousDisplayed,
        )
        if (resolved.annotateHistory && !inheritFitMode) {
            val fit = defaults.adaptedTo(imageWidth ?: 0, imageHeight ?: 0, viewWidth, viewHeight).fitMode
            resolved = resolved.copy(transform = resolved.transform.copy(fitMode = fit))
        }
        if (imageWidth != null && imageHeight != null && imageWidth > 0 && imageHeight > 0 &&
            viewWidth > 0 && viewHeight > 0) {
            resolved = TransformResolution.adaptFit(resolved, defaults, imageWidth, imageHeight, viewWidth, viewHeight)
            if (resolved.annotateHistory) {
                resolved = TransformResolution.fitInherited(resolved, imageWidth, imageHeight, viewWidth, viewHeight)
            }
        }
        return resolved
    }
}

internal data class RearResolvedChoice(
    val transform: ImageTransform,
    val defaults: P3Defaults,
    val snapshot: PlaybackSnapshot,
)

internal fun resolveRearChoice(
    preferences: WallpaperPreferences,
    store: PlaybackSnapshotStore,
    before: PlaybackSnapshot?,
    choice: RearChoice,
    profile: RearMediaProfile?,
    viewport: RearViewport,
    readProfile: (Uri) -> RearMediaProfile?,
): RearResolvedChoice {
    fun resolve(
        id: String,
        snapshot: PlaybackSnapshot?,
        media: RearMediaProfile?,
        defaults: P3Defaults,
        fresh: Boolean = false,
        previous: ImageTransform? = null,
        inheritFitMode: Boolean = true,
    ) = RearPlacementResolver.resolve(
        freshAdvance = fresh,
        targetEntry = snapshot?.currentEntryTransform(id),
        targetSaved = store.loadImageTransform(id),
        defaults = defaults,
        previousDisplayed = previous,
        imageWidth = media?.dimensions?.width,
        imageHeight = media?.dimensions?.height,
        viewWidth = viewport.renderWidth,
        viewHeight = viewport.renderHeight,
        inheritFitMode = inheritFitMode,
    )

    val moving = profile?.moving == true
    val defaults = preferences.getP3Defaults(moving)
    val previousId = before?.displayedItemId()?.takeIf { choice.freshAdvance && defaults.inheritPrevious }
    val previousProfile = previousId?.let { readProfile(Uri.parse(it)) }
    val previous = previousId?.let {
        resolve(it, before, previousProfile, preferences.getP3Defaults(previousProfile?.moving == true)).transform
    }
    val resolved = resolve(
        choice.id, choice.snapshot, profile, defaults, choice.freshAdvance, previous,
        inheritFitMode = moving == (previousProfile?.moving == true),
    )
    val transform = if (moving) resolved.transform.copy(blurFill = false) else resolved.transform
    val adaptedDefaults = profile?.dimensions?.let {
        defaults.adaptedTo(it.width, it.height, viewport.renderWidth, viewport.renderHeight)
    } ?: defaults
    val editorDefaults = if (moving) adaptedDefaults.copy(blurFill = false) else adaptedDefaults
    val snapshot = if (resolved.annotateHistory) choice.snapshot.withTransformAtCursor(resolved.transform) else choice.snapshot
    return RearResolvedChoice(transform, editorDefaults, snapshot)
}
