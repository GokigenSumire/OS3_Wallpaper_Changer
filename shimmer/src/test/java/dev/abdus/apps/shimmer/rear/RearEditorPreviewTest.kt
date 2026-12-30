package dev.abdus.apps.shimmer.rear

import android.graphics.Bitmap
import dev.abdus.apps.shimmer.ImageSet
import dev.abdus.apps.shimmer.media.MediaClip
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.media.MotionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RearEditorPreviewTest {
    private fun poster(): ImageSet {
        val bitmap = Bitmap.createBitmap(3, 4, Bitmap.Config.ARGB_8888)
        return ImageSet(
            original = bitmap,
            id = "content://rear/motion",
            width = 3,
            height = 4,
            sourceWidth = 3,
            sourceHeight = 4,
        )
    }

    @Test fun liveMotionPhotoPreviewUsesEmbeddedVideoOrientedDimensions() {
        val source = poster().copy(
            mediaClip = MediaClip(
                uri = "content://rear/motion",
                kind = MediaKind.MOTION_PHOTO,
                videoWidth = 1920,
                videoHeight = 1080,
            ),
        )
        val live = rearEditorLogicalImageSet(source, MotionMode.LOOP)

        assertEquals(1920, live.width)
        assertEquals(1080, live.height)
        assertEquals(1920, live.sourceWidth)
        assertEquals(1080, live.sourceHeight)
        assertSame(source.original, live.original)
        assertEquals(3, source.width)
        assertEquals(4, source.height)
    }

    @Test fun stillModeKeepsPosterDimensionsForConsistentStaticHostBake() {
        val source = poster().copy(
            mediaClip = MediaClip(
                uri = "content://rear/motion",
                kind = MediaKind.MOTION_PHOTO,
                videoWidth = 1920,
                videoHeight = 1080,
            ),
        )
        val still = rearEditorLogicalImageSet(source, MotionMode.STILL)

        assertSame(source, still)
        assertEquals(3, still.width)
        assertEquals(4, still.height)
        assertEquals(3, still.sourceWidth)
        assertEquals(4, still.sourceHeight)
    }

    @Test fun staticImageAndInvalidVideoDimensionsAreUnchanged() {
        val stillImage = poster()
        assertSame(stillImage, rearEditorLogicalImageSet(stillImage, MotionMode.LOOP))

        val invalidClip = poster().copy(
            mediaClip = MediaClip(
                uri = "content://rear/video",
                kind = MediaKind.VIDEO,
                videoWidth = 0,
                videoHeight = 0,
            ),
        )
        assertSame(invalidClip, rearEditorLogicalImageSet(invalidClip, MotionMode.ONCE))
    }
}
