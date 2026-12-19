package com.onyxmoon.appletvremote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDiscoveryRegistryTest {
    @Test
    fun deduplicatesByStableRpHaAcrossIpChangesAndTracksPairingState() {
        val registry = AppleTvRegistry()
        registry.upsertDiscovered(
            serviceName = "Living Room",
            host = "192.168.1.50",
            port = 49153,
            txtRecords = mapOf("rpHA" to "aa11bb22cc33", "rpMd" to "AppleTV14,1"),
        )
        registry.upsertDiscovered(
            serviceName = "Bedroom",
            host = "192.168.1.51",
            port = 49153,
            txtRecords = mapOf("rpHA" to "dd44ee55ff66", "rpMd" to "AppleTV11,1"),
        )
        assertEquals(2, registry.devices().size)

        // Same Apple TV re-announced on new DHCP IP or rotated MAC -> updates in place, no duplicate!
        registry.upsertDiscovered(
            serviceName = "Living Room",
            host = "192.168.1.88",
            port = 49154,
            txtRecords = mapOf("rpHA" to "aa11bb22cc33", "rpMd" to "AppleTV14,1"),
        )
        val devices = registry.devices(pairedIds = setOf("aa11bb22cc33"))
        assertEquals(2, devices.size)
        val living = devices.first { it.id == "aa11bb22cc33" }
        assertEquals("192.168.1.88", living.host)
        assertEquals(49154, living.port)
        assertTrue(living.isPaired)
        assertFalse(devices.first { it.id == "dd44ee55ff66" }.isPaired)

        // Losing a service removes it from discovered list
        registry.removeByServiceName("Bedroom")
        assertEquals(1, registry.devices().size)
    }
}
