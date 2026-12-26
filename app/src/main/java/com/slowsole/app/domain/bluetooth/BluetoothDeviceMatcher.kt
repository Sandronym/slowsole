package com.slowsole.app.domain.bluetooth

import com.slowsole.app.domain.model.CarBluetoothDevice

/**
 * Matches an incoming Bluetooth ACL device event against the user's selected car devices.
 * Primary key is MAC address (stored internally when user picks a device by friendly name),
 * with normalized Bluetooth-name fallback for head units that rotate addresses or share aliases.
 */
object BluetoothDeviceMatcher {

    fun findMatch(
        deviceName: String?,
        deviceAddress: String?,
        savedCars: List<CarBluetoothDevice>
    ): CarBluetoothDevice? {
        if (savedCars.isEmpty()) return null

        val normAddr = normalizeAddress(deviceAddress)
        if (normAddr != null) {
            savedCars.firstOrNull { normalizeAddress(it.address) == normAddr }?.let { return it }
        }

        val normName = normalizeName(deviceName)
        if (normName != null) {
            savedCars.firstOrNull { normalizeName(it.name) == normName }?.let { return it }
        }

        return null
    }

    fun isMatchingCar(
        deviceName: String?,
        deviceAddress: String?,
        savedCars: List<CarBluetoothDevice>
    ): Boolean = findMatch(deviceName, deviceAddress, savedCars) != null

    private fun normalizeAddress(address: String?): String? {
        val trimmed = address?.trim()?.uppercase()
        return if (trimmed.isNullOrEmpty() || trimmed == "02:00:00:00:00:00") null else trimmed
    }

    private fun normalizeName(name: String?): String? {
        val trimmed = name?.trim()?.lowercase()?.replace(Regex("""\s+"""), " ")
        return if (trimmed.isNullOrEmpty()) null else trimmed
    }
}
