package com.slowsole.app.domain.bluetooth

import com.slowsole.app.audio.AlertSoundCatalog
import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.service.GpsPowerMode
import com.slowsole.app.domain.service.GpsPowerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothAndPowerPolicyTest {

    @Test
    fun bluetoothMatcher_matchesByAddressOrFriendlyName() {
        val saved = listOf(
            CarBluetoothDevice(name = "VW Golf Infotainment", address = "AA:BB:CC:11:22:33"),
            CarBluetoothDevice(name = "BMW 320d", address = "DD:EE:FF:44:55:66")
        )

        assertTrue(BluetoothDeviceMatcher.isMatchingCar("Other Alias", "aa:bb:cc:11:22:33", saved))
        assertTrue(BluetoothDeviceMatcher.isMatchingCar("  vw golf   infotainment ", "02:00:00:00:00:00", saved))
        assertFalse(BluetoothDeviceMatcher.isMatchingCar("Sony WH-1000XM5", "11:22:33:44:55:66", saved))
    }

    @Test
    fun gpsPowerPolicy_throttlesWhenStationaryAndWakesImmediatelyOnMotion() {
        val policy = GpsPowerPolicy(stationaryDelayMs = 15_000L)
        assertEquals(GpsPowerMode.DRIVING, policy.mode())

        // Driving at 50 km/h -> remains DRIVING
        assertNull(policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 50f, timestampMs = 1_000L)))
        assertEquals(GpsPowerMode.DRIVING, policy.mode())

        // Stopped at traffic light -> starts timer at t=5s
        assertNull(policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 0.5f, timestampMs = 5_000L)))
        assertNull(policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 1.0f, timestampMs = 19_000L)))

        // At t=20s (>= 15s stationary) -> switches to STATIONARY power-saving mode!
        assertEquals(
            GpsPowerMode.STATIONARY,
            policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 0f, timestampMs = 20_000L))
        )
        assertEquals(GpsPowerMode.STATIONARY, policy.mode())

        // Starts moving again -> immediately resumes DRIVING!
        assertEquals(
            GpsPowerMode.DRIVING,
            policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 8f, timestampMs = 22_000L))
        )
        assertEquals(GpsPowerMode.DRIVING, policy.mode())

        // Also wakes on >= 12 m displacement even if speed sensor lags
        assertNull(policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 0f, timestampMs = 30_000L)))
        assertEquals(
            GpsPowerMode.STATIONARY,
            policy.onLocationUpdate(GeoPoint(48.1351, 11.5820, speedKmh = 0f, timestampMs = 46_000L))
        )
        val (movedLat, movedLon) = GeoMath.projectPoint(48.1351, 11.5820, 0.0, 20.0)
        assertEquals(
            GpsPowerMode.DRIVING,
            policy.onLocationUpdate(GeoPoint(movedLat, movedLon, speedKmh = 0f, timestampMs = 48_000L))
        )
    }

    @Test
    fun alertSoundCatalog_providesAtLeast10DistinctOptionsAndValidPcm() {
        assertTrue("Expected >= 10 distinct warning sounds", AlertSoundCatalog.options.size >= 10)
        assertEquals(12, AlertSoundCatalog.options.size)
        val uniqueIds = AlertSoundCatalog.options.map { it.id }.toSet()
        assertEquals(12, uniqueIds.size)

        val pcmSignatures = AlertSoundCatalog.options
            .filterNot { it.isTts }
            .map { opt ->
                val pcm = AlertSoundCatalog.synthesizePcm(opt.id)
                assertTrue("PCM for ${opt.id} should be non-empty", pcm.size > 500)
                // Verify non-silent waveform
                assertTrue("PCM for ${opt.id} should have audible amplitude", pcm.maxOf { kotlin.math.abs(it.toInt()) } > 1000)
                pcm.size to pcm[pcm.size / 3].toInt()
            }
            .toSet()

        assertTrue("Synthesized sounds should be acoustically distinct", pcmSignatures.size >= 8)
    }
}
