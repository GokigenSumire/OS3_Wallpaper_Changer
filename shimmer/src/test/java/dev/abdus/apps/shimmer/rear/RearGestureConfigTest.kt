package dev.abdus.apps.shimmer.rear

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RearGestureConfigTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test fun tokenIsStableHexAndMarkerCarriesTargetPackage() {
        val token = RearGestureConfig.token(app)
        assertTrue(token.matches(Regex("[0-9a-f]{32}")))
        assertEquals(token, RearGestureConfig.token(app))
        val marker = RearGestureConfig.marker(app)
        assertEquals(app.packageName, marker.packageName)
        assertEquals(token, marker.token)
        val xml = marker.xmlVars()
        assertTrue(xml.contains("os3RearGestureToken"))
        assertTrue(xml.contains(token))
        assertTrue(xml.contains(app.packageName))
        assertTrue(marker.xmlButton("1080", "#rearH").contains("interceptTouch=\"true\""))
        assertTrue(marker.xmlButton("1080", "#rearH").contains("visibility=\"#os3RearGestureEnabled\""))
    }

    @Test fun markerTracksGestureSwitch() {
        RearGestureConfig.setEnabled(app, false)
        assertFalse(RearGestureConfig.marker(app).enabled)
        assertTrue(RearGestureConfig.marker(app).xmlVars().contains("expression=\"0\""))
        RearGestureConfig.setEnabled(app, true)
        assertTrue(RearGestureConfig.marker(app).enabled)
        assertTrue(RearGestureConfig.marker(app).xmlVars().contains("expression=\"1\""))
    }

    @Test fun rearEditRequestCarriesExactRequestTokenItemAndNewTaskFlags() {
        val item = "content://rear/current"
        val request = rearEditRequest(app, item)
        assertEquals(app.packageName, request.component?.packageName)
        assertEquals(RearEditActivity::class.java.name, request.component?.className)
        assertEquals(RearGestureConfig.token(app), request.getStringExtra(RearEditActivity.EXTRA_TOKEN))
        assertEquals(item, request.getStringExtra(RearGestureConfig.EXTRA_ITEM_ID))
        assertTrue(request.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(request.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
    }

    @Test fun policyAcceptsOnlyExactActionPackageVersionTokenAndGesture() {
        val token = RearGestureConfig.token(app)
        val command = RearGesturePolicy.accept(
            action = RearGestureConfig.ACTION,
            targetPackage = app.packageName,
            expectedPackage = app.packageName,
            version = RearGestureConfig.PROTOCOL_VERSION,
            token = token,
            expectedToken = token,
            gesture = RearGestureConfig.GESTURE_NEXT,
        )
        assertEquals(RearGestureCommand.NEXT, command)
        assertNull(RearGesturePolicy.accept("other", app.packageName, app.packageName, 1, token, token, "next"))
        assertNull(RearGesturePolicy.accept(RearGestureConfig.ACTION, "other.pkg", app.packageName, 1, token, token, "next"))
        assertNull(RearGesturePolicy.accept(RearGestureConfig.ACTION, app.packageName, app.packageName, 2, token, token, "next"))
        assertNull(RearGesturePolicy.accept(RearGestureConfig.ACTION, app.packageName, app.packageName, 1, "bad", token, "next"))
        assertNull(RearGesturePolicy.accept(RearGestureConfig.ACTION, app.packageName, app.packageName, 1, token, token, "unknown"))
        assertNotNull(RearGesturePolicy.accept(RearGestureConfig.ACTION, app.packageName, app.packageName, 1, token, token, "edit"))
        assertEquals(RearGestureCommand.PREVIOUS, RearGesturePolicy.accept(RearGestureConfig.ACTION, app.packageName, app.packageName, 1, token, token, "previous"))
    }
}
