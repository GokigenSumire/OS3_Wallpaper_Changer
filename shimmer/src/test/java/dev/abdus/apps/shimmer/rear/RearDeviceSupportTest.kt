package dev.abdus.apps.shimmer.rear

import org.junit.Assert.*
import org.junit.Test

class RearDeviceSupportTest {
    @Test fun recognizesBothSupportedModelsWithTheSystemHost() {
        assertTrue(RearDeviceSupport.supportsDevice("pandora", systemHost = true))
        assertTrue(RearDeviceSupport.supportsDevice("popsicle", systemHost = true))
    }

    @Test fun rejectsHostOnUnsupportedModelAndSupportedModelWithoutHost() {
        assertFalse(RearDeviceSupport.supportsDevice("generic_x86_64", systemHost = true))
        assertFalse(RearDeviceSupport.supportsDevice("pandora", systemHost = false))
    }
}
