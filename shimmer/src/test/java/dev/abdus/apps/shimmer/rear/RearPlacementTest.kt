package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import dev.abdus.apps.shimmer.p2.currentEntryTransform
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.P3Defaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RearPlacementTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = WallpaperPreferences.create(app, WallpaperTarget.REAR)
    private val store = PlaybackSnapshotStore(app, WallpaperTarget.REAR)
    private val viewport = RearViewport(904, 572)
    @Test fun smartFitAdaptsDefaultToImageAndViewportAspect() {
        val defaults = P3Defaults(fitMode = FitMode.COVER, blurFill = true, smartFit = true)
        val resolved = RearPlacementResolver.resolve(
            freshAdvance = false,
            targetEntry = null,
            targetSaved = null,
            defaults = defaults,
            previousDisplayed = null,
            imageWidth = 4000,
            imageHeight = 1000,
            viewWidth = 1080,
            viewHeight = 683,
        )
        assertEquals(FitMode.FIT_WIDTH, resolved.transform.fitMode)
        assertTrue(resolved.transform.blurFill)
    }

    @Test fun inheritedPlacementIsRecordedAndFittedVisible() {
        val defaults = P3Defaults(inheritPrevious = true)
        val previous = ImageTransform(fitMode = FitMode.COVER, offsetX = 2f, userScale = 1f)
        val resolved = RearPlacementResolver.resolve(
            freshAdvance = true,
            targetEntry = null,
            targetSaved = null,
            defaults = defaults,
            previousDisplayed = previous,
            imageWidth = 50,
            imageHeight = 100,
            viewWidth = 200,
            viewHeight = 100,
        )
        assertTrue(resolved.annotateHistory)
        assertTrue(resolved.transform.offsetX < 1f)
    }

    @Test fun disabledInheritanceNeverCopiesPreviousPlacement() {
        val defaults = P3Defaults(inheritPrevious = false)
        val resolved = RearPlacementResolver.resolve(
            true, null, null, defaults, ImageTransform(fitMode = FitMode.CONTAIN), 1, 1, 10, 10,
        )
        assertFalse(resolved.annotateHistory)
        assertEquals(defaults.fitMode, resolved.transform.fitMode)
    }

    @Test fun videoAndMotionPhotoUseMovingFitInPlaybackPackageAndEditorDefaults() {
        preferences.setP3DefaultFitMode(FitMode.COVER)
        preferences.setP3DefaultFitMode(FitMode.CONTAIN, moving = true)
        val info = RearVideoInfo(1920, 1080, 0, 1_000, 1024)
        for (motionPhoto in listOf(false, true)) {
            val id = if (motionPhoto) "file:///photo.jpg" else "file:///video.mp4"
            val plan = RearVideoPlan(info, motionPhoto = motionPhoto)
            val profile = requireNotNull(rearMediaProfile(app, Uri.parse(id), plan))
            val resolved = resolveRearChoice(preferences, store, null, choice(id), profile, viewport) { error("not inherited") }
            assertEquals(FitMode.CONTAIN, resolved.transform.fitMode)
            assertEquals(FitMode.CONTAIN, resolved.defaults.fitMode)
            assertFalse(resolved.transform.blurFill)
            val fit = requireNotNull(rearVideoHostTransform(resolved.transform, info, viewport))
            assertEquals(1f, fit.scaleX, 0.001f)
        }
        val photo = resolveRearChoice(preferences, store, null, choice("file:///still.jpg"),
            RearMediaProfile(RearImageDimensions(1920, 1080), moving = false), viewport) { error("not inherited") }
        assertEquals(FitMode.COVER, photo.transform.fitMode)
        assertTrue(photo.transform.blurFill)
    }

    @Test fun crossMediaInheritanceKeepsZoomButUsesMovingSmartFitAndRecordsItInHistory() {
        preferences.setP3DefaultFitMode(FitMode.COVER)
        preferences.setP3SmartFit(moving = true)
        preferences.setP3InheritPrevious(true)
        val photo = choice("file:///still.jpg")
        val photoProfile = RearMediaProfile(RearImageDimensions(404, 502), moving = false)
        val movie = choice("file:///video.mp4", fresh = true)
        val movieProfile = RearMediaProfile(RearImageDimensions(2000, 1000), moving = true)
        val zoomed = ImageTransform(fitMode = FitMode.COVER, userScale = 1.4f)
        val before = photo.snapshot.copy(historyTransforms = listOf(zoomed))
        val resolved = resolveRearChoice(preferences, store, before, movie, movieProfile, viewport) { photoProfile }
        assertEquals(FitMode.FIT_WIDTH, resolved.transform.fitMode)
        assertEquals(1.4f, resolved.transform.userScale, 0.001f)
        assertEquals(FitMode.FIT_WIDTH, resolved.snapshot.currentEntryTransform(movie.id)?.fitMode)
    }

    @Test fun savedMovingPlacementOverridesMovingDefault() {
        preferences.setP3DefaultFitMode(FitMode.COVER, moving = true)
        val movie = choice("file:///video.mp4")
        val saved = ImageTransform(fitMode = FitMode.FIT_HEIGHT, userScale = 1.25f)
        assertTrue(store.commitImageTransformIfAllowed(movie.id, saved) { true })
        val resolved = resolveRearChoice(preferences, store, null, movie,
            RearMediaProfile(RearImageDimensions(500, 2000), moving = true), viewport) { error("not inherited") }
        assertEquals(saved.copy(blurFill = false), resolved.transform)
        assertEquals(FitMode.COVER, resolved.defaults.fitMode)
        assertNotNull(store.loadImageTransform(movie.id))
    }

    private fun choice(id: String, fresh: Boolean = false) =
        RearChoice(id, PlaybackSnapshot(historyIds = listOf(id), historyCursor = 0, currentId = id), fresh)
}
