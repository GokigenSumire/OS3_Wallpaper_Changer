package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RearCameraGuideTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun referenceGeometryPlacesDualCamerasOnLeftTopAndBottom() {
        val circles = RearCameraGuideGeometry.circles(904f, 572f)
        assertEquals(2, circles.size)
        val top = circles[0]
        val bottom = circles[1]
        assertEquals(138.3f, top.centerX, 0.2f)
        assertEquals(143.6f, top.centerY, 0.2f)
        assertEquals(122.9f, top.radius, 0.2f)
        assertEquals(top.centerX, bottom.centerX, 0.01f)
        assertEquals(429.0f, bottom.centerY, 0.2f)
        assertEquals(top.radius, bottom.radius, 0.01f)
        assertTrue(top.centerY < bottom.centerY)
        for (circle in circles) {
            assertTrue(circle.centerX - circle.radius >= 0f)
            assertTrue(circle.centerX + circle.radius <= 904f)
            assertTrue(circle.centerY - circle.radius >= 0f)
            assertTrue(circle.centerY + circle.radius <= 572f)
        }
    }

    @Test fun geometryScalesWithViewportSizeAndReturnsEmptyForInvalidSize() {
        val canonical = RearCameraGuideGeometry.circles(904f, 572f)
        val scaled = RearCameraGuideGeometry.circles(1808f, 1144f)
        assertEquals(canonical.size, scaled.size)
        for (i in canonical.indices) {
            assertEquals(canonical[i].centerX * 2f, scaled[i].centerX, 0.01f)
            assertEquals(canonical[i].centerY * 2f, scaled[i].centerY, 0.01f)
            assertEquals(canonical[i].radius * 2f, scaled[i].radius, 0.01f)
        }
        assertTrue(RearCameraGuideGeometry.circles(0f, 572f).isEmpty())
        assertTrue(RearCameraGuideGeometry.circles(904f, -1f).isEmpty())
    }

    @Test fun guideIsDecorativeAndNeverConsumesTouch() {
        val view = RearCameraGuideView(context)
        assertFalse(view.isClickable)
        assertFalse(view.isFocusable)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, view.importantForAccessibility)
        assertEquals(RearCameraGuideView.TAG, view.tag)
        assertNull(view.contentDescription)
    }

    @Test fun guideDrawsDualCameraRingsWithoutCoveringOtherPreviewAreas() {
        val view = RearCameraGuideView(context)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(904, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(572, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 904, 572)
        val bitmap = Bitmap.createBitmap(904, 572, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            view.draw(canvas)
            val centerX = (904f * 0.153f).roundToInt()
            val topRingY = (572f * 0.251f - 904f * 0.136f).roundToInt()
            assertTrue(Color.alpha(bitmap.getPixel(centerX, topRingY)) > 0)
            assertEquals(0, Color.alpha(bitmap.getPixel(895, 10)))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun previewLaysOutGuideExactlyOverCenteredRearSurface() {
        val preview = RearEditorPreview(context, RearViewport(904, 572)) {}
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(1220, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2656, View.MeasureSpec.EXACTLY),
        )
        preview.layout(0, 0, 1220, 2656)
        val surface = preview.findViewWithTag<View>(RearEditorPreview.SURFACE_TAG)
        val guide = preview.findViewWithTag<View>(RearCameraGuideView.TAG)
        assertNotNull(surface)
        assertNotNull(guide)
        assertEquals(surface!!.left, guide!!.left)
        assertEquals(surface.top, guide.top)
        assertEquals(surface.right, guide.right)
        assertEquals(surface.bottom, guide.bottom)
        assertEquals(0, guide.left)
        assertEquals(942, guide.top)
        assertEquals(1220, guide.width)
        assertEquals(772, guide.height)
        assertTrue(preview.indexOfChild(guide) > preview.indexOfChild(surface))
    }
}
