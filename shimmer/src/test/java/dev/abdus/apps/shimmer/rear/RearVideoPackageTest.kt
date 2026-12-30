package dev.abdus.apps.shimmer.rear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import android.media.MediaCodec
import android.media.MediaExtractor
import dev.abdus.apps.shimmer.media.MediaByteRange
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.TransformMath
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class RearVideoPackageTest {
    @Test fun codecPolicyAcceptsHostH264AndHevcOnly() {
        assertTrue(RearVideoPackage.supportsVideoCodec("video/avc"))
        assertTrue(RearVideoPackage.supportsVideoCodec("video/hevc"))
        assertTrue(RearVideoPackage.supportsVideoCodec("video/h265"))
        assertFalse(RearVideoPackage.supportsVideoCodec("video/vp9"))
        assertFalse(RearVideoPackage.supportsVideoCodec("video/av01"))
        assertFalse(RearVideoPackage.supportsVideoCodec(null))
    }

    @Test fun extractorFlagsMapToAllowedMuxerFlags() {
        assertEquals(MediaCodec.BUFFER_FLAG_KEY_FRAME, RearVideoPackage.muxerFlags(MediaExtractor.SAMPLE_FLAG_SYNC))
        assertEquals(0, RearVideoPackage.muxerFlags(0))
        try {
            RearVideoPackage.muxerFlags(MediaExtractor.SAMPLE_FLAG_ENCRYPTED)
            fail("encrypted sample must be rejected")
        } catch (_: RearProblem) {
        }
    }

    @Test fun mediaKindUsesVideoMimeOrExtension() {
        assertEquals(RearMediaKind.VIDEO, rearMediaKind("content://media/123", "video/mp4"))
        assertEquals(RearMediaKind.VIDEO, rearMediaKind("file:///gallery/clip.mp4", null))
        assertEquals(RearMediaKind.STILL, rearMediaKind("content://media/123", "image/jpeg"))
        assertEquals(RearMediaKind.STILL, rearMediaKind("file:///gallery/photo.jpg", null))
    }

    @Test fun videoIdentityIsStableAndChangesWithMetadataOrFit() {
        val info = RearVideoInfo(width = 1920, height = 1080, rotation = 90, durationMs = 12_345, sizeBytes = 2_000_000)
        val first = RearVideoPackage.identity("content://video/1", info, fit = false)
        val same = RearVideoPackage.identity("content://video/1", info, fit = false)
        assertEquals(first, same)
        assertNotEquals(first, RearVideoPackage.identity("content://video/1", info, fit = false, loop = false))
        assertNotEquals(first, RearVideoPackage.identity("content://video/1", info, fit = true))
        assertNotEquals(first, RearVideoPackage.identity("content://video/2", info, fit = false))
        assertNotEquals(first, RearVideoPackage.identity("content://video/1", info.copy(rotation = 0), fit = false))
        assertNotEquals(first, RearVideoPackage.identity("content://video/1", info.copy(sizeBytes = 2_000_001), fit = false))
        assertNotEquals(first, RearVideoPackage.identity("content://video/1", info, fit = false, transform = ImageTransform(userScale = 1.25f)))
        assertFalse(first.contains('/'))
        assertFalse(first.contains(':'))
    }

    @Test fun manifestUsesHostVideoFitCropScaleModeAndContainGeometry() {
        val info = RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5_000, sizeBytes = 1_000_000)
        val viewport = RearViewport(904, 572)
        val fill = RearVideoPackage.manifest(fit = false, info = info, viewport = viewport)
        val fit = RearVideoPackage.manifest(fit = true, info = info, viewport = viewport)
        listOf(fill, fit).forEach { xml ->
            assertTrue(xml.startsWith("<Widget"))
            assertTrue(xml.contains("<Video "))
            assertTrue(xml.contains("name=\"bgVideo\""))
            assertTrue(xml.contains("command=\"config\""))
            assertTrue(xml.contains("path=\"'assets/video.mp4'\""))
            assertTrue(xml.contains("loop=\"1\""))
            assertTrue(xml.contains("scaleMode=\"2\""))
            assertFalse(xml.contains("scaleMode=\"1\""))
        }
        val fitVideo = documentVideo(fit)
        assertEquals("1080", fitVideo.getAttribute("w"))
        assertEquals("607.5", fitVideo.getAttribute("h"))
        assertEquals("0", fitVideo.getAttribute("x"))
        assertEquals("37.75", fitVideo.getAttribute("y"))
        assertEquals("540", fitVideo.getAttribute("centerX"))
        assertEquals("303.75", fitVideo.getAttribute("centerY"))
        assertEquals("1", fitVideo.getAttribute("scaleX"))
        assertEquals("1", fitVideo.getAttribute("scaleY"))
        assertFalse(fill.contains("content://"))
        assertFalse(fill.contains("file://"))
    }

    @Test fun manifestMapsP3PositionScaleRotationAndMirrorToHostVideo() {
        val info = RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5_000, sizeBytes = 1_000_000)
        val viewport = RearViewport(904, 572)
        val transform = ImageTransform(
            fitMode = FitMode.CONTAIN,
            userScale = 1.25f,
            offsetX = 0.1f,
            offsetY = -0.05f,
            rotationDegrees = 30f,
            mirrorHorizontal = true,
            mirrorVertical = false,
            blurFill = true,
        )
        val host = rearVideoHostTransform(transform, info, viewport)
        assertTrue(host != null)
        val xml = RearVideoPackage.manifest(
            fit = false,
            loop = true,
            transform = transform,
            info = info,
            viewport = viewport,
        )
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val video = document.getElementsByTagName("Video").item(0) as org.w3c.dom.Element
        assertEquals("2", video.getAttribute("scaleMode"))
        assertEquals("30", video.getAttribute("rotation"))
        assertEquals(host!!.widthPixels, video.getAttribute("w").toFloat(), 0.01f)
        assertEquals(host.heightPixels, video.getAttribute("h").toFloat(), 0.01f)
        assertEquals(host.centerX, video.getAttribute("centerX").toFloat(), 0.01f)
        assertEquals(host.centerY, video.getAttribute("centerY").toFloat(), 0.01f)
        assertEquals(host.scaleX, video.getAttribute("scaleX").toFloat(), 0.001f)
        assertEquals(host.scaleY, video.getAttribute("scaleY").toFloat(), 0.001f)
        assertEquals(host.xPixels, video.getAttribute("x").toFloat(), 0.01f)
        assertEquals(host.yPixels, video.getAttribute("y").toFloat(), 0.01f)
        assertTrue(host.scaleX < 0f)
        assertTrue(host.scaleY > 0f)
        assertTrue(xml.contains("command=\"config\""))
        assertTrue(xml.contains("scaleMode=\"2\""))
        assertFalse(xml.contains("scaleMode=\"1\""))
    }

    @Test fun hostVideoScaleMatchesP3FitAndRotationMath() {
        val info = RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5_000, sizeBytes = 1_000_000)
        val viewport = RearViewport(904, 572)
        val contain = rearVideoHostTransform(
            ImageTransform(fitMode = FitMode.CONTAIN, userScale = 1f, rotationDegrees = 0f),
            info,
            viewport,
        )!!
        assertEquals(1f, contain.scaleX, 0.0005f)
        assertEquals(1f, contain.scaleY, 0.0005f)

        val cover = rearVideoHostTransform(
            ImageTransform(fitMode = FitMode.COVER, userScale = 1f, rotationDegrees = 0f),
            info,
            viewport,
        )!!
        assertTrue(cover.scaleX > 1f)

        val rotated = rearVideoHostTransform(
            ImageTransform(fitMode = FitMode.CONTAIN, userScale = 1f, rotationDegrees = 90f),
            info,
            viewport,
        )!!
        assertEquals(rotated.scaleX, rotated.scaleY, 0.0005f)
        assertTrue(rotated.scaleX > 0f && rotated.scaleX < contain.scaleX)
    }

    @Test fun hostViewTransformMatchesEditorGeometryAcrossRotationAndMirror() {
        val info = RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5_000, sizeBytes = 1_000_000)
        val viewport = RearViewport(904, 572)
        val viewWidth = viewport.renderWidth.toDouble()
        val viewHeight = viewport.renderHeight.toDouble()
        for (rotation in listOf(0f, 30f, 90f, 180f, -45f)) {
            for (mirrorH in listOf(false, true)) {
                for (mirrorV in listOf(false, true)) {
                    val transform = ImageTransform(
                        fitMode = FitMode.COVER,
                        userScale = 1.2f,
                        offsetX = 0.08f,
                        offsetY = -0.06f,
                        rotationDegrees = rotation,
                        mirrorHorizontal = mirrorH,
                        mirrorVertical = mirrorV,
                    )
                    val host = rearVideoHostTransform(transform, info, viewport)!!
                    val corners = hostCorners(host)
                    val expectedWidth = info.width * TransformMath.totalScale(transform, info.width, info.height, viewWidth.toInt(), viewHeight.toInt())
                    val expectedHeight = info.height * TransformMath.totalScale(transform, info.width, info.height, viewWidth.toInt(), viewHeight.toInt())
                    val radians = Math.toRadians(rotation.toDouble())
                    val c = abs(cos(radians))
                    val s = abs(sin(radians))
                    val expectedBoundsW = expectedWidth * c + expectedHeight * s
                    val expectedBoundsH = expectedWidth * s + expectedHeight * c
                    val boundsW = corners.maxOf { it.first } - corners.minOf { it.first }
                    val boundsH = corners.maxOf { it.second } - corners.minOf { it.second }
                    val centerX = corners.map { it.first }.average()
                    val centerY = corners.map { it.second }.average()
                    assertEquals(viewWidth / 2 + transform.offsetX * viewWidth, centerX, 0.02)
                    assertEquals(viewHeight / 2 + transform.offsetY * viewHeight, centerY, 0.02)
                    assertEquals(expectedBoundsW, boundsW, 0.05)
                    assertEquals(expectedBoundsH, boundsH, 0.05)
                }
            }
        }
    }

    private fun hostCorners(host: RearVideoHostTransform): List<Pair<Double, Double>> {
        val radians = Math.toRadians(host.rotationDegrees.toDouble())
        val c = cos(radians)
        val s = sin(radians)
        return listOf(
            0.0 to 0.0,
            host.widthPixels.toDouble() to 0.0,
            host.widthPixels.toDouble() to host.heightPixels.toDouble(),
            0.0 to host.heightPixels.toDouble(),
        ).map { (lx, ly) ->
            val dx = lx - host.centerX
            val dy = ly - host.centerY
            val scaledX = dx * host.scaleX
            val scaledY = dy * host.scaleY
            val rx = scaledX * c - scaledY * s
            val ry = scaledX * s + scaledY * c
            (host.xPixels + host.centerX + rx) to (host.yPixels + host.centerY + ry)
        }
    }

    private fun documentVideo(xml: String): org.w3c.dom.Element {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        return document.getElementsByTagName("Video").item(0) as org.w3c.dom.Element
    }

    @Test fun manifestDisablesLoopForOnceMode() {
        val loop = RearVideoPackage.manifest(fit = false, loop = true)
        val once = RearVideoPackage.manifest(fit = false, loop = false)
        assertTrue(loop.contains("loop=\"1\""))
        assertTrue(once.contains("loop=\"0\""))
        assertFalse(once.contains("loop=\"1\""))
    }

    @Test fun enteringAndExitingAodDoesNotInterruptTheCurrentVideo() {
        val manifest = RearVideoPackage.manifest(fit = true, loop = false)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest.byteInputStream())
        val triggers = document.getElementsByTagName("Trigger")
        val actions = (0 until triggers.length).map { triggers.item(it) as org.w3c.dom.Element }
            .associateBy { it.getAttribute("action") }
        assertTrue(manifest.contains("""name="os3RearVideoAod""""))
        for (action in listOf("enterAod", "exitAod")) {
            val trigger = actions.getValue(action)
            assertEquals(0, trigger.getElementsByTagName("FunctionCommand").length)
            assertEquals(0, trigger.getElementsByTagName("FrameRateCommand").length)
        }
        val pauseGuard = actions.getValue("pause").getElementsByTagName("IfCommand").item(0) as org.w3c.dom.Element
        assertEquals("(#isAod == 0)", pauseGuard.getAttribute("ifCondition"))
    }

    @Test fun packageContainsVideoPreviewAndWellFormedXml() {
        val video = File.createTempFile("rear-video-test-", ".mp4")
        try {
            val videoBytes = byteArrayOf(1, 2, 3, 4, 5)
            video.writeBytes(videoBytes)
            val preview = byteArrayOf(9, 8, 7)
            val written = ByteArrayOutputStream()
            RearVideoPackage.writePackage(written, video, preview, fit = false)
            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(written.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                }
            }
            assertEquals(
                setOf("manifest.xml", "var_config.xml", "preview.jpg", "assets/video.mp4"),
                entries.keys,
            )
            assertTrue(entries.getValue("assets/video.mp4").contentEquals(videoBytes))
            assertTrue(entries.getValue("preview.jpg").contentEquals(preview))

            val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            val manifest = parser.parse(entries.getValue("manifest.xml").inputStream())
            assertEquals("Widget", manifest.documentElement.nodeName)
            assertEquals(1, manifest.getElementsByTagName("Video").length)
            val config = parser.parse(entries.getValue("var_config.xml").inputStream())
            assertEquals("preview.jpg", config.getElementsByTagName("item").item(0).textContent)
        } finally {
            video.delete()
        }
    }

    @Test fun writePackageEmbedsTransformGeometryIntoManifest() {
        val video = File.createTempFile("rear-video-transform-test-", ".mp4")
        try {
            video.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
            val info = RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5_000, sizeBytes = 1_000_000)
            val viewport = RearViewport(904, 572)
            val transform = ImageTransform(
                fitMode = FitMode.COVER,
                userScale = 1.25f,
                offsetX = 0.1f,
                offsetY = -0.05f,
                rotationDegrees = 30f,
                mirrorHorizontal = true,
                mirrorVertical = false,
                blurFill = false,
            )
            val expected = rearVideoHostTransform(transform, info, viewport)!!
            val written = ByteArrayOutputStream()
            RearVideoPackage.writePackage(
                written,
                video,
                byteArrayOf(9, 8, 7),
                fit = false,
                transform = transform,
                info = info,
                viewport = viewport,
            )
            val manifestBytes = ZipInputStream(written.toByteArray().inputStream()).use { zip ->
                var found: ByteArray? = null
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val bytes = zip.readBytes()
                    if (entry.name == "manifest.xml") found = bytes
                }
                found ?: error("manifest.xml missing")
            }
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(manifestBytes.inputStream())
            val videoElement = document.getElementsByTagName("Video").item(0) as org.w3c.dom.Element
            assertEquals("2", videoElement.getAttribute("scaleMode"))
            assertEquals("30", videoElement.getAttribute("rotation"))
            assertEquals(expected.widthPixels, videoElement.getAttribute("w").toFloat(), 0.01f)
            assertEquals(expected.heightPixels, videoElement.getAttribute("h").toFloat(), 0.01f)
            assertEquals(expected.centerX, videoElement.getAttribute("centerX").toFloat(), 0.01f)
            assertEquals(expected.centerY, videoElement.getAttribute("centerY").toFloat(), 0.01f)
            assertEquals(expected.scaleX, videoElement.getAttribute("scaleX").toFloat(), 0.001f)
            assertEquals(expected.scaleY, videoElement.getAttribute("scaleY").toFloat(), 0.001f)
            assertEquals(expected.xPixels, videoElement.getAttribute("x").toFloat(), 0.01f)
            assertEquals(expected.yPixels, videoElement.getAttribute("y").toFloat(), 0.01f)
            assertTrue(expected.scaleX < 0f)
        } finally {
            video.delete()
        }
    }

    @Test fun packageLimitLeavesRoomBelowHostLimit() {
        assertTrue(RearVideoPackage.MAX_PACKAGE_BYTES <= 180L * 1024L * 1024L)
        assertTrue(RearVideoPackage.MAX_PACKAGE_BYTES < 200L * 1024L * 1024L)
    }

    @Test fun partialFrameFlagsAreRejectedBeforeMuxerWrite() {
        try {
            RearVideoPackage.muxerFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)
            fail("partial frame must be rejected")
        } catch (_: RearProblem) {
        }
    }

    @Test fun locateSliceRespectsAssetOffsetAndByteRangeBounds() {
        assertEquals(RearSlice(0, 100), RearVideoPackage.locateSlice(0, 100, null))
        assertEquals(RearSlice(15, 20), RearVideoPackage.locateSlice(10, 100, MediaByteRange(5, 20)))
        assertEquals(null, RearVideoPackage.locateSlice(10, 100, MediaByteRange(95, 10)))
        assertEquals(RearSlice(0, -1), RearVideoPackage.locateSlice(0, -1, null))
        assertEquals(null, RearVideoPackage.locateSlice(10, -1, null))
        assertEquals(null, RearVideoPackage.locateSlice(10, 100, MediaByteRange(90, 11)))
    }

    @Test fun motionPhotoIdentityIncludesRangeAndSourceKind() {
        val info = RearVideoInfo(width = 640, height = 360, rotation = 0, durationMs = 3000, sizeBytes = 254132)
        val range = MediaByteRange(77_917, 254_132)
        val motion = RearVideoPlan(info, range, motionPhoto = true)
        val motionId = RearVideoPackage.identity("content://photos/1", motion, fit = false)
        val plainId = RearVideoPackage.identity("content://photos/1", info, fit = false)
        assertNotEquals(motionId, plainId)
        assertNotEquals(motionId, RearVideoPackage.identity("content://photos/1", motion.copy(range = MediaByteRange(77_918, 254_132)), fit = false))
        assertNotEquals(motionId, RearVideoPackage.identity("content://photos/1", motion, fit = true))
        assertNotEquals(
            motionId,
            RearVideoPackage.identity("content://photos/1", motion, fit = false, transform = ImageTransform(offsetX = 0.2f)),
        )
        assertTrue(motionId.endsWith("c"))
    }
}
