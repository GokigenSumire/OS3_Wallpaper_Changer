package dev.abdus.apps.shimmer.rear

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import dev.abdus.apps.shimmer.p2.PlaybackSnapshot
import dev.abdus.apps.shimmer.p2.PlaybackSnapshotStore
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p3.FitMode
import dev.abdus.apps.shimmer.p3.ImageTransform
import dev.abdus.apps.shimmer.p3.LiveEditBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class RearEditActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var controller: ActivityController<TestRearEditActivity>
    private lateinit var file: File
    private lateinit var itemId: String

    @Before fun setUp() {
        listOf("rear_playback", "rear_manual", "rear_wallpaper_prefs", "rear_gesture", "rear_rotation", "p3_editor_ui")
            .forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        TestRearEditActivity.lastPreview = null
        file = File(app.cacheDir, "p13-rear-edit-${System.nanoTime()}.png")
        val bitmap = Bitmap.createBitmap(200, 126, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(200, 40, 40))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        itemId = Uri.fromFile(file).toString()
        val snapshot = PlaybackSnapshot(currentId = itemId, queueIds = emptyList(), historyIds = listOf(itemId), historyCursor = 0)
        assertTrue(PlaybackSnapshotStore(app, WallpaperTarget.REAR).compareAndSaveIfAllowed(null, snapshot, admit = { true }))
    }

    @After fun tearDown() {
        if (::controller.isInitialized) {
            val activity = controller.get()
            if (!activity.isFinishing) activity.finish()
            runCatching { controller.pause().stop().destroy() }
            shadowOf(Looper.getMainLooper()).idle()
        }
        file.delete()
    }

    @Test fun validTokenOpensStaticImageAndShowsPrivatePreview() {
        open(validToken = true)
        assertFalse(controller.get().isFinishing)
        val preview = TestRearEditActivity.lastPreview!!
        assertNotNull(preview)
        assertEquals(itemId, preview.shown.single().first)
        assertEquals(ImageTransform(fitMode = FitMode.COVER, blurFill = true), preview.shown.single().second)
        assertEquals(0, preview.closed)
    }

    @Test fun invalidTokenFinishesWithoutShowingPreviewOrWriting() {
        open(validToken = false)
        assertTrue(controller.get().isFinishing)
        assertNull(TestRearEditActivity.lastPreview)
        assertNull(PlaybackSnapshotStore(app, WallpaperTarget.REAR).loadImageTransform(itemId))
    }

    @Test fun savePersistsMirrorTransformForRearOnlyAndKeepsCurrent() {
        open(validToken = true)
        click("左右镜像")
        assertFalse(TestRearEditActivity.lastPreview!!.shown.single().second.mirrorHorizontal)
        assertTrue(TestRearEditActivity.lastPreview!!.previews.last().mirrorHorizontal)
        saveFromBack()
        val stored = PlaybackSnapshotStore(app, WallpaperTarget.REAR).loadImageTransform(itemId)
        assertNotNull(stored)
        assertTrue(stored!!.mirrorHorizontal)
        assertEquals(itemId, PlaybackSnapshotStore(app, WallpaperTarget.REAR).load()?.currentId)
    }

    @Test fun cancelLeavesTransformAndHostStateUntouched() {
        open(validToken = true)
        click("左右镜像")
        assertTrue(TestRearEditActivity.lastPreview!!.previews.last().mirrorHorizontal)
        activity().onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(PlaybackSnapshotStore(app, WallpaperTarget.REAR).loadImageTransform(itemId))
        assertEquals(itemId, PlaybackSnapshotStore(app, WallpaperTarget.REAR).load()?.currentId)
        runCatching { controller.pause().stop().destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(TestRearEditActivity.lastPreview!!.closed > 0)
    }

    @Test fun gestureCoordinatesMapFromPreviewRectToRearViewport() {
        open(validToken = true)
        val mapped = activity().mapPoint(100f, 63f)
        val viewport = RearViewport.current(app)
        assertEquals(viewport.renderWidth / 2f, mapped.first, 2f)
        assertEquals(viewport.renderHeight / 2f, mapped.second, 2f)
    }

    @Test fun stillImageIsEditableAndCorruptVideoFailsClosedWithExplicitMessage() {
        assertNull(rearEditProblem(app, Uri.fromFile(file)))
        val video = File(app.cacheDir, "p13-video.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val problem = rearEditProblem(app, Uri.fromFile(video))
        assertNotNull(problem)
        assertTrue(problem!!.contains("视频"))
    }

    private fun open(validToken: Boolean) {
        val token = if (validToken) RearGestureConfig.token(app) else "00000000000000000000000000000000"
        val intent = Intent(app, TestRearEditActivity::class.java)
            .putExtra(RearEditActivity.EXTRA_TOKEN, token)
            .putExtra(RearGestureConfig.EXTRA_ITEM_ID, itemId)
        controller = Robolectric.buildActivity(TestRearEditActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun activity(): TestRearEditActivity = controller.get()

    private fun views(view: View): List<View> =
        if (view is ViewGroup) listOf(view) + (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else listOf(view)

    private fun click(label: String) {
        if (label == "左右镜像" || label == "上下镜像" || label.contains("转 90")) {
            if (views(activity().window.decorView).first { it.tag == "p3-editor-tools" }.visibility != View.VISIBLE) click("展开工具")
            click("旋转镜像")
        }
        val button = views(activity().window.decorView).filterIsInstance<Button>().first { it.text.toString() == label }
        assertTrue(button.performClick())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun saveFromBack() {
        activity().onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    class TestRearEditActivity : RearEditActivity() {
        override fun createRearPreview(): RearEditorPreviewSurface {
            val preview = FakePreview(this)
            lastPreview = preview
            return preview
        }

        fun mapPoint(x: Float, y: Float): Pair<Float, Float> {
            val out = FloatArray(2)
            mapEditorGesturePoint(x, y, out)
            return out[0] to out[1]
        }

        companion object {
            var lastPreview: FakePreview? = null
        }
    }

    class FakePreview(context: Context) : ViewGroup(context), RearEditorPreviewSurface {
        override val view: View get() = this
        val shown = mutableListOf<Pair<String, ImageTransform>>()
        val previews = mutableListOf<ImageTransform>()
        var resumed = 0
        var paused = 0
        var closed = 0
        override fun show(nextImage: LiveEditBridge.EditImage, nextUri: Uri, transform: ImageTransform) {
            shown += nextImage.imageId to transform
        }
        override fun preview(transform: ImageTransform, inputUptimeMillis: Long) { previews += transform }
        override fun resumePreview() { resumed++ }
        override fun pausePreview() { paused++ }
        override fun closePreview() { closed++ }
        override fun viewportRect(out: Rect): Boolean { out.set(0, 0, 200, 126); return true }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = Unit
    }
}
