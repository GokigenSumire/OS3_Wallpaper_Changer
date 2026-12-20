package dev.abdus.apps.shimmer.ui.gallery

import org.junit.Assert.*
import org.junit.Test

class GalleryCardOrderTest {
    @Test fun savedOrderReconcilesDeletionAdditionAndDuplicateKeys() {
        assertEquals(listOf("b", "a", "c"), GalleryCardOrder.reconcile(listOf("a", "b", "c"), listOf("removed", "b", "b", "a")))
        assertEquals(emptyList<String>(), GalleryCardOrder.reconcile(emptyList(), listOf("old")))
    }
    @Test fun staleOrDuplicateDropCannotReplaceLiveSources() {
        assertTrue(GalleryCardOrder.isPermutation(listOf("a", "b"), listOf("b", "a")))
        assertFalse(GalleryCardOrder.isPermutation(listOf("a", "b"), listOf("a", "a")))
        assertFalse(GalleryCardOrder.isPermutation(listOf("a", "b"), listOf("a")))
        assertFalse(GalleryCardOrder.isPermutation(listOf("a", "b"), listOf("a", "foreign")))
    }
    @Test fun movingUsesStableIdsInBothDirections() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), GalleryCardOrder.move(ids, "a", "c"))
        assertEquals(listOf("c", "a", "b"), GalleryCardOrder.move(ids, "c", "a"))
        assertSame(ids, GalleryCardOrder.move(ids, "missing", "a"))
    }
    @Test fun midpointPreventsAnImmediateBackAndForthSwap() {
        val slots = listOf(GalleryCardOrder.Slot("a", 0f, 80f), GalleryCardOrder.Slot("b", 90f, 170f))
        assertNull(GalleryCardOrder.over(listOf("a", "b"), "a", 129f, slots))
        assertEquals("b", GalleryCardOrder.over(listOf("a", "b"), "a", 131f, slots))
        assertNull(GalleryCardOrder.over(listOf("a", "b"), "b", 41f, slots))
        assertEquals("a", GalleryCardOrder.over(listOf("a", "b"), "b", 39f, slots))
        assertNull(GalleryCardOrder.over(listOf("a", "b"), "a", Float.NaN, slots))
    }
    @Test fun edgeScrollIsDirectionalAndTimeBounded() {
        assertEquals(0f, GalleryCardOrder.scrollDelta(300f, 600f, 64f, .016f))
        assertTrue(GalleryCardOrder.scrollDelta(10f, 600f, 64f, .016f) < 0)
        assertTrue(GalleryCardOrder.scrollDelta(590f, 600f, 64f, .016f) > 0)
        assertEquals(36f, GalleryCardOrder.scrollDelta(700f, 600f, 64f, 5f), .001f)
        assertEquals(0f, GalleryCardOrder.scrollDelta(5f, 0f, 64f, .016f))
    }
    @Test fun holdNeverTriggersBeforeTwoAndAHalfSeconds() {
        val hold = GalleryHoldGate(1000L, 10f, 10f, 8f)
        assertFalse(hold.ready(3499L));assertTrue(hold.ready(3500L));assertTrue(hold.ready(9000L))
    }
    @Test fun aNormalScrollPermanentlyCancelsThePendingHold() {
        val hold = GalleryHoldGate(0L, 10f, 10f, 8f)
        assertFalse(hold.update(10f, 19f, 1, true))
        assertFalse(hold.update(10f, 10f, 1, true));assertFalse(hold.ready(3000L))
    }
    @Test fun smallJitterRemainsEligible() {
        val hold = GalleryHoldGate(0L, 10f, 10f, 8f)
        assertTrue(hold.update(13f, 13f, 1, true));assertTrue(hold.ready(2500L))
    }
    @Test fun liftAndMultitouchCancelThePendingHold() {
        val lifted = GalleryHoldGate(0L, 0f, 0f, 8f)
        lifted.update(0f, 0f, 0, false);assertFalse(lifted.ready(3000L))
        val multi = GalleryHoldGate(0L, 0f, 0f, 8f)
        multi.update(0f, 0f, 2, true);assertFalse(multi.ready(3000L))
    }
}
