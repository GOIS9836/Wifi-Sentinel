package com.example.data.model

/**
 * UI & inference lifecycle state for Firebase AI Logic operations.
 */
sealed interface AiAgentUiState {
    data object Idle : AiAgentUiState
    data object Loading : AiAgentUiState
    data class Streaming(val partialText: String, val activeModel: String) : AiAgentUiState
    data class Success(val activeModel: String, val latencyMs: Long) : AiAgentUiState
    data class Error(val message: String, val isTransient: Boolean = false) : AiAgentUiState
}

enum class AntiFraudVerdict(val label: String) {
    SAFE("Verified Clean"),
    SUSPICIOUS("Suspicious Heuristic"),
    PHISHING_HIGH("High Fraud Risk"),
    CRITICAL_FRAUD("Critical Fraud Threat")
}

enum class AntiFraudCategory(val label: String) {
    WEB_PHISHING("Lookalike / Brand Phishing"),
    HOMOGRAPH_IMPERSONATION("IDN / Homograph Spoofing"),
    CREDENTIAL_HARVESTER("Credential & Payment Harvester"),
    POTRAZ_BLOCKED_TARGET("POTRAZ Ch. 12:07 Restricted Target"),
    MOBILE_BANKING_TROJAN("Mobile Banking Overlay / Tapjacking"),
    OTP_INTERCEPTOR("SMS 2FA / OTP Interceptor"),
    CLONE_CONTAINER_FRAUD("Modded Clone / Virtual Container"),
    SIM_SWAP_CELLULAR_FRAUD("SIM Swap + Mobile Fraud Chain"),
    INSECURE_SIDELOAD_FINANCIAL("Unverified Sideloaded Finance App")
}

data class WebUrlFraudResult(
    val normalizedUrl: String,
    val sanitizedUrlDisplay: String,
    val domain: String,
    val urlHash: String,
    val verdict: AntiFraudVerdict,
    val riskScore: Int,
    val categories: List<AntiFraudCategory> = emptyList(),
    val matchedBrands: List<String> = emptyList(),
    val indicators: List<String> = emptyList(),
    val recommendation: String,
    val aiAdvisory: String? = null,
    val inspectedAt: Long = System.currentTimeMillis()
)

data class MobileAppFraudAlert(
    val packageName: String,
    val appName: String,
    val category: AntiFraudCategory,
    val verdict: AntiFraudVerdict,
    val riskScore: Int,
    val indicators: List<String>,
    val isQuarantined: Boolean = false,
    val isSimSwapCorrelated: Boolean = false
)

data class AntiFraudActionResult(
    val success: Boolean,
    val stateChanged: Boolean,
    val message: String
)

data class AntiFraudPostureSummary(
    val overallDefenseScore: Int = 100,
    val postureStatus: String = "SHIELD_ACTIVE",
    val webUrlsInspectedCount: Int = 0,
    val webThreatsBlockedCount: Int = 0,
    val mobileFraudAppsCount: Int = 0,
    val otpHarvestersCount: Int = 0,
    val bankingOverlayTrojansCount: Int = 0,
    val cloneAppsCount: Int = 0,
    val isSimSwapFraudChainActive: Boolean = false,
    val mobileFraudAlerts: List<MobileAppFraudAlert> = emptyList(),
    val recommendations: List<String> = emptyList(),
    val lastAuditTimestamp: Long = System.currentTimeMillis()
)
