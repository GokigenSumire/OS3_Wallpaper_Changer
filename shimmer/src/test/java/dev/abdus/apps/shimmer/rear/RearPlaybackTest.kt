package dev.abdus.apps.shimmer.rear

import dev.abdus.apps.shimmer.p10.ProductionRoutePolicy
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p2.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class RearPlaybackTest {
    private val items = listOf("b", "c", "a").map { PlaybackItem(it, "$it.jpg", sourceId = "gallery") }

    @Test fun firstApplicationAndNextFollowMainOrder() {
        val first = rearChoice(null, items, RearAction.APPLY)!!
        assertEquals("a", first.id)
        val second = rearChoice(first.snapshot, items, RearAction.NEXT)!!
        assertEquals("b", second.id)
        assertEquals("a", rearChoice(second.snapshot, items, RearAction.PREVIOUS)?.id)
        assertEquals("c", rearChoice(first.snapshot, items, RearAction.PREVIOUS)?.id)
    }

    @Test fun explicitSelectionCanBeReappliedWithoutDuplicatingHistory() {
        val first = rearChoice(null, items, RearAction.SELECT, "b")!!
        val again = rearChoice(first.snapshot, items, RearAction.SELECT, "b")!!
        assertEquals(first.snapshot.historyIds, again.snapshot.historyIds)
        assertEquals("b", again.id)
        assertNull(rearChoice(again.snapshot, items, RearAction.SELECT, "removed"))
        assertNull(rearChoice(again.snapshot, emptyList(), RearAction.NEXT))
    }

    @Test fun manualOrderSurvivesAdvancingAndWraps() {
        val before = PlaybackSnapshot(order = PlaybackOrder.MANUAL, queueIds = listOf("c","b","a"))
        val first = rearChoice(before, items, RearAction.NEXT)!!
        val second = rearChoice(first.snapshot, items, RearAction.NEXT)!!
        val third = rearChoice(second.snapshot, items, RearAction.NEXT)!!
        assertEquals(listOf("c","b","a","c"), listOf(first.id,second.id,third.id,rearChoice(third.snapshot, items, RearAction.NEXT)?.id))
        assertEquals(before.queueIds, third.snapshot.queueIds)
        assertTrue(before.historyIds.isEmpty())
    }

    @Test fun staleAutomaticCannotWinOverManualAndStopOnlyInvalidatesTimer() {
        val requests = RearRequests()
        val automatic = requests.issue(true)
        val selected = requests.issue(false)
        requests.stop()
        assertFalse(requests.valid(automatic))
        assertTrue(requests.valid(selected))
        val next = requests.issue(true)
        requests.stop()
        assertFalse(requests.valid(next))
    }

    @Test fun noWallpaperManagerFlagOrPreviewMayRouteToRear() {
        listOf(null, 0, 1, 2, 3, 4).forEach { flags ->
            listOf(true, false).forEach { preview ->
                assertFalse(ProductionRoutePolicy.allowed(WallpaperTarget.REAR, flags, preview, legacyHome = true))
            }
        }
    }

    @Test fun packageHasOnlyPhotoAndTwoWellFormedXmlFilesWithMatchingFit() {
        for (fit in listOf(true, false)) {
            val bytes = ByteArrayOutputStream()
            val jpeg = byteArrayOf(1,2,3)
            RearPackage.write(bytes, jpeg, 800, 600, fit)
            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                }
            }
            assertEquals(setOf("photo.jpg","manifest.xml","var_config.xml"), entries.keys)
            assertArrayEquals(jpeg, entries["photo.jpg"])
            val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            val manifest = parser.parse(entries.getValue("manifest.xml").inputStream())
            assertEquals("Screen", manifest.documentElement.nodeName)
            val xml = entries.getValue("manifest.xml").decodeToString()
            assertTrue(xml.contains(if (fit) "min(1080/800" else "max(1080/800"))
            val preview = parser.parse(entries.getValue("var_config.xml").inputStream())
            assertEquals("photo.jpg", preview.getElementsByTagName("item").item(0).textContent)
        }
    }

    @Test fun ownerErrorsOfferSpecificRecovery() {
        assertTrue(rearImportHint("OWNER_OFFLINE").contains("打开一次主题壁纸"))
        assertTrue(rearImportHint("fchown failed: EPERM").contains("写入受限"))
        assertTrue(rearImportHint("OWNER_STALE").contains("已变化"))
        assertTrue(rearImportHint("OWNER_INVALID").contains("校验失败"))
        assertTrue(rearImportHint("ENOSPC").contains("存储空间不足"))
    }

    @Test fun gestureKeepAliveRunsForRotationOrEnabledGestureWithCurrentMedia() {
        assertTrue(rearKeepAliveNeeded(rotating = true, gesturesEnabled = false, hasCurrent = false))
        assertTrue(rearKeepAliveNeeded(rotating = false, gesturesEnabled = true, hasCurrent = true))
        assertFalse(rearKeepAliveNeeded(rotating = false, gesturesEnabled = false, hasCurrent = true))
        assertFalse(rearKeepAliveNeeded(rotating = false, gesturesEnabled = true, hasCurrent = false))
    }

    @Test fun rearRotationRestoresMasterSwitchState() {
        assertTrue(restoredRearRotation(pauseAll = false))
        assertFalse(restoredRearRotation(pauseAll = true))
    }
    @Test fun unknownHostErrorDoesNotExposePathsOrBlameStorage() {
        assertEquals(rearImportHint(null), rearImportHint("content://private/image"))
        assertFalse(rearImportHint(null).contains("空间"))
        assertFalse(rearImportHint("EACCES /secret").contains("secret"))
    }
    @Test fun carouselPolicyDistinguishesNormalAodBlockedAndUnknownStates() {
        val normal = rearCarouselDecision(RearDisplayState.NORMAL_ON, true, true, false)
        assertTrue(normal.allowed)
        assertEquals("允许", normal.reason)

        val aodPaused = rearCarouselDecision(RearDisplayState.AOD, false, true, true)
        assertFalse(aodPaused.allowed)
        assertTrue(aodPaused.reason.contains("AOD"))
        assertTrue(rearCarouselDecision(RearDisplayState.AOD, false, false, false).allowed)

        val blockedAod = rearCarouselDecision(RearDisplayState.NORMAL_ON, false, true, true)
        assertTrue(blockedAod.allowed)
        val mainOffPaused = rearCarouselDecision(RearDisplayState.NORMAL_ON, false, false, false)
        assertFalse(mainOffPaused.allowed)
        assertTrue(mainOffPaused.reason.contains("主屏"))

        listOf(RearDisplayState.SCREEN_OFF, RearDisplayState.UNKNOWN).forEach { state ->
            assertFalse(rearCarouselDecision(state, true, false, true).allowed)
        }
    }

    @Test fun carouselAllowedPurePolicyMatchesDecisionTable() {
        assertEquals(true, rearCarouselAllowed(RearDisplayState.NORMAL_ON, true, true, false))
        assertEquals(false, rearCarouselAllowed(RearDisplayState.AOD, false, true, true))
        assertEquals(true, rearCarouselAllowed(RearDisplayState.AOD, false, false, false))
        assertEquals(true, rearCarouselAllowed(RearDisplayState.NORMAL_ON, false, true, true))
        assertEquals(false, rearCarouselAllowed(RearDisplayState.UNKNOWN, true, false, true))
    }

    @Test fun displayStateMappingAndScheduleOutcomeAreStable() {
        assertEquals(RearDisplayState.NORMAL_ON, rearDisplayStateOf(android.view.Display.STATE_ON))
        assertEquals(RearDisplayState.AOD, rearDisplayStateOf(android.view.Display.STATE_DOZE))
        assertEquals(RearDisplayState.AOD, rearDisplayStateOf(android.view.Display.STATE_DOZE_SUSPEND))
        assertEquals(RearDisplayState.SCREEN_OFF, rearDisplayStateOf(android.view.Display.STATE_OFF))
        assertEquals(RearDisplayState.UNKNOWN, rearDisplayStateOf(9999))
        assertEquals(dev.abdus.apps.shimmer.p4.SwitchOutcome.COMMITTED,
            rearScheduleOutcome(RearRequestResult(true, false, "ok", 4)))
        assertEquals(dev.abdus.apps.shimmer.p4.SwitchOutcome.SUPERSEDED,
            rearScheduleOutcome(RearRequestResult(false, true, "superseded")))
        assertEquals(dev.abdus.apps.shimmer.p4.SwitchOutcome.RULE_KEEP,
            rearScheduleOutcome(RearRequestResult(false, false, "keep", outcome = dev.abdus.apps.shimmer.p4.SwitchOutcome.RULE_KEEP)))
    }

}
