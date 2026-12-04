package com.example.data.model

/**
 * Hardware/telephony state of an observed SIM slot.
 */
enum class SimSlotState(val label: String) {
    READY("SIM Ready"),
    ABSENT("No SIM / Removed"),
    PIN_REQUIRED("PIN Locked"),
    PUK_REQUIRED("PUK Locked"),
    NETWORK_LOCKED("Carrier Locked"),
    NOT_READY("Initializing"),
    TAMPER_DETECTED("Anomaly Detected"),
    UNKNOWN("Unavailable")
}

/**
 * Classification of SIM, eSIM, Carrier, and Baseband anomalies monitored by SIM Guard.
 */
enum class SimGuardAnomalyType(val label: String) {
    SIM_SWAP_HASH_MISMATCH("SIM Swap / Fingerprint Mismatch"),
    SIM_REMOVED_UNEXPECTED("Unexpected SIM Removal"),
    ROGUE_CARRIER_SHIFT("Rogue Carrier / MCC-MNC Shift"),
    IMSI_CATCHER_2G_DOWNGRADE("IMSI-Catcher 2G Downgrade"),
    UNAUTHORIZED_MULTI_SIM("Unauthorized eSIM / Multi-SIM Slot"),
    UNTRUSTED_ROAMING_HIJACK("Unexpected Roaming Hijack"),
    BASEBAND_ENCLAVE_ANOMALY("Baseband / Telephony Enclave Anomaly"),
    TELEPHONY_HARVESTER_APP("Telephony Harvester App")
}

/**
 * Privacy-minimized telemetry snapshot for a single SIM / eSIM subscription slot.
 * Strictly obeys POTRAZ CDPA [Chapter 12:07] — stores NO cleartext ICCID, IMSI, or MSISDN;
 * only deterministic salted SHA-256 pseudonym hashes and public carrier metadata.
 */
data class SimSlotTelemetry(
    val slotIndex: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val mccMnc: String,
    val countryIso: String,
    val simState: SimSlotState,
    val radioGeneration: String,
    val networkTypeCode: Int,
    val isRoaming: Boolean,
    val isEmbeddedEsim: Boolean,
    val is2gDowngradeRisk: Boolean,
    val isBaselineLocked: Boolean,
    val pseudonymHash: String,
    val displaySlotTag: String
)

/**
 * Represents a cellular baseband Linux/Android network interface (e.g. MediaTek ccmni*, Qualcomm rmnet*).
 */
data class BasebandInterfaceInfo(
    val interfaceName: String,
    val isUp: Boolean,
    val isCellularBaseband: Boolean,
    val maskedAddresses: List<String> = emptyList()
)

/**
 * Overall live state exposed by SimGuardManager to ViewModel and Compose UI.
 */
data class SimGuardUiState(
    val isGuardEnabled: Boolean = true,
    val isImsiCatcherShieldEnabled: Boolean = true,
    val isCellularLockdownActive: Boolean = false,
    val isBaselineLocked: Boolean = false,
    val lockedBaselineHash: String = "",
    val lockedCarrierLabel: String = "",
    val lockedSlotCount: Int = 0,
    val hasPhoneStatePermission: Boolean = false,
    val cellularTransportActive: Boolean = false,
    val activeCellularDownstreamKbps: Int = 0,
    val activeCellularUpstreamKbps: Int = 0,
    val simSlots: List<SimSlotTelemetry> = emptyList(),
    val basebandInterfaces: List<BasebandInterfaceInfo> = emptyList(),
    val harvesterAppPackages: List<String> = emptyList(),
    val activeAnomalyCount: Int = 0,
    val isHighRiskAlertActive: Boolean = false,
    val postureStatus: String = "PROTECTED",
    val lastAuditTimestamp: Long = 0L,
    val statusMessage: String = "SIM Guard active & POTRAZ Ch. 12:07 compliant.",
    val isSimulatedOverrideActive: Boolean = false,
    val isBackgroundListenersActive: Boolean = false,
    val deviceAuthorizedForBaseband: Boolean = false
)

/**
 * Idempotent action result returned by SimGuardManager state mutations.
 */
data class SimGuardActionResult(
    val success: Boolean,
    val stateChanged: Boolean,
    val message: String
)
