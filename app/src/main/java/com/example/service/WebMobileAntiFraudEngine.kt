package com.example.service

import android.content.Context
import com.example.data.local.AntiFraudDao
import com.example.data.local.AntiFraudIncidentEntity
import com.example.data.local.AppDatabase
import com.example.data.model.AntiFraudActionResult
import com.example.data.model.AntiFraudCategory
import com.example.data.model.AntiFraudPostureSummary
import com.example.data.model.AntiFraudVerdict
import com.example.data.model.AppSecurityScanResult
import com.example.data.model.MobileAppFraudAlert
import com.example.data.model.SimGuardUiState
import com.example.data.model.WebUrlFraudResult
import com.example.security.MacSanitizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Unified Web & Mobile Anti-Fraud Defense Engine.
 *
 * Defenses:
 * - Web Phishing & Domain Spoofing: homograph/punycode (xn-- / Cyrillic lookalikes), leet-speak &
 *   Levenshtein typosquatting against financial/telecom brands, '@' userinfo deception, IP-literal
 *   credential forms, insecure HTTP OTP/login forms, malicious APK links, and POTRAZ Ch. 12:07 blocks.
 * - Mobile Anti-Fraud: Banking overlay + accessibility trojans, untrusted SMS/OTP 2FA harvesters,
 *   modded clones/virtual containers, unverified sideloaded financial impersonators, and SIM-swap
 *   + OTP harvester correlation chains.
 * - Statutory POTRAZ CDPA [Chapter 12:07] Minimization & Idempotency f(f(x)) = f(x).
 */
object WebMobileAntiFraudEngine {

    private val PROTECTED_BRANDS: Map<String, Set<String>> = mapOf(
        "ecocash" to setOf("ecocash.co.zw", "econet.co.zw"),
        "onemoney" to setOf("netone.co.zw", "onemoney.co.zw"),
        "innbucks" to setOf("innbucks.co.zw"),
        "stewardbank" to setOf("stewardbank.co.zw"),
        "cbz" to setOf("cbz.co.zw"),
        "stanbic" to setOf("stanbicbank.co.zw", "stanbic.com"),
        "paynow" to setOf("paynow.co.zw", "topup.co.zw"),
        "mukuru" to setOf("mukuru.com"),
        "worldremit" to setOf("worldremit.com"),
        "paypal" to setOf("paypal.com"),
        "google" to setOf("google.com", "accounts.google.com", "google.co.zw"),
        "whatsapp" to setOf("whatsapp.com", "web.whatsapp.com"),
        "microsoft" to setOf("microsoft.com", "login.microsoftonline.com", "live.com"),
        "binance" to setOf("binance.com"),
        "coinbase" to setOf("coinbase.com"),
        "mpesa" to setOf("safaricom.co.ke", "mpesa.in"),
        "airtel" to setOf("airtel.com", "airtel.africa"),
        "mtn" to setOf("mtn.com", "mtn.co.za")
    )

    private val HIGH_RISK_PATH_KEYWORDS = setOf(
        "login", "signin", "verify", "otp", "pin", "wallet", "kyc",
        "reset", "recover", "suspend", "unlock", "bonus", "claim", "airdrop", "refund"
    )

    private val URL_SHORTENERS = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "rb.gy", "is.gd", "cutt.ly", "shorturl.at"
    )

    private val EXECUTABLE_PAYLOAD_EXT = setOf(".apk", ".dex", ".sh", ".bat", ".exe", ".scr", ".msi")

    private val FINANCIAL_APP_KEYWORDS = setOf(
        "ecocash", "onemoney", "innbucks", "paynow", "mukuru", "wallet",
        "bank", "mobile money", "pay", "crypto", "binance", "loan", "cash"
    )

    // Mixed Unicode Cyrillic/Greek confusable Latin equivalents
    private val CONFUSABLE_CODEPOINTS = setOf(
        '\u0430', '\u0435', '\u043E', '\u0440', '\u0441', '\u0445', '\u0456', '\u0443', '\u0458',
        '\u0410', '\u0412', '\u0415', '\u041A', '\u041C', '\u041D', '\u041E', '\u0420', '\u0421', '\u0422'
    )

    private val IPV4_HOST_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    private val _postureSummary = MutableStateFlow(AntiFraudPostureSummary())
    val postureSummary: StateFlow<AntiFraudPostureSummary> = _postureSummary.asStateFlow()

    private val _recentWebResults = MutableStateFlow<List<WebUrlFraudResult>>(emptyList())
    val recentWebResults: StateFlow<List<WebUrlFraudResult>> = _recentWebResults.asStateFlow()

    /**
     * Inspects a web URL or domain for phishing, homographs, lookalike impersonation,
     * credential traps, malicious payload links, and POTRAZ restricted destinations.
     */
    suspend fun inspectWebUrl(
        rawInput: String,
        dao: AntiFraudDao? = null
    ): WebUrlFraudResult {
        val trimmed = rawInput.trim()
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val sanitizedDisplay = MacSanitizer.sanitizeTelecomPii(withScheme)
        val urlHash = MacSanitizer.hashIdentifier(withScheme.lowercase())

        val parsedUri = try {
            URI(withScheme)
        } catch (_: Exception) {
            null
        }

        val rawAuthority = withScheme.substringAfter("://").substringBefore("/")
        val hasUserInfoAtDeception = rawAuthority.contains("@") || !parsedUri?.rawUserInfo.isNullOrBlank()
        val hostPart = (parsedUri?.host ?: rawAuthority.substringAfterLast("@").substringBefore(":"))
            .trim()
            .lowercase()
        val scheme = (parsedUri?.scheme ?: withScheme.substringBefore("://")).lowercase()
        val pathAndQuery = (withScheme.substringAfter(rawAuthority, "")).lowercase()
        val port = parsedUri?.port ?: -1

        var riskScore = 0
        val categories = linkedSetOf<AntiFraudCategory>()
        val matchedBrands = linkedSetOf<String>()
        val indicators = mutableListOf<String>()

        // 1. Credential-masking '@' userinfo deception (e.g. https://bank.com@evil.tk)
        if (hasUserInfoAtDeception) {
            riskScore += 50
            categories.add(AntiFraudCategory.CREDENTIAL_HARVESTER)
            indicators.add("Deceptive '@' userinfo in URL masks the true destination host ($hostPart).")
        }

        // 2. Punycode / IDN Homograph spoofing
        if (hostPart.contains("xn--") || trimmed.any { it in CONFUSABLE_CODEPOINTS }) {
            riskScore += 45
            categories.add(AntiFraudCategory.HOMOGRAPH_IMPERSONATION)
            indicators.add("Internationalized / Punycode homograph characters detected in host '$hostPart'.")
        }

        // 3. POTRAZ Ch. 12:07 Restricted TLDs / Keywords
        if (MacSanitizer.isPotrazRestrictedTarget(withScheme) || MacSanitizer.isPotrazRestrictedTarget(hostPart)) {
            riskScore += 35
            categories.add(AntiFraudCategory.POTRAZ_BLOCKED_TARGET)
            indicators.add("Destination matches POTRAZ Ch. 12:07 restricted TLD or high-abuse fraud keywords.")
        }

        // 4. Raw IPv4 host or suspicious non-standard port
        if (IPV4_HOST_REGEX.matches(hostPart)) {
            riskScore += 35
            categories.add(AntiFraudCategory.CREDENTIAL_HARVESTER)
            indicators.add("Direct raw IPv4 host ($hostPart) bypasses legitimate TLS domain verification.")
        }
        if (port > 0 && port !in setOf(80, 443)) {
            riskScore += 15
            indicators.add("Non-standard destination port :$port detected.")
        }

        // 5. Cleartext HTTP on sensitive paths
        val hasSensitivePath = HIGH_RISK_PATH_KEYWORDS.any { pathAndQuery.contains(it) }
        if (scheme == "http") {
            riskScore += if (hasSensitivePath) 35 else 15
            if (hasSensitivePath) categories.add(AntiFraudCategory.CREDENTIAL_HARVESTER)
            indicators.add("Unencrypted HTTP transport exposes session tokens, OTPs, and credentials to Wi-Fi sniffing.")
        }

        // 6. Excessive subdomain depth or URL shortener obfuscation
        val labels = hostPart.split(".").filter { it.isNotBlank() }
        if (labels.size >= 4) {
            riskScore += 15
            indicators.add("Deep subdomain chaining (${labels.size} labels) typical of phishing reverse proxies.")
        }
        if (hostPart in URL_SHORTENERS) {
            riskScore += 20
            indicators.add("Link shortener '$hostPart' conceals true landing domain until redirect.")
        }

        // 7. Executable APK / Script drop payload
        val pathOnly = pathAndQuery.substringBefore("?")
        if (EXECUTABLE_PAYLOAD_EXT.any { pathOnly.endsWith(it) }) {
            riskScore += 40
            categories.add(AntiFraudCategory.CREDENTIAL_HARVESTER)
            indicators.add("Direct executable/APK download payload detected ($pathOnly) — drive-by malware vector.")
        }

        // 8. Brand impersonation & typosquatting check
        val isOfficialAllowlistedDomain = PROTECTED_BRANDS.values.flatten().any { official ->
            hostPart == official || hostPart.endsWith(".$official")
        }
        if (!isOfficialAllowlistedDomain && hostPart.isNotBlank()) {
            val normalizedLeetHost = deobfuscateLeet(hostPart)
            for ((brand, officialDomains) in PROTECTED_BRANDS) {
                val brandMatchedExplicitly = hostPart.contains(brand) || normalizedLeetHost.contains(brand)
                val tokenNearMatch = labels.any { label ->
                    label.length >= 4 && brand.length >= 4 && levenshtein(deobfuscateLeet(label), brand) in 1..2
                }
                if ((brandMatchedExplicitly || tokenNearMatch) && hostPart !in officialDomains) {
                    matchedBrands.add(brand.replaceFirstChar { it.uppercase() })
                    riskScore += if (hasSensitivePath || scheme == "http" || hasUserInfoAtDeception) 45 else 35
                    categories.add(AntiFraudCategory.WEB_PHISHING)
                    indicators.add("Impersonates or typosquats protected brand '$brand' outside official domains (${officialDomains.joinToString()}).")
                }
            }
        } else if (isOfficialAllowlistedDomain && !hasUserInfoAtDeception && scheme == "https") {
            riskScore = 0
            indicators.add("Matches verified official HTTPS brand domain.")
        }

        val finalScore = riskScore.coerceIn(0, 100)
        val verdict = when {
            finalScore >= 75 -> AntiFraudVerdict.CRITICAL_FRAUD
            finalScore >= 45 -> AntiFraudVerdict.PHISHING_HIGH
            finalScore >= 20 -> AntiFraudVerdict.SUSPICIOUS
            else -> AntiFraudVerdict.SAFE
        }

        val recommendation = when (verdict) {
            AntiFraudVerdict.CRITICAL_FRAUD -> "BLOCK IMMEDIATELY: Do not open, sign in, or enter OTP/PIN credentials. Report phishing domain."
            AntiFraudVerdict.PHISHING_HIGH -> "HIGH RISK: Avoid entering credentials or financial details on '$hostPart'."
            AntiFraudVerdict.SUSPICIOUS -> "CAUTION: Verify domain authenticity before interacting or downloading files."
            AntiFraudVerdict.SAFE -> "URL passed static & POTRAZ phishing checks."
        }

        val result = WebUrlFraudResult(
            normalizedUrl = withScheme,
            sanitizedUrlDisplay = sanitizedDisplay,
            domain = hostPart.ifBlank { "invalid-host" },
            urlHash = urlHash,
            verdict = verdict,
            riskScore = finalScore,
            categories = categories.toList(),
            matchedBrands = matchedBrands.toList(),
            indicators = indicators.ifEmpty { listOf("No phishing or homograph anomalies found.") },
            recommendation = recommendation
        )

        // Update in-memory recent scan ledger idempotently by urlHash
        val updatedRecent = (_recentWebResults.value.filterNot { it.urlHash == urlHash } + result)
            .sortedByDescending { it.inspectedAt }
            .take(15)
        _recentWebResults.value = updatedRecent

        if (verdict != AntiFraudVerdict.SAFE && dao != null) {
            dao.upsertIncident(
                AntiFraudIncidentEntity(
                    incidentKey = "WEB:${urlHash.take(24)}",
                    surface = "WEB",
                    targetLabel = "$hostPart (${urlHash.take(8)})",
                    category = categories.firstOrNull()?.label ?: AntiFraudCategory.WEB_PHISHING.label,
                    verdict = verdict.name,
                    riskScore = finalScore,
                    indicatorsSummary = indicators.joinToString(" | ").take(280),
                    pseudonymHash = urlHash,
                    isBlocked = true,
                    isAcknowledged = false,
                    timestamp = result.inspectedAt
                )
            )
        }

        recomputePostureFromRecent(updatedRecent)
        return result
    }

    /**
     * Correlates installed Android APK risks + SIM Guard telemetry to flag Mobile Fraud chains:
     * Banking overlay trojans, SMS 2FA OTP stealers, modded clones, sideloaded finance apps,
     * and active SIM-swap + OTP interceptor chains.
     */
    suspend fun auditMobileFraudPosture(
        scannedApps: List<AppSecurityScanResult>,
        simGuardState: SimGuardUiState,
        dao: AntiFraudDao? = null
    ): AntiFraudPostureSummary {
        val alerts = mutableListOf<MobileAppFraudAlert>()
        val isSimAnomalyActive = simGuardState.isHighRiskAlertActive ||
            simGuardState.postureStatus == "CRITICAL_BREACH" ||
            simGuardState.postureStatus == "WARNING"

        scannedApps
            .filter { !it.isSystemApp && !it.isWhitelisted }
            .forEach { app ->
                val perms = app.dangerousPermissions.toSet()
                val hasOverlay = "android.permission.SYSTEM_ALERT_WINDOW" in perms
                val hasAccessibility = "android.permission.BIND_ACCESSIBILITY_SERVICE" in perms
                val hasSms = "android.permission.RECEIVE_SMS" in perms || "android.permission.READ_SMS" in perms
                val hasDropper = "android.permission.REQUEST_INSTALL_PACKAGES" in perms
                val isClone = AntivirusScannerEngine.isClonedOrVirtualContainerPackage(app.packageName)
                val isSideloaded = app.installerSource.contains("Sideloaded", ignoreCase = true) ||
                    app.installerSource.contains("Unknown", ignoreCase = true)
                val looksFinancial = FINANCIAL_APP_KEYWORDS.any { kw ->
                    app.appName.contains(kw, ignoreCase = true) || app.packageName.contains(kw, ignoreCase = true)
                }

                val indicators = mutableListOf<String>()
                var category: AntiFraudCategory? = null
                var score = app.riskScore

                if (hasOverlay && hasAccessibility) {
                    category = AntiFraudCategory.MOBILE_BANKING_TROJAN
                    score = maxOf(score, 85)
                    indicators.add("Accessibility + Screen Overlay trojan combo (Banking credential & PIN capture vector)")
                }

                if (hasSms && !app.isTrustedSigner) {
                    if (category == null) category = AntiFraudCategory.OTP_INTERCEPTOR
                    score = maxOf(score, 72)
                    indicators.add("Untrusted SMS interceptor can read/steal 2FA One-Time Passcodes (OTPs)")
                }

                if (isClone) {
                    if (category == null) category = AntiFraudCategory.CLONE_CONTAINER_FRAUD
                    score = maxOf(score, 82)
                    indicators.add("Modded clone or virtual container bypasses Android UID & financial app attestation")
                }

                if (isSideloaded && looksFinancial && !app.isTrustedSigner) {
                    if (category == null) category = AntiFraudCategory.INSECURE_SIDELOAD_FINANCIAL
                    score = maxOf(score, 76)
                    indicators.add("Unverified sideloaded financial/wallet APK (${app.installerSource})")
                }

                if (app.hasDynamicCodeLoading && (hasOverlay || hasSms || hasDropper)) {
                    score = maxOf(score, 80)
                    indicators.add("Dynamic DEX code loading combined with high-privilege fraud permissions")
                }

                var isSimChain = false
                if (isSimAnomalyActive && (hasSms || looksFinancial || isClone)) {
                    isSimChain = true
                    if (category == null) {
                        category = AntiFraudCategory.SIM_SWAP_CELLULAR_FRAUD
                    }
                    score = maxOf(score, 96)
                    indicators.add("CRITICAL CORRELATION: Active SIM Guard anomaly (${simGuardState.postureStatus}) + OTP/Financial risk")
                }

                if (category != null && indicators.isNotEmpty()) {
                    val clampedScore = score.coerceIn(0, 100)
                    val verdict = when {
                        clampedScore >= 85 -> AntiFraudVerdict.CRITICAL_FRAUD
                        clampedScore >= 60 -> AntiFraudVerdict.PHISHING_HIGH
                        else -> AntiFraudVerdict.SUSPICIOUS
                    }

                    val alert = MobileAppFraudAlert(
                        packageName = app.packageName,
                        appName = app.appName,
                        category = category!!,
                        verdict = verdict,
                        riskScore = clampedScore,
                        indicators = indicators,
                        isQuarantined = app.isQuarantined,
                        isSimSwapCorrelated = isSimChain
                    )
                    alerts.add(alert)

                    if (dao != null) {
                        val pkgHash = MacSanitizer.hashIdentifier(app.packageName)
                        dao.upsertIncident(
                            AntiFraudIncidentEntity(
                                incidentKey = "MOB:${pkgHash.take(24)}",
                                surface = "MOBILE",
                                targetLabel = "${app.appName} (${app.packageName})",
                                category = alert.category.label,
                                verdict = verdict.name,
                                riskScore = clampedScore,
                                indicatorsSummary = indicators.joinToString(" | ").take(280),
                                pseudonymHash = pkgHash,
                                isBlocked = app.isQuarantined,
                                isAcknowledged = false,
                                timestamp = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

        val sortedAlerts = alerts.sortedWith(
            compareByDescending<MobileAppFraudAlert> { it.isSimSwapCorrelated }
                .thenByDescending { it.riskScore }
        )

        val currentWebResults = _recentWebResults.value
        val webBlocked = currentWebResults.count { it.verdict != AntiFraudVerdict.SAFE }
        val activeUnquarantined = sortedAlerts.filter { !it.isQuarantined }
        val simSwapChain = sortedAlerts.any { it.isSimSwapCorrelated }

        var defenseScore = 100
        defenseScore -= (activeUnquarantined.size * 15).coerceAtMost(60)
        defenseScore -= (webBlocked * 6).coerceAtMost(24)
        if (simSwapChain) defenseScore -= 25
        val finalDefenseScore = defenseScore.coerceIn(5, 100)

        val posture = when {
            simSwapChain || activeUnquarantined.any { it.verdict == AntiFraudVerdict.CRITICAL_FRAUD } -> "CRITICAL_FRAUD_ALERT"
            activeUnquarantined.isNotEmpty() || webBlocked > 0 -> "ELEVATED_RISK"
            else -> "SHIELD_ACTIVE"
        }

        val recs = mutableListOf<String>()
        if (simSwapChain) {
            recs.add("URGENT: SIM Guard anomaly coincides with high-risk OTP/financial app — freeze mobile banking & quarantine flagged APKs.")
        }
        if (activeUnquarantined.any { it.category == AntiFraudCategory.MOBILE_BANKING_TROJAN }) {
            recs.add("Revoke Accessibility & Screen Overlay rights on flagged trojan candidates immediately.")
        }
        if (activeUnquarantined.any { it.category == AntiFraudCategory.OTP_INTERCEPTOR }) {
            recs.add("Quarantine untrusted SMS-reading apps to stop 2FA OTP hijacking.")
        }
        if (webBlocked > 0) {
            recs.add("Keep dangerous/homograph domains isolated; never enter PINs or OTPs via HTTP or '@' links.")
        }
        if (recs.isEmpty()) {
            recs.add("Zero active mobile fraud chains detected. Continue periodic APK & URL link verification.")
        }

        val summary = AntiFraudPostureSummary(
            overallDefenseScore = finalDefenseScore,
            postureStatus = posture,
            webUrlsInspectedCount = currentWebResults.size,
            webThreatsBlockedCount = webBlocked,
            mobileFraudAppsCount = sortedAlerts.size,
            otpHarvestersCount = sortedAlerts.count { it.category == AntiFraudCategory.OTP_INTERCEPTOR || it.isSimSwapCorrelated },
            bankingOverlayTrojansCount = sortedAlerts.count { it.category == AntiFraudCategory.MOBILE_BANKING_TROJAN },
            cloneAppsCount = sortedAlerts.count { it.category == AntiFraudCategory.CLONE_CONTAINER_FRAUD },
            isSimSwapFraudChainActive = simSwapChain,
            mobileFraudAlerts = sortedAlerts,
            recommendations = recs,
            lastAuditTimestamp = System.currentTimeMillis()
        )
        _postureSummary.value = summary
        return summary
    }

    suspend fun clearAllIncidents(dao: AntiFraudDao?): AntiFraudActionResult {
        val hadState = _recentWebResults.value.isNotEmpty() || _postureSummary.value.webUrlsInspectedCount > 0
        _recentWebResults.value = emptyList()
        dao?.clearAll()
        recomputePostureFromRecent(emptyList())
        return AntiFraudActionResult(
            success = true,
            stateChanged = hadState,
            message = if (hadState) "Anti-fraud incident ledger cleared." else "Anti-fraud ledger already clean."
        )
    }

    fun buildSanitizedAntiFraudJson(): String {
        val posture = _postureSummary.value
        val root = JSONObject()
        root.put("defenseScore", posture.overallDefenseScore)
        root.put("postureStatus", posture.postureStatus)
        root.put("webUrlsInspected", posture.webUrlsInspectedCount)
        root.put("webThreatsBlocked", posture.webThreatsBlockedCount)
        root.put("mobileFraudAppsCount", posture.mobileFraudAppsCount)
        root.put("otpHarvestersCount", posture.otpHarvestersCount)
        root.put("bankingOverlayTrojansCount", posture.bankingOverlayTrojansCount)
        root.put("cloneAppsCount", posture.cloneAppsCount)
        root.put("isSimSwapFraudChainActive", posture.isSimSwapFraudChainActive)
        root.put("potrazCompliance", "CHAPTER_12_07_MINIMIZED")

        val webArr = JSONArray()
        _recentWebResults.value.take(10).forEach { w ->
            webArr.put(
                JSONObject().apply {
                    put("domain", w.domain)
                    put("urlHashPrefix", w.urlHash.take(12))
                    put("verdict", w.verdict.name)
                    put("riskScore", w.riskScore)
                }
            )
        }
        root.put("recentWebChecks", webArr)
        return root.toString()
    }

    fun initFromContext(context: Context): AntiFraudDao {
        return AppDatabase.getInstance(context).antiFraudDao()
    }

    private fun recomputePostureFromRecent(webResults: List<WebUrlFraudResult>) {
        val current = _postureSummary.value
        val webBlocked = webResults.count { it.verdict != AntiFraudVerdict.SAFE }
        val activeMobile = current.mobileFraudAlerts.filter { !it.isQuarantined }.size
        var score = 100 - (activeMobile * 15).coerceAtMost(60) - (webBlocked * 6).coerceAtMost(24)
        if (current.isSimSwapFraudChainActive) score -= 25
        val clampedScore = score.coerceIn(5, 100)
        val status = when {
            current.isSimSwapFraudChainActive -> "CRITICAL_FRAUD_ALERT"
            activeMobile > 0 || webBlocked > 0 -> "ELEVATED_RISK"
            else -> "SHIELD_ACTIVE"
        }
        _postureSummary.value = current.copy(
            overallDefenseScore = clampedScore,
            postureStatus = status,
            webUrlsInspectedCount = webResults.size,
            webThreatsBlockedCount = webBlocked,
            lastAuditTimestamp = System.currentTimeMillis()
        )
    }

    private fun deobfuscateLeet(input: String): String {
        return input
            .replace('0', 'o')
            .replace('1', 'l')
            .replace('3', 'e')
            .replace('4', 'a')
            .replace('5', 's')
            .replace('7', 't')
            .replace("rn", "m")
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = i - 1
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
