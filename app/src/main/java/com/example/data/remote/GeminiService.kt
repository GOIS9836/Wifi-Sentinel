package com.example.data.remote

import android.util.Log
import com.example.data.model.AiAgentUiState
import com.example.data.model.AiOptimizationReport
import com.example.data.model.AntiFraudPostureSummary
import com.example.data.model.AntiFraudVerdict
import com.example.data.model.DiscoveredDevice
import com.example.data.model.NearbyAccessPoint
import com.example.data.model.NetworkHardeningRecommendation
import com.example.data.model.NetworkRiskAssessment
import com.example.data.model.RogueApAuditReport
import com.example.data.model.SimGuardUiState
import com.example.data.model.ThreatVectorBreakdown
import com.example.data.model.UnethicalDevice
import com.example.data.model.UnethicalThreatType
import com.example.data.model.WebUrlFraudResult
import com.example.data.model.WifiConnectionState
import com.example.security.MacSanitizer
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GeminiService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val CACHE_TTL_MS = 300_000L // 5 minutes TTL for LIVE responses only
private const val MAX_CHAT_HISTORY_MESSAGES = 16 // 8 user/model turns

private val MAC_REGEX = Regex("""(?i)\b(?:[0-9A-F]{2}[:-]){5}[0-9A-F]{2}\b""")
private val TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:429|503|504)\b""")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:400|401|403)\b""")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class GeminiService {

    private data class FailoverResult(
        val text: String,
        val modelUsed: String,
        val latencyMs: Long
    )

    private val _agentUiState = MutableStateFlow<AiAgentUiState>(AiAgentUiState.Idle)
    val agentUiState: StateFlow<AiAgentUiState> = _agentUiState.asStateFlow()

    // Live-only in-memory caches (degraded/error runs are never cached under 5m TTL)
    @Volatile private var cachedReport: AiOptimizationReport? = null
    @Volatile private var cachedTelemetryDigest: String? = null
    @Volatile private var lastReportTimestamp: Long = 0L

    @Volatile private var cachedRiskAssessment: NetworkRiskAssessment? = null
    @Volatile private var cachedRiskDigest: String? = null
    @Volatile private var lastRiskTimestamp: Long = 0L

    @Volatile private var cachedHardening: List<NetworkHardeningRecommendation>? = null
    @Volatile private var cachedHardeningDigest: String? = null
    @Volatile private var lastHardeningTimestamp: Long = 0L

    private val chatLock = Any()
    private val chatHistory = mutableListOf<Content>()

    // =========================================================================
    // STRUCTURED SCHEMAS (Schema.obj per Firebase AI Logic contract)
    // =========================================================================

    private val aiReportSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "overallHealthScore" to Schema.integer("Network health score from 0 to 100"),
                "summary" to Schema.string("One concise sentence summarizing RF signal and security threat status"),
                "optimalChannelRecommendation" to Schema.string("Specific 2.4GHz / 5GHz / 6GHz channel guidance"),
                "antennaAndPlacementTip" to Schema.string("Physical router elevation and antenna placement tip"),
                "securityAudit" to Schema.string("Summary of encryption, unauthorized hosts, Evil Twin, SIM & fraud posture"),
                "bandSteeringAdvice" to Schema.string("Guidance on 2.4GHz vs 5GHz usage given current RSSI"),
                "actionItems" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 5 prioritized actionable remediation steps"
                )
            )
        )
    }

    private val riskAssessmentSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "riskScore" to Schema.integer("Composite risk score 0 (safe) to 100 (critical breach)"),
                "riskLevel" to Schema.enumeration(listOf("SECURE", "LOW", "MODERATE", "HIGH", "CRITICAL")),
                "summary" to Schema.string("Concise sentence summarizing composite security posture"),
                "threatVectors" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "vectorName" to Schema.string(),
                            "score" to Schema.integer(),
                            "severity" to Schema.enumeration(listOf("SAFE", "WARNING", "CRITICAL")),
                            "detail" to Schema.string()
                        )
                    ),
                    description = "Breakdown of active risk vectors"
                ),
                "recommendations" to Schema.array(
                    items = Schema.string(),
                    description = "Actionable remediation directives"
                )
            )
        )
    }

    private val hardeningPlanSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "recommendations" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "targetDeviceIp" to Schema.string(),
                            "targetDeviceMac" to Schema.string(),
                            "vendor" to Schema.string(),
                            "riskLevel" to Schema.enumeration(listOf("CRITICAL", "HIGH", "MEDIUM", "LOW")),
                            "threatAssessment" to Schema.string(),
                            "firewallRules" to Schema.array(Schema.string()),
                            "routerHardeningSteps" to Schema.array(Schema.string()),
                            "vlanOrIsolationAction" to Schema.string(),
                            "zeroTrustAction" to Schema.string()
                        )
                    )
                )
            )
        )
    }

    private val phishingUrlSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "fraudAssessment" to Schema.string("Concise 2-sentence explanation of phishing / spoofing / credential trap risk"),
                "recommendedAction" to Schema.string("Clear defensive action for the user")
            )
        )
    }

    // =========================================================================
    // LAZY PAIRED MODELS (gemini-4-hydrogen LOW -> gemini-3.5-flash-lite MINIMAL)
    // =========================================================================

    private val sentinelSystemInstruction by lazy {
        content {
            text(
                """
                You are WiFi Sentinel AI, the autonomous cybersecurity & wireless RF defense engineer for Global Opifex.
                Scope: Wi-Fi RF optimization, Rogue AP / Evil Twin detection, Zero-Trust subnet ACLs, SIM Guard (SIM-swap / 2G IMSI-catcher defense), and Web & Mobile Anti-Fraud protection.
                Rules:
                - Stay strictly grounded in the sanitized telemetry provided; never invent device MACs, phone numbers, ICCIDs, or IMSIs.
                - Respect POTRAZ CDPA [Chapter 12:07] data minimization: treat masked tokens as authoritative and never ask for raw MSISDN/ICCID/IMSI.
                - Give crisp, actionable, zero-trust defensive guidance with zero fluff.
                """.trimIndent()
            )
        }
    }

    private fun jsonModelConfig(schema: Schema, level: ThinkingLevel, maxTokens: Int = 4096) =
        generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }

    private fun createPairedModels(
        schema: Schema? = null,
        maxTokens: Int = 4096
    ): Pair<GenerativeModel, GenerativeModel> {
        val ai = Firebase.ai(backend = GenerativeBackend.googleAI())
        val primaryConfig = if (schema != null) {
            jsonModelConfig(schema, ThinkingLevel.LOW, maxTokens)
        } else {
            generationConfig {
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        }
        val fallbackConfig = if (schema != null) {
            jsonModelConfig(schema, ThinkingLevel.MINIMAL, maxTokens)
        } else {
            generationConfig {
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        }

        val primary = ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = primaryConfig,
            systemInstruction = sentinelSystemInstruction
        )
        val fallback = ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = fallbackConfig,
            systemInstruction = sentinelSystemInstruction
        )
        return primary to fallback
    }

    private val reportModels by lazy { createPairedModels(aiReportSchema, maxTokens = 4096) }
    private val riskModels by lazy { createPairedModels(riskAssessmentSchema, maxTokens = 4096) }
    private val hardeningModels by lazy { createPairedModels(hardeningPlanSchema, maxTokens = 8192) }
    private val chatModels by lazy { createPairedModels(schema = null, maxTokens = 2048) }

    // Ultra-fast Flash-Lite model for lightweight interactive Web URL anti-fraud verdict explanations
    private val lightweightFraudModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = jsonModelConfig(phishingUrlSchema, ThinkingLevel.MINIMAL, maxTokens = 1024),
            systemInstruction = sentinelSystemInstruction
        )
    }

    // =========================================================================
    // FAILOVER & STREAMING EXECUTION
    // =========================================================================

    private suspend fun runStreamingWithFallback(
        models: Pair<GenerativeModel, GenerativeModel>,
        prompt: String,
        onChunk: ((String) -> Unit)? = null
    ): FailoverResult {
        _agentUiState.value = AiAgentUiState.Loading
        val startMs = System.currentTimeMillis()
        try {
            val text = withTimeout(PRIMARY_TIMEOUT_MS) {
                collectStream(models.first, prompt, PRIMARY_MODEL_NAME, onChunk)
            }
            if (text.isBlank()) throw IllegalStateException("$PRIMARY_MODEL_NAME returned an empty response")
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            _agentUiState.value = AiAgentUiState.Success(PRIMARY_MODEL_NAME, elapsed)
            return FailoverResult(text = text, modelUsed = PRIMARY_MODEL_NAME, latencyMs = elapsed)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to $FALLBACK_MODEL_NAME", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                val msg = formatTransparentError(e)
                Log.e(TAG, "Non-transient AI failure: $msg", e)
                _agentUiState.value = AiAgentUiState.Error(msg, isTransient = false)
                throw e
            }
            Log.w(TAG, "Primary model transient failure; failing over to $FALLBACK_MODEL_NAME", e)
        }

        val fallbackStart = System.currentTimeMillis()
        val text = withTimeout(FALLBACK_TIMEOUT_MS) {
            collectStream(models.second, prompt, FALLBACK_MODEL_NAME, onChunk)
        }
        if (text.isBlank()) throw IllegalStateException("$FALLBACK_MODEL_NAME returned an empty response")
        val elapsed = (System.currentTimeMillis() - fallbackStart).coerceAtLeast(1L)
        _agentUiState.value = AiAgentUiState.Success(FALLBACK_MODEL_NAME, elapsed)
        return FailoverResult(text = text, modelUsed = FALLBACK_MODEL_NAME, latencyMs = elapsed)
    }

    private suspend fun collectStream(
        model: GenerativeModel,
        prompt: String,
        activeModelName: String,
        onChunk: ((String) -> Unit)?
    ): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                _agentUiState.value = AiAgentUiState.Streaming(buffer.toString(), activeModelName)
                onChunk?.invoke(buffer.toString())
            }
        }
        return buffer.toString().trim()
    }

    // =========================================================================
    // 1. WI-FI & SENTINEL CROSS-DOMAIN OPTIMIZATION
    // =========================================================================

    suspend fun analyzeWifiAndOptimize(
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        accessPoints: List<NearbyAccessPoint>,
        rogueApReport: RogueApAuditReport? = null,
        antiFraudSummary: AntiFraudPostureSummary? = null,
        simGuardState: SimGuardUiState? = null,
        btFlaggedCount: Int = 0,
        forceRefresh: Boolean = false
    ): AiOptimizationReport = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val unauthorizedCount = devices.count { !it.isAuthorized && !it.isSelf && !it.isGateway }
        val digest = buildOptimizationDigest(
            telemetry = telemetry,
            devices = devices,
            accessPoints = accessPoints,
            rogueApReport = rogueApReport,
            antiFraudSummary = antiFraudSummary,
            simGuardState = simGuardState,
            btFlaggedCount = btFlaggedCount
        )

        val existing = cachedReport
        if (!forceRefresh && existing != null && existing.isGeminiLive &&
            cachedTelemetryDigest == digest && (startTime - lastReportTimestamp) < CACHE_TTL_MS
        ) {
            return@withContext existing
        }

        val prompt = sanitizePromptText(
            """
            Analyze real-time telemetry and return the structured JSON optimization report:
            - Connected SSID: ${telemetry.ssid} (${telemetry.securityProtocol})
            - Signal RSSI: ${telemetry.rssi} dBm (${telemetry.signalPercent}%, ${telemetry.signalGrade.label})
            - Link Speed: ${telemetry.linkSpeedMbps} Mbps | Frequency: ${telemetry.frequencyMhz} MHz (Ch ${telemetry.channel}, ${telemetry.band})
            - Subnet Gateway: ${telemetry.gatewayIp}
            - Discovered Subnet Hosts: ${devices.size} total, $unauthorizedCount unauthorized
            - Evil Twin / Rogue AP Threats: ${if (rogueApReport?.isEvilTwinDetected == true) "ACTIVE (${rogueApReport.totalAnomalies} anomalies, downgrade=${rogueApReport.hasDowngradeThreat})" else "None detected"}
            - Nearby APs Visible: ${accessPoints.size}
            - SIM Guard Posture: ${simGuardState?.postureStatus ?: "NORMAL"} (Alerts=${simGuardState?.activeAnomalyCount ?: 0}, 2G_Shield=${simGuardState?.isImsiCatcherShieldEnabled ?: true})
            - BT Perimeter Flagged: $btFlaggedCount
            - Web & Mobile Anti-Fraud: Score=${antiFraudSummary?.overallDefenseScore ?: 100}/100, FraudApps=${antiFraudSummary?.mobileFraudAppsCount ?: 0}, WebBlocked=${antiFraudSummary?.webThreatsBlockedCount ?: 0}, SimSwapChain=${antiFraudSummary?.isSimSwapFraudChainActive ?: false}
            """.trimIndent()
        )

        try {
            val result = runStreamingWithFallback(reportModels, prompt)
            val totalElapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            val parsed = parseAiReport(
                rawJson = result.text,
                telemetry = telemetry,
                devices = devices,
                accessPoints = accessPoints,
                unauthorizedCount = unauthorizedCount,
                rogueApReport = rogueApReport,
                scanRundownMs = totalElapsed,
                aiLatencyMs = result.latencyMs,
                modelUsed = result.modelUsed
            )
            cachedReport = parsed
            cachedTelemetryDigest = digest
            lastReportTimestamp = System.currentTimeMillis()
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorMsg = formatTransparentError(e)
            Log.e(TAG, "Optimization AI call failed: $errorMsg", e)
            _agentUiState.value = AiAgentUiState.Error(errorMsg, isTransient = isTransientAiFailure(e))
            val totalElapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            // Never cache degraded/fallback report in the 5-minute live cache
            generateLocalHeuristicReport(
                telemetry = telemetry,
                devices = devices,
                accessPoints = accessPoints,
                unauthorizedCount = unauthorizedCount,
                rogueApReport = rogueApReport,
                scanRundownMs = totalElapsed,
                aiLatencyMs = totalElapsed,
                errorNotice = errorMsg
            )
        }
    }

    // =========================================================================
    // 2. MULTI-TURN INTERACTIVE AGENT CHAT (startChat + sendMessageStream)
    // =========================================================================

    fun clearChatSession() {
        synchronized(chatLock) {
            chatHistory.clear()
        }
        _agentUiState.value = AiAgentUiState.Idle
    }

    fun getChatHistorySize(): Int = synchronized(chatLock) { chatHistory.size }

    suspend fun askAdvisor(
        userQuestion: String,
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        antiFraudSummary: AntiFraudPostureSummary? = null,
        simGuardState: SimGuardUiState? = null,
        onChunk: ((String) -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        val sanitizedQuestion = sanitizePromptText(userQuestion.trim())
        val unauthorizedCount = devices.count { !it.isAuthorized && !it.isSelf && !it.isGateway }

        val contextualMessage = sanitizePromptText(
            """
            [Live Sanitized Sentinel Telemetry]
            SSID=${telemetry.ssid} | Sec=${telemetry.securityProtocol} | Ch=${telemetry.channel} (${telemetry.band}) | RSSI=${telemetry.rssi} dBm | Speed=${telemetry.linkSpeedMbps} Mbps
            LAN Hosts=${devices.size} ($unauthorizedCount unauthorized) | SIM Guard=${simGuardState?.postureStatus ?: "NORMAL"} (Alerts=${simGuardState?.activeAnomalyCount ?: 0})
            Web/Mobile Anti-Fraud: Defense=${antiFraudSummary?.overallDefenseScore ?: 100}/100 | WebBlocked=${antiFraudSummary?.webThreatsBlockedCount ?: 0} | MobileFraudApps=${antiFraudSummary?.mobileFraudAppsCount ?: 0}

            Operator Question: $sanitizedQuestion
            """.trimIndent()
        )

        val historySnapshot = synchronized(chatLock) { chatHistory.toList() }

        _agentUiState.value = AiAgentUiState.Loading
        val startMs = System.currentTimeMillis()
        try {
            val result = runChatWithFallback(
                history = historySnapshot,
                message = contextualMessage,
                onChunk = onChunk
            )
            synchronized(chatLock) {
                chatHistory.add(content("user") { text(contextualMessage) })
                chatHistory.add(content("model") { text(result.text) })
                while (chatHistory.size > MAX_CHAT_HISTORY_MESSAGES) {
                    chatHistory.removeAt(0)
                }
            }
            _agentUiState.value = AiAgentUiState.Success(result.modelUsed, result.latencyMs)
            result.text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = formatTransparentError(e)
            Log.e(TAG, "Interactive AI advisor failed: $msg", e)
            _agentUiState.value = AiAgentUiState.Error(msg, isTransient = isTransientAiFailure(e))
            "Gemini AI unavailable ($msg). Local Advisor: Connected to ${telemetry.ssid} on Ch ${telemetry.channel} (${telemetry.band}, ${telemetry.rssi} dBm) with $unauthorizedCount unauthorized LAN host(s)."
        }
    }

    private suspend fun runChatWithFallback(
        history: List<Content>,
        message: String,
        onChunk: ((String) -> Unit)?
    ): FailoverResult {
        val startMs = System.currentTimeMillis()
        try {
            val reply = withTimeout(PRIMARY_TIMEOUT_MS) {
                val chat = chatModels.first.startChat(history = history)
                val buffer = StringBuilder()
                chat.sendMessageStream(message).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        _agentUiState.value = AiAgentUiState.Streaming(buffer.toString(), PRIMARY_MODEL_NAME)
                        onChunk?.invoke(buffer.toString())
                    }
                }
                buffer.toString().trim()
            }
            if (reply.isBlank()) throw IllegalStateException("$PRIMARY_MODEL_NAME returned an empty chat reply")
            return FailoverResult(reply, PRIMARY_MODEL_NAME, (System.currentTimeMillis() - startMs).coerceAtLeast(1L))
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Chat primary timed out; failing over to $FALLBACK_MODEL_NAME", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Chat primary hit transient failure; failing over to $FALLBACK_MODEL_NAME", e)
        }

        val fallbackStart = System.currentTimeMillis()
        val reply = withTimeout(FALLBACK_TIMEOUT_MS) {
            val chat = chatModels.second.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(message).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    _agentUiState.value = AiAgentUiState.Streaming(buffer.toString(), FALLBACK_MODEL_NAME)
                    onChunk?.invoke(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
        if (reply.isBlank()) throw IllegalStateException("$FALLBACK_MODEL_NAME returned an empty chat reply")
        return FailoverResult(reply, FALLBACK_MODEL_NAME, (System.currentTimeMillis() - fallbackStart).coerceAtLeast(1L))
    }

    // =========================================================================
    // 3. ZERO-TRUST NETWORK HARDENING PLAN (WITH DIGEST CACHE)
    // =========================================================================

    suspend fun generateNetworkHardeningRecommendations(
        unknownDevices: List<DiscoveredDevice>,
        telemetry: WifiConnectionState,
        forceRefresh: Boolean = false
    ): List<NetworkHardeningRecommendation> = withContext(Dispatchers.IO) {
        if (unknownDevices.isEmpty()) return@withContext emptyList()

        val now = System.currentTimeMillis()
        val digest = buildHardeningDigest(unknownDevices, telemetry)
        val cached = cachedHardening
        if (!forceRefresh && cached != null && cachedHardeningDigest == digest && (now - lastHardeningTimestamp) < CACHE_TTL_MS) {
            return@withContext cached
        }

        // Mask hardware MACs & hostnames via POTRAZ Ch. 12:07 before prompting cloud AI
        val sanitizedDevicesDesc = unknownDevices.joinToString("\n") { dev ->
            val maskedMac = MacSanitizer.maskMacAddress(dev.macAddress)
            val hostAlias = if (dev.hostname.isBlank()) "unknown-host" else "Host-${MacSanitizer.hashIdentifier(dev.hostname).take(6)}"
            "- IP: ${dev.ip}, MaskedMAC: $maskedMac, Vendor: ${dev.vendor}, HostAlias: $hostAlias, Confidence: ${dev.confidencePercent}%, Probes: ${dev.corroborationVector}, OpenPorts: ${dev.openPorts.joinToString()}"
        }

        val prompt = sanitizePromptText(
            """
            Generate a Zero-Trust Security Hardening Plan (structured JSON) for these detected unknown hosts:
            - SSID: ${telemetry.ssid} | Security: ${telemetry.securityProtocol} | Gateway: ${telemetry.gatewayIp} | Mask: ${telemetry.subnetMask}

            Unknown Hosts:
            $sanitizedDevicesDesc
            """.trimIndent()
        )

        try {
            val result = runStreamingWithFallback(hardeningModels, prompt)
            val parsed = parseHardeningRecommendations(result.text, unknownDevices, telemetry)
            cachedHardening = parsed
            cachedHardeningDigest = digest
            lastHardeningTimestamp = System.currentTimeMillis()
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = formatTransparentError(e)
            Log.e(TAG, "Gemini hardening plan failed: $msg", e)
            _agentUiState.value = AiAgentUiState.Error(msg, isTransient = isTransientAiFailure(e))
            generateLocalHeuristicHardening(unknownDevices, telemetry)
        }
    }

    // =========================================================================
    // 4. COMPOSITE NETWORK & FRAUD RISK ASSESSMENT
    // =========================================================================

    suspend fun analyzeCurrentNetworkRiskScore(
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        unauthorizedCount: Int,
        quarantinedCount: Int,
        unethicalCount: Int,
        gatewaysCount: Int,
        hasRogueGateway: Boolean,
        hasArpSpoofing: Boolean,
        rogueApReport: RogueApAuditReport? = null,
        antiFraudSummary: AntiFraudPostureSummary? = null,
        simGuardState: SimGuardUiState? = null,
        forceRefresh: Boolean = false
    ): NetworkRiskAssessment = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val isEvilTwin = rogueApReport?.isEvilTwinDetected == true
        val hasDowngrade = rogueApReport?.hasDowngradeThreat == true
        val digest = buildRiskDigest(
            telemetry = telemetry,
            devicesCount = devices.size,
            unauthorizedCount = unauthorizedCount,
            quarantinedCount = quarantinedCount,
            unethicalCount = unethicalCount,
            hasRogueGateway = hasRogueGateway,
            hasArpSpoofing = hasArpSpoofing,
            isEvilTwin = isEvilTwin,
            hasDowngrade = hasDowngrade,
            antiFraudSummary = antiFraudSummary,
            simGuardState = simGuardState
        )

        val existing = cachedRiskAssessment
        if (!forceRefresh && existing != null && existing.isGeminiLive &&
            cachedRiskDigest == digest && (startTime - lastRiskTimestamp) < CACHE_TTL_MS
        ) {
            return@withContext existing
        }

        val prompt = sanitizePromptText(
            """
            Evaluate overall cybersecurity risk (0=safe, 100=critical breach) and output structured JSON:
            - SSID: ${telemetry.ssid} | Encryption: ${telemetry.securityProtocol} | Signal: ${telemetry.rssi} dBm (Ch ${telemetry.channel}, ${telemetry.band})
            - Devices: ${devices.size} total, $unauthorizedCount unauthorized, $quarantinedCount quarantined
            - Unethical Actors: $unethicalCount | Gateways: $gatewaysCount (RogueGateway=$hasRogueGateway, ARPSpoofing=$hasArpSpoofing)
            - Evil Twin / Rogue AP: isEvilTwin=$isEvilTwin, downgradeAttack=$hasDowngrade
            - SIM Guard: posture=${simGuardState?.postureStatus ?: "NORMAL"}, alerts=${simGuardState?.activeAnomalyCount ?: 0}
            - Web & Mobile Anti-Fraud: defenseScore=${antiFraudSummary?.overallDefenseScore ?: 100}, fraudApps=${antiFraudSummary?.mobileFraudAppsCount ?: 0}, blockedUrls=${antiFraudSummary?.webThreatsBlockedCount ?: 0}, simSwapChain=${antiFraudSummary?.isSimSwapFraudChainActive ?: false}
            """.trimIndent()
        )

        try {
            val result = runStreamingWithFallback(riskModels, prompt)
            val parsed = parseRiskAssessment(
                rawJson = result.text,
                telemetry = telemetry,
                devices = devices,
                unauthorizedCount = unauthorizedCount,
                quarantinedCount = quarantinedCount,
                unethicalCount = unethicalCount,
                gatewaysCount = gatewaysCount,
                hasRogueGateway = hasRogueGateway,
                hasArpSpoofing = hasArpSpoofing,
                rogueApReport = rogueApReport,
                modelUsed = result.modelUsed
            )
            cachedRiskAssessment = parsed
            cachedRiskDigest = digest
            lastRiskTimestamp = System.currentTimeMillis()
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorMsg = formatTransparentError(e)
            Log.e(TAG, "Risk assessment AI failed: $errorMsg", e)
            _agentUiState.value = AiAgentUiState.Error(errorMsg, isTransient = isTransientAiFailure(e))
            generateLocalHeuristicRiskScore(
                telemetry = telemetry,
                devices = devices,
                unauthorizedCount = unauthorizedCount,
                quarantinedCount = quarantinedCount,
                unethicalCount = unethicalCount,
                gatewaysCount = gatewaysCount,
                hasRogueGateway = hasRogueGateway,
                hasArpSpoofing = hasArpSpoofing,
                rogueApReport = rogueApReport,
                errorNotice = errorMsg
            )
        }
    }

    // =========================================================================
    // 5. LIGHTWEIGHT AI PHISHING / WEB FRAUD VERDICT EXPLAINER
    // =========================================================================

    suspend fun analyzeUrlFraudWithAi(result: WebUrlFraudResult): String? = withContext(Dispatchers.IO) {
        if (result.verdict == AntiFraudVerdict.SAFE && result.indicators.isEmpty()) return@withContext null
        val sanitizedPrompt = sanitizePromptText(
            """
            Evaluate this POTRAZ-sanitized URL fraud inspection summary in 2 concise sentences:
            - Domain: ${result.domain}
            - Heuristic Verdict: ${result.verdict.label} (Score: ${result.riskScore}/100)
            - Matched Brands: ${result.matchedBrands.joinToString().ifBlank { "None" }}
            - Fraud Indicators: ${result.indicators.joinToString(" | ")}
            """.trimIndent()
        )

        return@withContext try {
            val responseText = withTimeout(PRIMARY_TIMEOUT_MS) {
                val buf = StringBuilder()
                lightweightFraudModel.generateContentStream(sanitizedPrompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString().trim()
            }
            if (responseText.isBlank()) return@withContext null
            val json = JSONObject(responseText)
            val assessment = json.optString("fraudAssessment").trim()
            val action = json.optString("recommendedAction").trim()
            if (assessment.isNotBlank()) {
                if (action.isNotBlank()) "$assessment Action: $action" else assessment
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Lightweight URL fraud AI check failed: ${formatTransparentError(e)}", e)
            null
        }
    }

    // =========================================================================
    // PARSERS (RAW SCHEMA-GUARANTEED JSON WITHOUT REGEX FENCE STRIPPING)
    // =========================================================================

    private fun parseAiReport(
        rawJson: String,
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        accessPoints: List<NearbyAccessPoint>,
        unauthorizedCount: Int,
        rogueApReport: RogueApAuditReport? = null,
        scanRundownMs: Long,
        aiLatencyMs: Long,
        modelUsed: String
    ): AiOptimizationReport {
        return try {
            val obj = JSONObject(rawJson.trim())
            val actionArray = obj.optJSONArray("actionItems")
            val actions = mutableListOf<String>()
            if (actionArray != null) {
                for (i in 0 until actionArray.length()) {
                    actions.add(actionArray.getString(i))
                }
            }
            AiOptimizationReport(
                overallHealthScore = obj.optInt("overallHealthScore", 80).coerceIn(0, 100),
                summary = obj.optString("summary", "Network analyzed successfully."),
                optimalChannelRecommendation = obj.optString("optimalChannelRecommendation", "Use non-overlapping channels."),
                antennaAndPlacementTip = obj.optString("antennaAndPlacementTip", "Elevate router 1.5m above floor."),
                securityAudit = obj.optString("securityAudit", "$unauthorizedCount unauthorized devices detected."),
                bandSteeringAdvice = obj.optString("bandSteeringAdvice", "Prefer 5GHz at short range."),
                actionItems = if (actions.isNotEmpty()) actions else listOf("Verify active hosts", "Confirm WPA3/WPA2-AES"),
                timestamp = System.currentTimeMillis(),
                scanRundownDurationMs = scanRundownMs,
                aiInferenceLatencyMs = aiLatencyMs,
                scoreValidityDurationSec = 900L,
                isGeminiLive = true,
                modelUsed = modelUsed,
                errorNotice = null
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse structured optimization JSON", e)
            generateLocalHeuristicReport(
                telemetry, devices, accessPoints, unauthorizedCount, rogueApReport,
                scanRundownMs, aiLatencyMs, errorNotice = "Malformed JSON from model: ${e.localizedMessage}"
            )
        }
    }

    private fun parseHardeningRecommendations(
        rawJson: String,
        unknownDevices: List<DiscoveredDevice>,
        telemetry: WifiConnectionState
    ): List<NetworkHardeningRecommendation> {
        return try {
            val root = JSONObject(rawJson.trim())
            val jsonArray = root.optJSONArray("recommendations") ?: JSONArray()
            val list = mutableListOf<NetworkHardeningRecommendation>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val targetIp = obj.optString("targetDeviceIp", "")
                val matchedLocal = unknownDevices.find { it.ip == targetIp }
                val fwList = obj.optJSONArray("firewallRules").toStringList()
                val routerList = obj.optJSONArray("routerHardeningSteps").toStringList()

                list.add(
                    NetworkHardeningRecommendation(
                        targetDeviceIp = targetIp.ifBlank { matchedLocal?.ip ?: "Unknown IP" },
                        targetDeviceMac = matchedLocal?.macAddress ?: obj.optString("targetDeviceMac", "Unknown MAC"),
                        vendor = obj.optString("vendor", matchedLocal?.vendor ?: "Generic Host"),
                        riskLevel = obj.optString("riskLevel", "CRITICAL"),
                        threatAssessment = obj.optString("threatAssessment", "Unauthorized host on ${telemetry.ssid}."),
                        firewallRules = if (fwList.isNotEmpty()) fwList else listOf("iptables -A FORWARD -s ${matchedLocal?.ip ?: targetIp} -j DROP"),
                        routerHardeningSteps = if (routerList.isNotEmpty()) routerList else listOf("Enable AP Client Isolation", "Enforce WPA3 with 802.11w PMF"),
                        vlanOrIsolationAction = obj.optString("vlanOrIsolationAction", "Isolate to Quarantine VLAN 99"),
                        zeroTrustAction = obj.optString("zeroTrustAction", "Enforce MAC ACL & bind static DHCP null-route")
                    )
                )
            }
            if (list.isNotEmpty()) list else generateLocalHeuristicHardening(unknownDevices, telemetry)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse structured hardening JSON", e)
            generateLocalHeuristicHardening(unknownDevices, telemetry)
        }
    }

    private fun parseRiskAssessment(
        rawJson: String,
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        unauthorizedCount: Int,
        quarantinedCount: Int,
        unethicalCount: Int,
        gatewaysCount: Int,
        hasRogueGateway: Boolean,
        hasArpSpoofing: Boolean,
        rogueApReport: RogueApAuditReport? = null,
        modelUsed: String
    ): NetworkRiskAssessment {
        return try {
            val obj = JSONObject(rawJson.trim())
            val vectorsArray = obj.optJSONArray("threatVectors")
            val vectors = mutableListOf<ThreatVectorBreakdown>()
            if (vectorsArray != null) {
                for (i in 0 until vectorsArray.length()) {
                    val item = vectorsArray.getJSONObject(i)
                    vectors.add(
                        ThreatVectorBreakdown(
                            vectorName = item.optString("vectorName", "Threat Vector"),
                            score = item.optInt("score", 30).coerceIn(0, 100),
                            severity = item.optString("severity", "WARNING"),
                            detail = item.optString("detail", "")
                        )
                    )
                }
            }
            val recs = obj.optJSONArray("recommendations").toStringList()
            val score = obj.optInt("riskScore", 20).coerceIn(0, 100)
            val level = obj.optString(
                "riskLevel",
                when {
                    score >= 80 -> "CRITICAL"
                    score >= 60 -> "HIGH"
                    score >= 40 -> "MODERATE"
                    score >= 20 -> "LOW"
                    else -> "SECURE"
                }
            )
            NetworkRiskAssessment(
                riskScore = score,
                riskLevel = level,
                summary = obj.optString("summary", "Network assessment finalized."),
                threatVectors = if (vectors.isNotEmpty()) vectors else generateDefaultThreatVectors(unauthorizedCount, unethicalCount, hasRogueGateway, telemetry),
                recommendations = if (recs.isNotEmpty()) recs else listOf("Maintain active Sentinel Sentry shield"),
                isGeminiLive = true,
                timestamp = System.currentTimeMillis(),
                modelUsed = modelUsed,
                errorNotice = null
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse structured risk assessment JSON", e)
            generateLocalHeuristicRiskScore(
                telemetry, devices, unauthorizedCount, quarantinedCount, unethicalCount,
                gatewaysCount, hasRogueGateway, hasArpSpoofing, rogueApReport,
                errorNotice = "Malformed JSON from model: ${e.localizedMessage}"
            )
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { idx ->
            optString(idx).takeIf { it.isNotBlank() }
        }
    }

    // =========================================================================
    // HEURISTICS & LOCAL UNETHICAL AUDITOR
    // =========================================================================

    fun generateLocalHeuristicReport(
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        accessPoints: List<NearbyAccessPoint>,
        unauthorizedCount: Int,
        rogueApReport: RogueApAuditReport? = null,
        scanRundownMs: Long = 0L,
        aiLatencyMs: Long = 0L,
        errorNotice: String? = null
    ): AiOptimizationReport {
        var score = 100
        val actions = mutableListOf<String>()

        if (rogueApReport?.hasDowngradeThreat == true) {
            score -= 40
            actions.add("CRITICAL: Evil Twin Wi-Fi encryption downgrade detected on '${telemetry.ssid}'. Disconnect immediately.")
        } else if (rogueApReport?.isEvilTwinDetected == true) {
            score -= 25
            actions.add("HIGH ALERT: Impersonator BSSID detected claiming SSID '${telemetry.ssid}'.")
        }

        if (telemetry.rssi < -75) {
            score -= 25
            actions.add("Move closer to AP or add a mesh node (Signal: ${telemetry.rssi} dBm).")
        } else if (telemetry.rssi < -65) {
            score -= 10
            actions.add("Elevate router line-of-sight to reduce attenuation.")
        }

        if (unauthorizedCount > 0) {
            score -= (unauthorizedCount * 12).coerceAtMost(35)
            actions.add("Investigate or isolate $unauthorizedCount unauthorized device(s) on subnet.")
        }

        if (telemetry.securityProtocol.contains("Open", ignoreCase = true) ||
            telemetry.securityProtocol.contains("WEP", ignoreCase = true)
        ) {
            score -= 30
            actions.add("Upgrade encryption immediately to WPA3-Personal or WPA2-AES.")
        }

        val channelAdvice = if (telemetry.band == "2.4 GHz") {
            if (telemetry.channel in listOf(1, 6, 11)) {
                "Channel ${telemetry.channel} is non-overlapping. Alternatives: ${listOf(1, 6, 11).filter { it != telemetry.channel }.joinToString(" or ")}."
            } else {
                "Channel ${telemetry.channel} overlaps adjacent channels; switch to 1, 6, or 11."
            }
        } else {
            "5 GHz Channel ${telemetry.channel} (${telemetry.frequencyMhz} MHz) provides cleaner spectrum (${accessPoints.size} visible APs)."
        }

        return AiOptimizationReport(
            overallHealthScore = score.coerceIn(10, 100),
            summary = when {
                rogueApReport?.hasDowngradeThreat == true -> "CRITICAL THREAT: Evil Twin downgrade attack on ${telemetry.ssid}."
                rogueApReport?.isEvilTwinDetected == true -> "HIGH RISK: Evil Twin rogue AP impersonation active."
                unauthorizedCount > 0 -> "Security Alert: $unauthorizedCount unauthorized device(s) active on ${telemetry.ssid}."
                telemetry.rssi < -70 -> "Signal Alert: Path loss at ${telemetry.rssi} dBm."
                else -> "Wi-Fi operating at ${telemetry.linkSpeedMbps} Mbps (${telemetry.band})."
            },
            optimalChannelRecommendation = channelAdvice,
            antennaAndPlacementTip = "Mount router 1.2m-1.8m high with orthogonal antenna orientation.",
            securityAudit = if (unauthorizedCount > 0) {
                "Detected $unauthorizedCount unverified subnet host(s). Encryption: ${telemetry.securityProtocol}."
            } else {
                "All ${devices.size} connected hosts authorized. Encryption: ${telemetry.securityProtocol}."
            },
            bandSteeringAdvice = if (telemetry.band == "2.4 GHz") {
                "2.4 GHz aids wall penetration; shift high-throughput endpoints to 5 GHz."
            } else {
                "5 GHz active; keep RSSI above -70 dBm for optimal throughput."
            },
            actionItems = actions.ifEmpty { listOf("Maintain periodic Sentry auditing") },
            timestamp = System.currentTimeMillis(),
            scanRundownDurationMs = scanRundownMs,
            aiInferenceLatencyMs = aiLatencyMs,
            scoreValidityDurationSec = 900L,
            isGeminiLive = false,
            modelUsed = "local-heuristic",
            errorNotice = errorNotice
        )
    }

    private fun generateLocalHeuristicHardening(
        unknownDevices: List<DiscoveredDevice>,
        telemetry: WifiConnectionState
    ): List<NetworkHardeningRecommendation> {
        return unknownDevices.map { dev ->
            val risk = when {
                dev.isRogueGateway -> "CRITICAL"
                dev.confidencePercent >= 90 -> "CRITICAL"
                else -> "HIGH"
            }
            NetworkHardeningRecommendation(
                targetDeviceIp = dev.ip,
                targetDeviceMac = dev.macAddress,
                vendor = dev.vendor.ifBlank { "Unidentified Vendor" },
                riskLevel = risk,
                threatAssessment = when {
                    dev.isRogueGateway -> "Rogue Gateway attempting ARP hijacking on ${telemetry.ssid}."
                    dev.isDuplicateMac || dev.isDuplicateIp -> "Layer-2 MAC/IP collision detected on ${telemetry.ipAddress}."
                    dev.openPorts.isNotEmpty() -> "Unknown host exposing active services (${dev.openPorts.joinToString()})."
                    else -> "Unauthenticated entity on private subnet."
                },
                firewallRules = listOf(
                    "iptables -I FORWARD -s ${dev.ip} -j DROP",
                    "iptables -I INPUT -s ${dev.ip} -j DROP",
                    "ebtables -A FORWARD -s ${dev.macAddress} -j DROP"
                ),
                routerHardeningSteps = listOf(
                    "Enable AP Client Isolation on '${telemetry.ssid}'.",
                    "Enforce 802.11w Protected Management Frames (PMF) on gateway ${telemetry.gatewayIp}.",
                    "Disable WPS and UPnP."
                ),
                vlanOrIsolationAction = "Isolate MAC ${dev.macAddress} into Quarantine VLAN 99.",
                zeroTrustAction = "Enforce MAC-Filtering ACL and static DHCP null-route."
            )
        }
    }

    private fun generateLocalHeuristicRiskScore(
        telemetry: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        unauthorizedCount: Int,
        quarantinedCount: Int,
        unethicalCount: Int,
        gatewaysCount: Int,
        hasRogueGateway: Boolean,
        hasArpSpoofing: Boolean,
        rogueApReport: RogueApAuditReport? = null,
        errorNotice: String? = null
    ): NetworkRiskAssessment {
        var baseScore = 12
        val vectors = mutableListOf<ThreatVectorBreakdown>()
        val recommendations = mutableListOf<String>()

        if (rogueApReport?.hasDowngradeThreat == true) {
            baseScore += 50
            vectors.add(ThreatVectorBreakdown("Evil Twin / Rogue AP", 98, "CRITICAL", "Encryption downgrade attack on '${telemetry.ssid}'"))
            recommendations.add("Disconnect immediately from downgraded SSID '${telemetry.ssid}'.")
        } else if (rogueApReport?.isEvilTwinDetected == true) {
            baseScore += 35
            vectors.add(ThreatVectorBreakdown("Evil Twin / Rogue AP", 85, "CRITICAL", "Evil Twin impersonating '${telemetry.ssid}'"))
            recommendations.add("Inspect nearby BSSIDs and pin legitimate access points.")
        } else {
            vectors.add(ThreatVectorBreakdown("Evil Twin / Rogue AP", 5, "SAFE", "No conflicting BSSID anomalies"))
        }

        val isWeakSecurity = telemetry.securityProtocol.contains("Open", ignoreCase = true) ||
            telemetry.securityProtocol.contains("WEP", ignoreCase = true)
        if (isWeakSecurity) {
            baseScore += 35
            vectors.add(ThreatVectorBreakdown("Wi-Fi Encryption", 85, "CRITICAL", "Unencrypted or obsolete WEP network"))
            recommendations.add("Upgrade encryption to WPA3-Personal or WPA2-AES.")
        } else {
            vectors.add(ThreatVectorBreakdown("Wi-Fi Encryption", 10, "SAFE", "${telemetry.securityProtocol} active"))
        }

        if (unethicalCount > 0) {
            baseScore += (unethicalCount * 25).coerceAtMost(50)
            vectors.add(ThreatVectorBreakdown("Unethical Threats", 90, "CRITICAL", "$unethicalCount active anomalies detected"))
            recommendations.add("Quarantine unethical hosts via Sentry controls.")
        } else {
            vectors.add(ThreatVectorBreakdown("Unethical Actors", 5, "SAFE", "No active ARP poisoning or port probing"))
        }

        if (hasRogueGateway || hasArpSpoofing) {
            baseScore += 40
            vectors.add(ThreatVectorBreakdown("Gateway Integrity", 95, "CRITICAL", "Rogue gateway or ARP spoofing detected"))
            recommendations.add("Engage Trusted Gateway Lockdown immediately.")
        } else {
            vectors.add(ThreatVectorBreakdown("Gateway Integrity", 12, "SAFE", "Gateway baseline verified ($gatewaysCount node(s))"))
        }

        if (unauthorizedCount > 0) {
            baseScore += (unauthorizedCount * 10).coerceAtMost(30)
            vectors.add(ThreatVectorBreakdown("Subnet Intruders", 70, "WARNING", "$unauthorizedCount unverified hosts on subnet"))
            recommendations.add("Audit or quarantine unknown hosts.")
        } else {
            vectors.add(ThreatVectorBreakdown("Subnet Perimeter", 8, "SAFE", "All ${devices.size} hosts verified"))
        }

        if (quarantinedCount > 0) {
            baseScore -= (quarantinedCount * 6).coerceAtMost(20)
        }

        val finalScore = baseScore.coerceIn(5, 98)
        val level = when {
            finalScore >= 80 -> "CRITICAL"
            finalScore >= 60 -> "HIGH"
            finalScore >= 40 -> "MODERATE"
            finalScore >= 20 -> "LOW"
            else -> "SECURE"
        }

        return NetworkRiskAssessment(
            riskScore = finalScore,
            riskLevel = level,
            summary = when {
                hasRogueGateway -> "CRITICAL ALERT: Rogue Gateway detected on ${telemetry.ssid}."
                unethicalCount > 0 -> "HIGH THREAT: $unethicalCount unethical host(s) on local subnet."
                unauthorizedCount > 0 -> "ELEVATED RISK: $unauthorizedCount unauthorized device(s) on ${telemetry.ssid}."
                else -> "SECURE: Perimeter verified with zero unverified intrusions."
            },
            threatVectors = vectors,
            recommendations = recommendations.ifEmpty { listOf("Maintain active real-time Sentry shield") },
            isGeminiLive = false,
            timestamp = System.currentTimeMillis(),
            modelUsed = "local-heuristic",
            errorNotice = errorNotice
        )
    }

    private fun generateDefaultThreatVectors(
        unauthorizedCount: Int,
        unethicalCount: Int,
        hasRogueGateway: Boolean,
        telemetry: WifiConnectionState
    ): List<ThreatVectorBreakdown> {
        return listOf(
            ThreatVectorBreakdown("Wi-Fi Encryption", if (telemetry.securityProtocol.contains("Open")) 90 else 15, if (telemetry.securityProtocol.contains("Open")) "CRITICAL" else "SAFE", telemetry.securityProtocol),
            ThreatVectorBreakdown("Unethical Vectors", if (unethicalCount > 0) 85 else 10, if (unethicalCount > 0) "CRITICAL" else "SAFE", "$unethicalCount unethical behaviors"),
            ThreatVectorBreakdown("Gateway Hardening", if (hasRogueGateway) 95 else 10, if (hasRogueGateway) "CRITICAL" else "SAFE", "Subnet Gateway: ${telemetry.gatewayIp}"),
            ThreatVectorBreakdown("Host Verification", if (unauthorizedCount > 0) 70 else 10, if (unauthorizedCount > 0) "WARNING" else "SAFE", "$unauthorizedCount unauthorized hosts")
        )
    }

    suspend fun auditUnethicalBehaviors(
        devices: List<DiscoveredDevice>,
        telemetry: WifiConnectionState
    ): List<UnethicalDevice> = withContext(Dispatchers.IO) {
        val detected = mutableListOf<UnethicalDevice>()

        for (rg in devices.filter { it.isRogueGateway }) {
            detected.add(
                UnethicalDevice(
                    ip = rg.ip,
                    mac = rg.macAddress,
                    vendor = rg.vendor.ifBlank { "Rogue Gateway Spoof" },
                    threatType = UnethicalThreatType.ARP_POISONER,
                    severity = "CRITICAL",
                    signatureDetail = "Unsolicited ARP replies mapping gateway ${telemetry.gatewayIp} to ${MacSanitizer.maskMacAddress(rg.macAddress)}.",
                    isQuarantined = rg.isBlocked
                )
            )
        }

        for (dip in devices.filter { it.isDuplicateIp && !it.isRogueGateway }) {
            detected.add(
                UnethicalDevice(
                    ip = dip.ip,
                    mac = dip.macAddress,
                    vendor = dip.vendor.ifBlank { "IP Impostor" },
                    threatType = UnethicalThreatType.MAC_CLOAKED_IMPOSTOR,
                    severity = "HIGH",
                    signatureDetail = "Layer-2 IP collision & duplicate MAC injection on ${dip.ip}.",
                    isQuarantined = dip.isBlocked
                )
            )
        }

        for (prober in devices.filter { it.openPorts.size >= 3 && !it.isAuthorized && !it.isSelf && !it.isGateway }) {
            detected.add(
                UnethicalDevice(
                    ip = prober.ip,
                    mac = prober.macAddress,
                    vendor = prober.vendor.ifBlank { "Unidentified Node" },
                    threatType = UnethicalThreatType.PORT_SCANNER,
                    severity = "HIGH",
                    signatureDetail = "Multi-port service probe fingerprint (${prober.openPorts.joinToString()}).",
                    isQuarantined = prober.isBlocked
                )
            )
        }

        detected
    }

    companion object {
        /**
         * POTRAZ Chapter 12:07 & Privacy Sanitizer for all outbound cloud AI prompts.
         * Scrubs MSISDN, ICCID, IMSI, and masks raw hardware MAC addresses.
         */
        fun sanitizePromptText(raw: String): String {
            if (raw.isBlank()) return raw
            val telecomScrubbed = MacSanitizer.sanitizeTelecomPii(raw)
            return MAC_REGEX.replace(telecomScrubbed) { match ->
                MacSanitizer.maskMacAddress(match.value.uppercase())
            }
        }

        /**
         * Determines whether a Gemini exception represents a transient fault eligible for
         * automatic failover to gemini-3.5-flash-lite.
         * Never fails over on HTTP 400/401/403 or App Check errors.
         */
        fun isTransientAiFailure(e: Exception): Boolean {
            if (e is TimeoutCancellationException || e is RequestTimeoutException || e is QuotaExceededException) {
                return true
            }
            if (e is ServerException) {
                val msg = e.message.orEmpty().lowercase()
                if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                    return false
                }
                return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                    TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in msg }
            }
            return false
        }

        fun formatTransparentError(e: Exception): String {
            return when (e) {
                is TimeoutCancellationException -> "AI request timed out across primary and fallback models."
                is RequestTimeoutException -> "Gemini service timeout: ${e.localizedMessage ?: "retry shortly"}"
                is QuotaExceededException -> "Gemini rate limit reached: ${e.localizedMessage ?: "try again soon"}"
                else -> e.localizedMessage?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
            }
        }

        fun buildOptimizationDigest(
            telemetry: WifiConnectionState,
            devices: List<DiscoveredDevice>,
            accessPoints: List<NearbyAccessPoint>,
            rogueApReport: RogueApAuditReport? = null,
            antiFraudSummary: AntiFraudPostureSummary? = null,
            simGuardState: SimGuardUiState? = null,
            btFlaggedCount: Int = 0
        ): String {
            val unauthorizedCount = devices.count { !it.isAuthorized && !it.isSelf && !it.isGateway }
            val rssiBucket = telemetry.rssi / 5
            val speedBucket = telemetry.linkSpeedMbps / 20
            val anomaliesCount = rogueApReport?.totalAnomalies ?: 0
            val isEvilTwin = rogueApReport?.isEvilTwinDetected == true
            val simAlerts = simGuardState?.activeAnomalyCount ?: 0
            val fraudApps = antiFraudSummary?.mobileFraudAppsCount ?: 0
            val webBlocked = antiFraudSummary?.webThreatsBlockedCount ?: 0
            return "${telemetry.ssid}|${telemetry.bssid}|${telemetry.channel}|${telemetry.securityProtocol}|$rssiBucket|$speedBucket|${devices.size}|$unauthorizedCount|${accessPoints.size}|$anomaliesCount|$isEvilTwin|$simAlerts|$btFlaggedCount|$fraudApps|$webBlocked"
        }

        fun buildRiskDigest(
            telemetry: WifiConnectionState,
            devicesCount: Int,
            unauthorizedCount: Int,
            quarantinedCount: Int,
            unethicalCount: Int,
            hasRogueGateway: Boolean,
            hasArpSpoofing: Boolean,
            isEvilTwin: Boolean,
            hasDowngrade: Boolean,
            antiFraudSummary: AntiFraudPostureSummary? = null,
            simGuardState: SimGuardUiState? = null
        ): String {
            val rssiBucket = telemetry.rssi / 5
            val simAlerts = simGuardState?.activeAnomalyCount ?: 0
            val fraudScore = antiFraudSummary?.overallDefenseScore ?: 100
            return "${telemetry.ssid}|${telemetry.securityProtocol}|$rssiBucket|$devicesCount|$unauthorizedCount|$quarantinedCount|$unethicalCount|$hasRogueGateway|$hasArpSpoofing|$isEvilTwin|$hasDowngrade|$simAlerts|$fraudScore"
        }

        fun buildHardeningDigest(
            unknownDevices: List<DiscoveredDevice>,
            telemetry: WifiConnectionState
        ): String {
            val devPart = unknownDevices
                .sortedBy { it.macAddress }
                .joinToString(",") { "${it.ip}:${MacSanitizer.hashIdentifier(it.macAddress).take(8)}:${it.openPorts.joinToString("/")}" }
            return "${telemetry.ssid}|${telemetry.securityProtocol}|$devPart"
        }
    }
}
