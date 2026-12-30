package dev.abdus.apps.shimmer.rear

import dev.abdus.apps.shimmer.p3.ImageTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RearDeliveryCacheTest {
    @Test fun planCacheStoresNullResultAndSeparatesContentStamps() {
        val cache = RearPlanCache(capacity = 2)
        val first = RearContentStamp(sizeBytes = 100, modifiedSeconds = 10)
        val changed = RearContentStamp(sizeBytes = 100, modifiedSeconds = 11)
        cache.put("content://rear/a", first, plan = null)

        val hit = cache.get("content://rear/a", first)
        assertNotNull(hit)
        assertNull(hit!!.plan)
        assertNull(cache.get("content://rear/a", changed))

        val plan = RearVideoPlan(RearVideoInfo(1920, 1080, 0, 1000, 100))
        cache.put("content://rear/a", changed, plan)
        assertEquals(plan, cache.get("content://rear/a", changed)?.plan)
    }

    @Test fun renderCacheUsesLruAndEnforcesByteBudget() {
        val cache = RearRenderCache(maxEntries = 3, maxBytes = 100)
        val stamp = RearContentStamp(sizeBytes = 9, modifiedSeconds = 2)
        fun key(uri: String, scale: Float = 1f) = RearRenderKey(
            uri = uri,
            stamp = stamp,
            transform = ImageTransform(userScale = scale),
            viewWidth = 1080,
            viewHeight = 683,
            fillSampling = 1,
        )
        fun image(size: Int) = RenderedRearImage(ByteArray(size), 1080, 683)

        val a = key("content://rear/a")
        val b = key("content://rear/b")
        val c = key("content://rear/c")
        val d = key("content://rear/d")
        cache.put(a, image(60))
        cache.put(b, image(50))
        assertNull("byte budget must evict the oldest entry", cache.get(a))
        assertNotNull(cache.get(b))

        cache.put(c, image(30))
        cache.get(b)
        cache.put(d, image(30))
        assertNotNull("recently read entry survives LRU eviction", cache.get(b))
        assertNull(cache.get(c))
        assertNotNull(cache.get(d))
        assertNull("different transform must use a separate key", cache.get(key("content://rear/d", 1.1f)))
    }

    @Test fun catalogPollingStartsImmediatelyAndRemainsBounded() {
        assertEquals(0L, rearCatalogPollDelayMillis(0))
        assertEquals(25L, rearCatalogPollDelayMillis(1))
        assertEquals(25L, rearCatalogPollDelayMillis(12))
        assertEquals(100L, rearCatalogPollDelayMillis(13))
        assertEquals(100L, rearCatalogPollDelayMillis(17))
        assertEquals(200L, rearCatalogPollDelayMillis(18))
        assertEquals(200L, rearCatalogPollDelayMillis(21))
        val total = (0 until REAR_CATALOG_POLL_ATTEMPTS).sumOf { rearCatalogPollDelayMillis(it) }
        assertEquals(1600L, total)
    }
}
