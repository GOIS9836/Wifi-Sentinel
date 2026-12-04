package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity storing the locked trusted SIM/carrier baseline for each SIM slot.
 * Complies with POTRAZ CDPA [Chapter 12:07]: stores ONLY masked public carrier codes
 * and salted SHA-256 pseudonym hashes — never raw ICCID, IMSI, or MSISDN PII.
 */
@Entity(
    tableName = "trusted_sim_baselines",
    indices = [
        Index(value = ["pseudonymHash"]),
        Index(value = ["slotIndex"])
    ]
)
data class TrustedSimBaselineEntity(
    @PrimaryKey
    val slotKey: String,
    val slotIndex: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val mccMnc: String,
    val countryIso: String,
    val pseudonymHash: String,
    val isLocked: Boolean = true,
    val isRoamingExpected: Boolean = false,
    val lockedAtTimestamp: Long = System.currentTimeMillis(),
    val updatedAtTimestamp: Long = System.currentTimeMillis()
)

/**
 * Room entity recording SIM Guard security incidents, swaps, 2G IMSI-catcher downgrades,
 * baseband anomalies, and baseline lock audits.
 */
@Entity(
    tableName = "sim_guard_events",
    indices = [
        Index(value = ["anomalyType"]),
        Index(value = ["pseudonymHash"]),
        Index(value = ["timestamp"])
    ]
)
data class SimGuardEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val anomalyType: String,
    val severity: String,
    val title: String,
    val description: String,
    val pseudonymHash: String,
    val isAcknowledged: Boolean = false,
    val isMitigated: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
