package dev.abdus.apps.shimmer.rear

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.P3Defaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RearTransformRendererTest {
    @Test fun renderUsesCanonicalRearViewportAspect() {
        val source = solid(100, 100, Color.RED)
        val output = RearTransformRenderer.render(source, ImageTransform(blurFill = false), RearViewport(904, 572))
        assertEquals(1080, output.width)
        assertEquals(683, output.height)
    }

    @Test fun mirrorFlipsHorizontalComposition() {
        val source = twoSides()
        val viewport = RearViewport(200, 126, renderWidth = 200)
        val normal = RearTransformRenderer.render(source, ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.COVER, blurFill = false), viewport)
        val mirrored = RearTransformRenderer.render(source,
            ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.COVER, mirrorHorizontal = true, blurFill = false), viewport)
        assertTrue(red(normal.getPixel(20, 63)))
        assertTrue(blue(normal.getPixel(180, 63)))
        assertTrue(blue(mirrored.getPixel(20, 63)))
        assertTrue(red(mirrored.getPixel(180, 63)))
    }

    @Test fun clockwiseQuarterTurnMovesTopLeftToTopRight() {
        val source = quadrants()
        val viewport = RearViewport(100, 100, renderWidth = 100)
        val output = RearTransformRenderer.render(source,
            ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.COVER, rotationDegrees = 90f, blurFill = false), viewport)
        assertTrue(red(output.getPixel(80, 20)))
        assertTrue(blue(output.getPixel(20, 80)))
    }

    @Test fun panMovesByViewportFractionAndLeavesBackground() {
        val source = solid(200, 126, Color.RED)
        val viewport = RearViewport(200, 126, renderWidth = 200)
        val output = RearTransformRenderer.render(source,
            ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.COVER, offsetX = 0.25f, blurFill = false), viewport)
        assertEquals(16, Color.red(output.getPixel(10, 63)))
        assertTrue(red(output.getPixel(100, 63)))
    }

    @Test fun blurFillCoversContainMarginOnlyWhenEnabled() {
        val source = solid(100, 100, Color.RED)
        val viewport = RearViewport(200, 100, renderWidth = 200)
        val contain = ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.CONTAIN, blurFill = true)
        val filled = RearTransformRenderer.render(source, contain, viewport)
        val plain = RearTransformRenderer.render(source, contain.copy(blurFill = false), viewport)
        assertTrue(Color.red(filled.getPixel(10, 50)) > Color.green(filled.getPixel(10, 50)))
        assertEquals(16, Color.red(plain.getPixel(10, 50)))
    }

    @Test fun placementMatrixCenterFollowsOffset() {
        val matrix = RearTransformRenderer.placementMatrix(
            ImageTransform(fitMode = dev.abdus.apps.shimmer.p3.FitMode.COVER, offsetX = 0.25f, offsetY = -0.1f),
            200, 100, 200, 100,
        )
        val point = floatArrayOf(100f, 50f)
        matrix.mapPoints(point)
        assertEquals(150f, point[0], 0.01f)
        assertEquals(40f, point[1], 0.01f)
        val identity = RearTransformRenderer.placementMatrix(ImageTransform(), 200, 100, 200, 100)
        val corners = floatArrayOf(0f, 0f, 200f, 100f)
        identity.mapPoints(corners)
        assertEquals(0f, corners[0], 0.01f)
        assertEquals(0f, corners[1], 0.01f)
        assertEquals(200f, corners[2], 0.01f)
        assertEquals(100f, corners[3], 0.01f)
    }

    @Test fun bakedPackageContainsValidGestureMarkerAndBakedMaml() {
        val marker = RearGestureMarker("personal.wallpaper.os3", "0123456789abcdef0123456789abcdef", true)
        val bytes = ByteArrayOutputStream()
        RearPackage.write(bytes, byteArrayOf(1, 2, 3), 1080, 683, fit = false, gesture = marker, baked = true)
        val entries = unzip(bytes.toByteArray())
        val xml = entries.getValue("manifest.xml").decodeToString()
        assertTrue(xml.contains("os3RearGestureToken"))
        assertTrue(xml.contains(marker.token))
        assertTrue(xml.contains(marker.packageName))
        assertTrue(xml.contains("<Button name=\"os3RearGesture\""))
        assertTrue(xml.contains("max(1080/1080,#rearH/683)"))
        assertTrue(xml.contains("w=\"1080*#zoom\""))
        assertTrue(xml.contains("<Rectangle"))
        assertTrue(xml.indexOf("<Image") < xml.indexOf("<Button"))
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
    }

    @Test fun videoManifestCarriesMarkerAndChangesIdentity() {
        val marker = RearGestureMarker("personal.wallpaper.os3.debug", "fedcba9876543210fedcba9876543210", true)
        val xml = RearVideoPackage.manifest(fit = true, gesture = marker)
        assertTrue(xml.contains("os3RearGesturePackage"))
        assertTrue(xml.contains(marker.token))
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val info = RearVideoInfo(1920, 1080, 0, 5000, 1000)
        assertNotEquals(RearVideoPackage.identity("content://v", info, false),
            RearVideoPackage.identity("content://v", info, false, gesture = marker))
    }


    @Test fun samplingModesUseDistinctBakedFillShapes() {
        val source = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) for (x in 0 until 100) {
            source.setPixel(x, y, Color.rgb(40 + x * 2, 30 + y * 2, 180 - x))
        }
        val transform = ImageTransform(fitMode = FitMode.CONTAIN, blurFill = true)
        val viewport = RearViewport(200, 100, renderWidth = 200)
        val samples = (0..2).map { mode ->
            val rendered = RearTransformRenderer.render(source, transform, viewport, mode)
            val pixels = intArrayOf(rendered.getPixel(10, 20), rendered.getPixel(10, 80), rendered.getPixel(100, 50))
            rendered.recycle()
            pixels.toList()
        }
        assertTrue(samples.distinct().size >= 2)
        samples.forEach { pixels -> assertTrue(pixels.any { Color.red(it) > 16 || Color.green(it) > 18 || Color.blue(it) > 23 }) }
    }

    @Test fun movingFitMapsP3ModesToHostContainOrCover() {
        assertTrue(rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.CONTAIN), 1000, 500, 1000, 500))
        assertTrue(!rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.COVER), 1000, 500, 1000, 500))
        assertTrue(rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.FIT_WIDTH), 1200, 500, 1000, 683))
        assertTrue(!rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.FIT_WIDTH), 700, 500, 1000, 683))
        assertTrue(rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.FIT_HEIGHT), 700, 500, 1000, 683))
        assertTrue(!rearMovingFitUsesContain(P3Defaults(fitMode = FitMode.FIT_HEIGHT), 1200, 500, 1000, 683))
        assertTrue(rearMovingFitUsesContain(P3Defaults(smartFit = true), 4000, 1000, 1080, 683))
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
                zip.closeEntry()
            }
        }
    }

    private fun solid(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun twoSides(): Bitmap {
        val bitmap = Bitmap.createBitmap(200, 126, Bitmap.Config.ARGB_8888)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            bitmap.setPixel(x, y, if (x < bitmap.width / 2) Color.RED else Color.BLUE)
        }
        return bitmap
    }

    private fun quadrants(): Bitmap {
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) for (x in 0 until 100) {
            bitmap.setPixel(x, y, when {
                x < 50 && y < 50 -> Color.RED
                x >= 50 && y < 50 -> Color.GREEN
                x < 50 -> Color.YELLOW
                else -> Color.BLUE
            })
        }
        return bitmap
    }

    private fun red(color: Int) = Color.red(color) > 150 && Color.blue(color) < 100 && Color.green(color) < 100
    private fun blue(color: Int) = Color.blue(color) > 150 && Color.red(color) < 100 && Color.green(color) < 100
}
