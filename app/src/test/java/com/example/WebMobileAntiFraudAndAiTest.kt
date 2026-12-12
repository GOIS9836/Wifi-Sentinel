package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AntiFraudCategory
import com.example.data.model.AntiFraudPostureSummary
import com.example.data.model.AntiFraudVerdict
import com.example.data.model.AppRiskLevel
import com.example.data.model.AppSecurityScanResult
import com.example.data.model.DiscoveredDevice
import com.example.data.model.SimGuardUiState
import com.example.data.model.WifiConnectionState
import com.example.data.remote.GeminiService
import com.example.service.WebMobileAntiFraudEngine
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebMobileAntiFraudAndAiTest {

    private lateinit var context: Application
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            WebMobileAntiFraudEngine.clearAllIncidents(db.antiFraudDao())
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testGeminiPromptPotrazPiiAndMacMasking() {
        val rawPrompt = """
            Investigate subscriber +263772528739 (alt 0772528739) with ICCID 8926312345678901234
            and IMSI 648011234567890 connected from MAC AA:BB:CC:DD:EE:FF on 5GHz.
        """.trimIndent()

        val sanitized = GeminiService.sanitizePromptText(rawPrompt)

        assertFalse("Raw +263 MSISDN must not appear in outbound AI prompt", sanitized.contains("+263772528739"))
        assertFalse("Raw 077 MSISDN must not appear in outbound AI prompt", sanitized.contains("0772528739"))
        assertFalse("Raw ICCID must not appear in outbound AI prompt", sanitized.contains("8926312345678901234"))
        assertFalse("Raw IMSI must not appear in outbound AI prompt", sanitized.contains("648011234567890"))
        assertFalse("Full unmasked MAC must not appear in outbound AI prompt", sanitized.contains("AA:BB:CC:DD:EE:FF"))
        assertTrue("Masked MAC prefix/suffix should remain for OUI context", sanitized.contains("AA:BB:**:**:**:FF"))
    }

    @Test
    fun testOptimizationAndRiskDigestsTrackTelemetryAndAntiFraudShifts() {
        val baseWifi = WifiConnectionState(
            isConnected = true,
            ssid = "Pergamus-Corp",
            bssid = "10:20:30:40:50:60",
            rssi = -52,
            linkSpeedMbps = 240,
            channel = 36,
            band = "5 GHz",
            securityProtocol = "WPA3-Personal"
        )
        val devices = listOf(
            DiscoveredDevice(ip = "192.168.1.1", macAddress = "10:20:30:40:50:60", isGateway = true, isAuthorized = true)
        )

        val baseDigest = GeminiService.buildOptimizationDigest(
            telemetry = baseWifi,
            devices = devices,
            accessPoints = emptyList(),
            antiFraudSummary = AntiFraudPostureSummary(overallDefenseScore = 100, mobileFraudAppsCount = 0, webThreatsBlockedCount = 0),
            simGuardState = SimGuardUiState(activeAnomalyCount = 0)
        )

        val degradedSignalDigest = GeminiService.buildOptimizationDigest(
            telemetry = baseWifi.copy(rssi = -78),
            devices = devices,
            accessPoints = emptyList(),
            antiFraudSummary = AntiFraudPostureSummary(overallDefenseScore = 100, mobileFraudAppsCount = 0, webThreatsBlockedCount = 0),
            simGuardState = SimGuardUiState(activeAnomalyCount = 0)
        )
        assertNotEquals("Digest must invalidate when RSSI shifts signal bucket", baseDigest, degradedSignalDigest)

        val antiFraudAlertDigest = GeminiService.buildOptimizationDigest(
            telemetry = baseWifi,
            devices = devices,
            accessPoints = emptyList(),
            antiFraudSummary = AntiFraudPostureSummary(overallDefenseScore = 55, mobileFraudAppsCount = 2, webThreatsBlockedCount = 1),
            simGuardState = SimGuardUiState(activeAnomalyCount = 1)
        )
        assertNotEquals("Digest must invalidate when Anti-Fraud or SIM Guard posture shifts", baseDigest, antiFraudAlertDigest)

        val riskDigestClean = GeminiService.buildRiskDigest(
            telemetry = baseWifi,
            devicesCount = 1,
            unauthorizedCount = 0,
            quarantinedCount = 0,
            unethicalCount = 0,
            hasRogueGateway = false,
            hasArpSpoofing = false,
            isEvilTwin = false,
            hasDowngrade = false,
            antiFraudSummary = AntiFraudPostureSummary(overallDefenseScore = 100),
            simGuardState = SimGuardUiState(activeAnomalyCount = 0)
        )
        val riskDigestSimAlert = GeminiService.buildRiskDigest(
            telemetry = baseWifi,
            devicesCount = 1,
            unauthorizedCount = 0,
            quarantinedCount = 0,
            unethicalCount = 0,
            hasRogueGateway = false,
            hasArpSpoofing = false,
            isEvilTwin = false,
            hasDowngrade = false,
            antiFraudSummary = AntiFraudPostureSummary(overallDefenseScore = 40),
            simGuardState = SimGuardUiState(activeAnomalyCount = 2)
        )
        assertNotEquals("Risk digest must change when SIM Guard or Anti-Fraud defense score drops", riskDigestClean, riskDigestSimAlert)
    }

    @Test
    fun testLocalHeuristicReportHasHonestLatencyAndOfflineMetadata() {
        val service = GeminiService()
        val report = service.generateLocalHeuristicReport(
            telemetry = WifiConnectionState(ssid = "TestNet", rssi = -62, securityProtocol = "WPA2-AES"),
            devices = emptyList(),
            accessPoints = emptyList(),
            unauthorizedCount = 0,
            scanRundownMs = 18L,
            aiLatencyMs = 18L,
            errorNotice = "Network offline"
        )
        assertFalse("Heuristic fallback must not claim live Gemini status", report.isGeminiLive)
        assertEquals("local-heuristic", report.modelUsed)
        assertEquals(18L, report.aiInferenceLatencyMs)
        assertEquals("Network offline", report.errorNotice)
        assertTrue("Non-transient standard exception should not trigger fallback", !GeminiService.isTransientAiFailure(IllegalArgumentException("Bad HTTP 400")))
    }

    @Test
    fun testWebUrlAntiFraudInspectionPhishingHomographPotrazAndClean() = runBlocking {
        val dao = db.antiFraudDao()

        // 1. Leet-squatted .tk credential harvester + raw MSISDN query string
        val ecocashPhish = WebMobileAntiFraudEngine.inspectWebUrl(
            "http://ec0cash-verify.tk/otp?msisdn=+263772528739",
            dao = dao
        )
        assertEquals(AntiFraudVerdict.CRITICAL_FRAUD, ecocashPhish.verdict)
        assertTrue("Must flag brand impersonation", ecocashPhish.matchedBrands.any { it.equals("Ecocash", ignoreCase = true) })
        assertTrue("Must flag POTRAZ restricted TLD", ecocashPhish.categories.contains(AntiFraudCategory.POTRAZ_BLOCKED_TARGET))
        assertFalse("Displayed URL must scrub cleartext MSISDN per POTRAZ Ch. 12:07", ecocashPhish.sanitizedUrlDisplay.contains("+263772528739"))

        // 2. Userinfo '@' deception spoofing PayPal
        val atDeception = WebMobileAntiFraudEngine.inspectWebUrl(
            "https://paypal.com@login-bonus.xyz/pin",
            dao = dao
        )
        assertEquals(AntiFraudVerdict.CRITICAL_FRAUD, atDeception.verdict)
        assertTrue(atDeception.categories.contains(AntiFraudCategory.CREDENTIAL_HARVESTER))

        // 3. Cyrillic homograph / xn-- punycode spoofing
        val homograph = WebMobileAntiFraudEngine.inspectWebUrl(
            "https://xn--g00gle-verify-12a.com/login",
            dao = dao
        )
        assertTrue("Punycode domain should be flagged >= PHISHING_HIGH", homograph.riskScore >= 45)
        assertTrue(homograph.categories.contains(AntiFraudCategory.HOMOGRAPH_IMPERSONATION))

        // 4. Direct APK payload over HTTP
        val dropperUrl = WebMobileAntiFraudEngine.inspectWebUrl(
            "http://198.51.100.44:8080/update/wallet-patch.apk",
            dao = dao
        )
        assertEquals(AntiFraudVerdict.CRITICAL_FRAUD, dropperUrl.verdict)

        // 5. Verified official HTTPS brand domain
        val safeGoogle = WebMobileAntiFraudEngine.inspectWebUrl(
            "https://accounts.google.com/ServiceLogin",
            dao = dao
        )
        assertEquals(AntiFraudVerdict.SAFE, safeGoogle.verdict)
        assertEquals(0, safeGoogle.riskScore)
    }

    @Test
    fun testMobileFraudAuditAndSimSwapOtpCorrelationChain() = runBlocking {
        val dao = db.antiFraudDao()
        val apps = listOf(
            AppSecurityScanResult(
                packageName = "com.fake.bankoverlay",
                appName = "Quick Wallet Assistant",
                versionName = "1.2",
                isSystemApp = false,
                installerSource = "Sideloaded / APK",
                riskLevel = AppRiskLevel.CRITICAL,
                riskScore = 88,
                dangerousPermissions = listOf(
                    "android.permission.SYSTEM_ALERT_WINDOW",
                    "android.permission.BIND_ACCESSIBILITY_SERVICE"
                ),
                isTrustedSigner = false
            ),
            AppSecurityScanResult(
                packageName = "com.untrusted.otprelay",
                appName = "Flash SMS Backup",
                versionName = "2.0",
                isSystemApp = false,
                installerSource = "Unknown",
                riskLevel = AppRiskLevel.HIGH_RISK,
                riskScore = 65,
                dangerousPermissions = listOf("android.permission.RECEIVE_SMS"),
                isTrustedSigner = false
            ),
            AppSecurityScanResult(
                packageName = "com.lbe.parallel.intl",
                appName = "Dual Space Clone",
                versionName = "4.0",
                isSystemApp = false,
                installerSource = "Google Play",
                riskLevel = AppRiskLevel.HIGH_RISK,
                riskScore = 70,
                isTrustedSigner = true
            )
        )

        val anomalySimState = SimGuardUiState(
            isGuardEnabled = true,
            isHighRiskAlertActive = true,
            activeAnomalyCount = 1,
            postureStatus = "CRITICAL_BREACH"
        )

        val summary = WebMobileAntiFraudEngine.auditMobileFraudPosture(apps, anomalySimState, dao)
        assertTrue("Active SIM anomaly + OTP/financial risk must trigger SIM-swap fraud chain", summary.isSimSwapFraudChainActive)
        assertEquals("CRITICAL_FRAUD_ALERT", summary.postureStatus)
        assertEquals(3, summary.mobileFraudAppsCount)
        assertTrue("Banking trojan should be detected", summary.bankingOverlayTrojansCount >= 1)
        assertTrue("Clone container should be detected", summary.cloneAppsCount >= 1)

        // Idempotency: running the exact same audit twice produces zero drift & identical Room rows f(f(x)) = f(x)
        val firstCount = dao.getRecentIncidentsList(50).size
        val summaryRepeat = WebMobileAntiFraudEngine.auditMobileFraudPosture(apps, anomalySimState, dao)
        val secondCount = dao.getRecentIncidentsList(50).size
        assertEquals("Repeated audit must produce identical defense score (0.00% drift)", summary.overallDefenseScore, summaryRepeat.overallDefenseScore)
        assertEquals("Repeated Room upserts must remain strictly idempotent", firstCount, secondCount)
    }
}
