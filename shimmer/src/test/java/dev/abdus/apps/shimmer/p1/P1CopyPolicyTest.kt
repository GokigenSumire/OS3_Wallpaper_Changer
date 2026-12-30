package dev.abdus.apps.shimmer.p1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P1CopyPolicyTest {
    @Test fun extensionUsesMimeForOpaqueDocumentName() {
        assertEquals("mp4", P1CopyPolicy.extension("VID_42", "video/mp4"))
        assertEquals("jpg", P1CopyPolicy.extension("opaque", "image/jpeg"))
        assertEquals("mp4", P1CopyPolicy.extension("clip.bin", "video/mp4; charset=binary"))
    }

    @Test fun extensionFallsBackToDisplayNameAndRejectsPathCharacters() {
        assertEquals("mov", P1CopyPolicy.extension("clip.MOV", null))
        assertEquals("png", P1CopyPolicy.extension("photo.PNG?download=1", null))
        assertEquals("bin", P1CopyPolicy.extension("no-extension", null))
        assertEquals("bin", P1CopyPolicy.extension("../../escape", null))
        assertEquals("bin", P1CopyPolicy.extension("bad.a/b", "application/octet-stream"))
    }

    @Test fun videoClassificationUsesMimeOrKnownExtension() {
        assertTrue(P1CopyPolicy.isVideo("VID_42", "video/mp4"))
        assertTrue(P1CopyPolicy.isVideo("clip.mp4", null))
        assertTrue(P1CopyPolicy.isVideo("clip.MOV", null))
        assertFalse(P1CopyPolicy.isVideo("photo.jpg", "image/jpeg"))
        assertFalse(P1CopyPolicy.isVideo("photo.jpg", null))
    }
}
