package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Binder
import hk.uwu.reareye.localtest.widgetapi.IRearWallpaperApiService as LocalService
import android.os.ParcelFileDescriptor
import dev.abdus.apps.shimmer.p3.ImageTransform
import androidx.test.core.app.ApplicationProvider
import hk.uwu.reareye.widgetapi.IRearWallpaperApiService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RearHostTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val host = RearHost(app)
    private var current = 42
    private var next = -1
    private var applySwitch = true
    private var visible = true
    private var imports = 0
    private var switches = 0
    private val updates = mutableListOf<Int>()
    private val entries = mutableMapOf(42 to Bundle().apply {
        putInt("wallpaperId", 42)
        putString("name", "已有壁纸")
        putString("author", "other")
        putBoolean("imported", true)
    })
    private fun service(type: Class<*>) = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(type)) { _, method, args ->
        when (method.name) {
            "asBinder" -> Binder()
            "getCatalog" -> Bundle().apply {
                putInt("currentWallpaperId", current)
                putParcelableArrayList("items", ArrayList(entries.values.filter { visible || it.getInt("wallpaperId") == 42 }))
            }
            "importWallpaperPackage", "updateWallpaperPackage" -> {
                val fresh = method.name == "importWallpaperPackage"
                val id = if (fresh) { imports++; next-- } else (args[0] as Int).also { updates.add(it) }
                val opts = args.last() as Bundle
                assertTrue((args[if (fresh) 0 else 1] as ParcelFileDescriptor).fileDescriptor.valid())
                entries[id] = Bundle().apply {
                    putInt("wallpaperId", id)
                    putString("name", opts.getString("metaTitleZhCn"))
                    putString("author", opts.getString("metaAuthor"))
                    putBoolean("imported", true)
                }
                Bundle().apply { putBoolean("success", true); putInt("wallpaperId", id) }
            }
            "switchWallpaper" -> {
                switches++
                if (applySwitch) current = args[0] as Int
                true
            }
            else -> error(method.name)
        }
    }
    private val api by lazy { RearApi(service(IRearWallpaperApiService::class.java) as IRearWallpaperApiService) }
    private val local by lazy { RearApi(service(LocalService::class.java) as LocalService) }

    @Test fun localProtocolUsesItsOwnPermissionAndBroadcastWithSameQueue() = runBlocking {
        assertEquals("hk.uwu.reareye.localtest.permission.ACCESS_REAR_WIDGET_API", local.protocol.permission)
        assertEquals("hk.uwu.reareye.localtest.wallpaperapi.REQUEST_HOOK_SERVICE", local.protocol.action)
        assertNotEquals(api.protocol, local.protocol)
        assertTrue(host.publish(local, jpeg(android.graphics.Color.RED), false) { true })
        assertTrue(host.publish(local, jpeg(android.graphics.Color.GREEN), false) { true })
        assertTrue(host.publish(local, jpeg(android.graphics.Color.BLUE), false) { true })
        assertEquals(2, imports)
        assertEquals(listOf(-1), updates)
        assertEquals(-1, current)
    }

    private fun jpeg(index: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(index)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    @Test fun importedSlotsAlternateWithoutOverwritingExternalOrCurrent() = runBlocking {
        val a = jpeg(android.graphics.Color.RED)
        val b = jpeg(android.graphics.Color.BLUE)
        val c = jpeg(android.graphics.Color.GREEN)
        assertTrue(host.publish(api, a, false) { true })
        assertTrue(host.publish(api, b, false) { true })
        assertTrue(host.publish(api, c, false) { true })
        assertEquals(-1, current)
        assertTrue(host.publish(api, b, false) { true })
        assertEquals(2, imports)
        assertEquals(listOf(-1), updates)
        assertEquals(-2, current)
        assertEquals("other", entries.getValue(42).getString("author"))
        assertEquals(4, switches)
    }

    @Test fun switchReceiptAloneDoesNotConfirmSelection() = runBlocking {
        applySwitch = false
        assertFalse(host.publish(api, jpeg(android.graphics.Color.WHITE), true) { true })
        assertEquals(42, current)
    }

    @Test fun staleTicketAfterImportNeverDispatchesSwitch() = runBlocking {
        assertFalse(host.publish(api, jpeg(android.graphics.Color.WHITE), false) { imports == 0 })
        assertEquals(1, imports)
        assertEquals(0, switches)
    }

    @Test fun delayedCatalogCannotCauseAnImportLoop() = runBlocking {
        visible = false
        val bytes = jpeg(android.graphics.Color.BLUE)
        repeat(2) {
            assertTrue(runCatching { host.publish(api, bytes, false) { true } }.exceptionOrNull() is RearProblem)
        }
        assertEquals(1, imports)
        visible = true
        assertTrue(host.publish(api, bytes, false) { true })
        assertEquals(1, imports)
    }

    @Test fun bakedTitleKeepsReareyeCatalogContractAndDoesNotCollideWithUnbaked() = runBlocking {
        val bytes = jpeg(android.graphics.Color.BLUE)
        val marker = RearGestureMarker(
            packageName = "personal.wallpaper.os3.debug",
            token = "0123456789abcdef0123456789abcdef",
            enabled = true,
        )
        assertTrue(host.publish(api, bytes, fit = false, gesture = marker, baked = false) { true })
        assertTrue(host.publish(api, bytes, fit = false, gesture = marker, baked = true) { true })
        val owned = entries.values.filter { it.getString("author")?.startsWith("OS3-") == true }
        val names = owned.mapNotNull { it.getString("name") }
        assertEquals(2, names.size)
        assertEquals(2, names.toSet().size)
        names.forEach { name ->
            assertTrue(name, Regex("^背屏 · [0-9a-f]{24}[cf]$").matches(name))
        }
    }
    private val videoPlan = RearVideoPlan(
        RearVideoInfo(width = 1920, height = 1080, rotation = 0, durationMs = 5000, sizeBytes = 1_000_000),
    )

    private fun videoHost(
        write: suspend (Context, Uri, RearVideoPlan, Boolean, Boolean, ImageTransform?, java.io.File) -> Unit = { _, _, _, _, _, _, file ->
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
        },
    ) = RearHost(app, planVideo = { _, _ -> videoPlan }, writeVideo = write)

    @Test fun videoSlotsReuseTwoOwnedEntriesAndFitAndUriParticipateInIdentity() = runBlocking {
        val videoHost = videoHost()
        val firstUri = Uri.parse("content://rear/video/1")
        val secondUri = Uri.parse("content://rear/video/2")
        assertTrue(videoHost.publishVideo(api, firstUri, videoPlan, false) { true })
        assertTrue(videoHost.publishVideo(api, firstUri, videoPlan, false) { true })
        assertEquals(1, imports)
        assertTrue(videoHost.publishVideo(api, firstUri, videoPlan, true) { true })
        assertEquals(2, imports)
        assertTrue(videoHost.publishVideo(api, firstUri, videoPlan, false) { true })
        assertEquals(2, imports)
        assertTrue(videoHost.publishVideo(api, secondUri, videoPlan, false) { true })
        assertEquals(2, imports)
        assertEquals(listOf(-2), updates)
        assertEquals(-2, current)
        assertEquals("other", entries.getValue(42).getString("author"))
    }

    @Test fun failedVideoBuildDoesNotImportOrSwitch() = runBlocking {
        val videoHost = videoHost { _, _, _, _, _, _, _ -> throw RearProblem("编码失败") }
        val error = runCatching {
            videoHost.publishVideo(api, Uri.parse("content://rear/video/broken"), videoPlan, false) { true }
        }.exceptionOrNull()
        assertTrue(error is RearProblem)
        assertEquals(0, imports)
        assertEquals(0, switches)
        assertEquals(42, current)
        assertTrue(entries.keys.containsAll(setOf(42)))
        assertEquals(1, entries.size)
    }
    @Test fun videoTransformIsForwardedAndParticipatesInHostCacheIdentity() = runBlocking {
        val transforms = mutableListOf<ImageTransform?>()
        val videoHost = videoHost { _, _, _, _, _, transform, file ->
            transforms += transform
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val uri = Uri.parse("content://rear/video/transform")
        val transform = ImageTransform(
            userScale = 1.2f,
            offsetX = 0.15f,
            offsetY = -0.2f,
            rotationDegrees = 25f,
            mirrorHorizontal = true,
        )
        assertTrue(videoHost.publishVideo(api, uri, videoPlan, false, transform = transform) { true })
        assertEquals(1, imports)
        assertEquals(transform.sanitized(), transforms.single())
        assertTrue(videoHost.publishVideo(api, uri, videoPlan, false, transform = transform) { true })
        assertEquals(1, imports)
        assertTrue(
            videoHost.publishVideo(api, uri, videoPlan, false, transform = transform.copy(rotationDegrees = 40f)) { true },
        )
        assertEquals(2, imports)
        assertEquals(2, transforms.size)
    }

    @Test fun videoLoopModeParticipatesInHostCacheIdentity() = runBlocking {
        val videoHost = videoHost()
        val uri = Uri.parse("content://rear/video/loop-mode")
        assertTrue(videoHost.publishVideo(api, uri, videoPlan, false, loop = false) { true })
        assertEquals(1, imports)
        assertTrue(videoHost.publishVideo(api, uri, videoPlan, false, loop = false) { true })
        assertEquals(1, imports)
        assertTrue(videoHost.publishVideo(api, uri, videoPlan, false, loop = true) { true })
        assertEquals(2, imports)
    }

}
