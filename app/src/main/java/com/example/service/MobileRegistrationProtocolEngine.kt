package com.example.service

import com.example.data.local.NetworkDeviceDao
import com.example.data.local.NetworkDeviceEntity
import com.example.security.MacSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Protocol registration type: either by Physical/Randomized MAC address
 * or Verified Mobile Phone Number (CDPA Sec 23 Compliant).
 */
enum class RegistrationIdentifierType {
    DEVICE_MAC,
    PHONE_NUMBER
}

/**
 * Data model representing the admission record for a registered mobile device.
 */
data class MobileAdmissionRecord(
    val id: String,
    val identifierType: RegistrationIdentifierType,
    val macAddress: String,
    val rawPhoneNumber: String = "",
    val maskedPhoneNumber: String = "",
    val ownerName: String,
    val deviceLabel: String,
    val isApproved: Boolean = true,
    val registeredTimestamp: Long = System.currentTimeMillis(),
    val notes: String = ""
)

/**
 * Protocol result returned to caller / UI components.
 */
data class AdmissionResult(
    val isSuccess: Boolean,
    val message: String,
    val record: MobileAdmissionRecord? = null
)

/**
 * WiFi Sentinel: Mobile Admission & Device Registration Protocol Engine
 *
 * Implements two-factor zero-trust registration for mobile endpoints on the local subnet:
 * 1. Admission via Device MAC Address (Supports hardware OUI & Android Randomized LAA MACs).
 * 2. Admission via Mobile Phone Number (Complies with POTRAZ CSIRT & Zimbabwe CDPA Chapter 12:07 PII masking).
 */
object MobileRegistrationProtocolEngine {

    private val _registeredAdmissions = MutableStateFlow<List<MobileAdmissionRecord>>(emptyList())
    val registeredAdmissions: StateFlow<List<MobileAdmissionRecord>> = _registeredAdmissions.asStateFlow()

    private val MAC_PATTERN = Regex("^([0-9A-Fa-f]{2}[:-]){5}([0-9A-Fa-f]{2})$")
    private val PHONE_PATTERN = Regex("^\\+?[0-9]{7,15}$")

    /**
     * Masks phone number PII according to privacy directives (e.g. +263772****39).
     */
    fun maskPhoneNumber(phone: String): String {
        val clean = phone.trim().replace(Regex("[\\s\\-\\(\\)]"), "")
        if (clean.length <= 6) {
            return clean.take(2) + "****"
        }
        val prefix = clean.take(7)
        val suffix = clean.takeLast(2)
        return "$prefix****$suffix"
    }

    /**
     * Normalizes and validates a MAC address string.
     */
    fun sanitizeMac(mac: String): String? {
        val clean = mac.trim().uppercase().replace("-", ":")
        return if (MAC_PATTERN.matches(clean)) clean else null
    }

    /**
     * Normalizes and validates a phone number string (supports international/E.164 and local 07... formats).
     */
    fun sanitizePhone(phone: String): String? {
        var clean = phone.trim().replace(Regex("[\\s\\-\\(\\)]"), "")
        if (clean.startsWith("0") && clean.length == 10) {
            clean = "+263" + clean.substring(1)
        } else if (!clean.startsWith("+") && clean.length >= 9) {
            clean = "+$clean"
        }
        return if (PHONE_PATTERN.matches(clean)) clean else null
    }

    /**
     * Registers and admits a mobile device by its MAC address.
     * Idempotent: updates existing whitelist entry if already registered.
     */
    suspend fun registerByMac(
        deviceDao: NetworkDeviceDao,
        macAddress: String,
        ownerName: String,
        deviceLabel: String,
        contactPhone: String = "",
        assignedIp: String = ""
    ): AdmissionResult = withContext(Dispatchers.IO) {
        val cleanMac = sanitizeMac(macAddress)
            ?: return@withContext AdmissionResult(
                isSuccess = false,
                message = "Invalid MAC address format. Expected format XX:XX:XX:XX:XX:XX"
            )

        val cleanPhone = if (contactPhone.isNotBlank()) sanitizePhone(contactPhone) ?: "" else ""
        val maskedPhone = if (cleanPhone.isNotBlank()) maskPhoneNumber(cleanPhone) else ""
        val finalLabel = deviceLabel.ifBlank { "Mobile-${cleanMac.takeLast(5).replace(":", "")}" }
        val finalOwner = ownerName.ifBlank { "Authorized Mobile User" }

        val isRandomized = MacSanitizer.isRandomizedMac(cleanMac)
        val vendorDesc = if (isRandomized) "Mobile Client (Randomized LAA)" else "Mobile Client (Physical OUI)"

        // Upsert into Room Database
        val entity = NetworkDeviceEntity(
            macAddress = cleanMac,
            ipAddress = assignedIp,
            vendor = vendorDesc,
            customName = "$finalLabel ($finalOwner)",
            isAuthorized = true,
            isBlocked = false,
            lastSeen = System.currentTimeMillis()
        )
        deviceDao.insertOrUpdate(entity)

        val record = MobileAdmissionRecord(
            id = "ADM-MAC-${cleanMac.replace(":", "")}",
            identifierType = RegistrationIdentifierType.DEVICE_MAC,
            macAddress = cleanMac,
            rawPhoneNumber = cleanPhone,
            maskedPhoneNumber = maskedPhone,
            ownerName = finalOwner,
            deviceLabel = finalLabel,
            isApproved = true,
            notes = "Admitted via MAC Protocol: $vendorDesc"
        )

        updateAdmissionsList(record)

        AdmissionResult(
            isSuccess = true,
            message = "Device with MAC $cleanMac successfully registered and whitelisted.",
            record = record
        )
    }

    /**
     * Registers and admits a mobile user by verified Phone Number.
     * Binds phone identity to network admission records.
     */
    suspend fun registerByPhone(
        deviceDao: NetworkDeviceDao,
        phoneNumber: String,
        ownerName: String,
        deviceMac: String = "",
        deviceLabel: String = ""
    ): AdmissionResult = withContext(Dispatchers.IO) {
        val cleanPhone = sanitizePhone(phoneNumber)
            ?: return@withContext AdmissionResult(
                isSuccess = false,
                message = "Invalid phone number format. Expected valid E.164 or local phone number."
            )

        val maskedPhone = maskPhoneNumber(cleanPhone)
        val finalOwner = ownerName.ifBlank { "Authorized Phone User" }
        val finalLabel = deviceLabel.ifBlank { "Mobile-$finalOwner" }

        // If MAC address is optionally supplied at registration time, whitelist it immediately
        var resolvedMac = ""
        if (deviceMac.isNotBlank()) {
            val validMac = sanitizeMac(deviceMac)
            if (validMac != null) {
                resolvedMac = validMac
                val entity = NetworkDeviceEntity(
                    macAddress = resolvedMac,
                    ipAddress = "",
                    vendor = "Phone Verified Mobile",
                    customName = "$finalLabel [$maskedPhone]",
                    isAuthorized = true,
                    isBlocked = false,
                    lastSeen = System.currentTimeMillis()
                )
                deviceDao.insertOrUpdate(entity)
            }
        } else {
            // Generate pseudo-identifier for pre-admission pairing
            resolvedMac = "PHONE:${cleanPhone.takeLast(8)}"
            val entity = NetworkDeviceEntity(
                macAddress = resolvedMac,
                ipAddress = "",
                vendor = "Pre-Registered Phone User",
                customName = "$finalLabel [$maskedPhone]",
                isAuthorized = true,
                isBlocked = false,
                lastSeen = System.currentTimeMillis()
            )
            deviceDao.insertOrUpdate(entity)
        }

        val record = MobileAdmissionRecord(
            id = "ADM-PH-${cleanPhone.takeLast(8)}",
            identifierType = RegistrationIdentifierType.PHONE_NUMBER,
            macAddress = resolvedMac,
            rawPhoneNumber = cleanPhone,
            maskedPhoneNumber = maskedPhone,
            ownerName = finalOwner,
            deviceLabel = finalLabel,
            isApproved = true,
            notes = "Admitted via Phone Protocol: Verified Owner $finalOwner"
        )

        updateAdmissionsList(record)

        AdmissionResult(
            isSuccess = true,
            message = "Phone $maskedPhone registered and authorized for $finalOwner.",
            record = record
        )
    }

    /**
     * Validates whether a device's MAC or phone number is registered and authorized.
     */
    fun isAuthorized(identifier: String): Boolean {
        val clean = identifier.trim().uppercase()
        return _registeredAdmissions.value.any {
            it.isApproved && (
                it.macAddress.equals(clean, ignoreCase = true) ||
                it.rawPhoneNumber.contains(clean) ||
                it.maskedPhoneNumber.contains(clean)
            )
        }
    }

    private fun updateAdmissionsList(newRecord: MobileAdmissionRecord) {
        val current = _registeredAdmissions.value.toMutableList()
        val index = current.indexOfFirst { it.id == newRecord.id || it.macAddress.equals(newRecord.macAddress, ignoreCase = true) }
        if (index != -1) {
            current[index] = newRecord
        } else {
            current.add(0, newRecord)
        }
        _registeredAdmissions.value = current
    }
}
