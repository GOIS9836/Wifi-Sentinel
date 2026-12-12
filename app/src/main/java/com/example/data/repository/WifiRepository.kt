package com.example.data.repository

import com.example.data.local.AntiFraudIncidentEntity
import com.example.data.local.AppDatabase
import com.example.data.local.DetectedThreatEntity
import com.example.data.local.NetworkConnectionHistoryEntity
import com.example.data.local.NetworkDeviceEntity
import com.example.data.local.SecurityAlertEntity
import com.example.data.local.SignalLogEntity
import com.example.data.local.TrustedGateway
import com.example.data.model.AiAgentUiState
import com.example.data.model.AiOptimizationReport
import com.example.data.model.AntiFraudPostureSummary
import com.example.data.model.BtDeviceType
import com.example.data.model.BtPerimeterDevice
import com.example.data.model.DiscoveredDevice
import com.example.data.model.GatewayTransitionEvent
import com.example.data.model.NearbyAccessPoint
import com.example.data.model.NetworkHardeningRecommendation
import com.example.data.model.NetworkRiskAssessment
import com.example.data.model.RogueApAuditReport
import com.example.data.model.SimGuardUiState
import com.example.data.model.ThreatLevel
import com.example.data.model.UnethicalDevice
import com.example.data.model.WebUrlFraudResult
import com.example.data.model.WifiConnectionState
import com.example.data.remote.GeminiService
import com.example.security.MacSanitizer
import com.example.service.BluetoothSentryScanner
import com.example.service.NetworkAccessEnforcer
import com.example.service.RogueApSentryEngine
import com.example.service.WifiScannerService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

class WifiRepository(
    private val scannerService: WifiScannerService,
    private val btSentryScanner: BluetoothSentryScanner,
    private val database: AppDatabase,
    private val geminiService: GeminiService,
    private val networkAccessEnforcer: NetworkAccessEnforcer? = null
) {
    val knownDevicesFlow: Flow<List<NetworkDeviceEntity>> = database.networkDeviceDao().getAllDevices()
    val whitelistedDevicesFlow: Flow<List<NetworkDeviceEntity>> = database.networkDeviceDao().getWhitelistedDevices()
    val whitelistedCountFlow: Flow<Int> = database.networkDeviceDao().getWhitelistedCount()
    val signalLogsFlow: Flow<List<SignalLogEntity>> = database.signalLogDao().getAllSignalLogs()
    val securityAlertsFlow: Flow<List<SecurityAlertEntity>> = database.securityAlertDao().getAllAlerts()
    val unacknowledgedAlertsCount: Flow<Int> = database.securityAlertDao().getUnacknowledgedCount()
    val trustedGatewaysFlow: Flow<List<TrustedGateway>> = database.trustedGatewayDao().getAllTrustedGateways()
    val antiFraudIncidentsFlow: Flow<List<AntiFraudIncidentEntity>> = database.antiFraudDao().getAllIncidents()
    val aiAgentUiState: StateFlow<AiAgentUiState> = geminiService.agentUiState

    fun antiFraudDao() = database.antiFraudDao()
    val primaryTrustedGatewayFlow: Flow<TrustedGateway?> = database.trustedGatewayDao().getPrimaryGateway()

    // Historical Network Connection & Threat Sentry Flows
    val connectionHistoryFlow: Flow<List<NetworkConnectionHistoryEntity>> = database.networkConnectionHistoryDao().getAllConnectionHistory()
    val connectionCountFlow: Flow<Int> = database.networkConnectionHistoryDao().getConnectionCount()
    val detectedThreatsFlow: Flow<List<DetectedThreatEntity>> = database.detectedThreatDao().getAllThreats()
    val activeThreatsFlow: Flow<List<DetectedThreatEntity>> = database.detectedThreatDao().getActiveThreats()
    val activeThreatCountFlow: Flow<Int> = database.detectedThreatDao().getActiveThreatCount()

    val perimeterBtDevices: StateFlow<List<BtPerimeterDevice>> = btSentryScanner.perimeterDevices
    val isBtScanning: StateFlow<Boolean> = btSentryScanner.isScanning

    fun getLiveWifiState(): WifiConnectionState {
        return scannerService.getCurrentWifiState()
    }

    suspend fun getNearbyAccessPoints(): List<NearbyAccessPoint> {
        return scannerService.scanNearbyAccessPoints()
    }

    suspend fun discoverNetworkDevices(currentIp: String): List<DiscoveredDevice> {
        val known = knownDevicesFlow.first()
        val authorizedMacs = known.filter { it.isAuthorized }.map { it.macAddress.uppercase() }.toSet()
        val blockedMacs = known.filter { it.isBlocked }.map { it.macAddress.uppercase() }.toSet()

        // Synchronize firewall ACL enforcer with active blocked/quarantined devices
        networkAccessEnforcer?.syncBlockedDevices(
            blockedMacs,
            known.associate { it.macAddress.uppercase() to it.ipAddress }
        )

        val scanned = scannerService.discoverSubnetDevices(currentIp, authorizedMacs, blockedMacs)
        val subnetBase = currentIp.substringBeforeLast(".")
        val expectedGatewayIp = "$subnetBase.1"
        val expectedGatewayMac = scanned.find { it.isGateway }?.macAddress ?: "00:1A:2B:3C:4D:01"

        // Enforce Zero-Tolerance Duplication Guard (Gateways, Subnets, IPs, MACs)
        val (dedupedScanned, duplicationViolations) = com.example.service.ZeroToleranceDuplicationGuard.enforceZeroDuplication(
            devices = scanned,
            expectedSubnetBase = subnetBase,
            primaryGatewayIp = expectedGatewayIp,
            primaryGatewayMac = expectedGatewayMac
        )

        // Generate critical alerts for any duplication violations
        for (violation in duplicationViolations) {
            database.securityAlertDao().insert(
                SecurityAlertEntity(
                    title = when (violation.violationType) {
                        com.example.data.model.DuplicationViolationType.ROGUE_GATEWAY -> "Zero-Tolerance: Rogue Gateway Duplication Detected"
                        com.example.data.model.DuplicationViolationType.DUPLICATE_IP -> "Zero-Tolerance: IP Duplication / ARP Poisoning Alert"
                        com.example.data.model.DuplicationViolationType.DUPLICATE_MAC -> "Zero-Tolerance: MAC Clone Intrusion Detected"
                        com.example.data.model.DuplicationViolationType.ALIEN_SUBNET -> "Zero-Tolerance: Alien Subnet Boundary Violation"
                    },
                    description = violation.conflictingDetail,
                    deviceIp = violation.ip,
                    deviceMac = violation.macAddress,
                    severity = "CRITICAL",
                    confidencePercent = 100
                )
            )
        }

        // Store or update devices in Room
        val enriched = dedupedScanned.map { dev ->
            val existing = database.networkDeviceDao().getDeviceByMac(dev.macAddress)
            val isAuth = existing?.isAuthorized ?: dev.isAuthorized
            val isBlocked = existing?.isBlocked ?: dev.isBlocked || blockedMacs.contains(dev.macAddress.uppercase())
            val customName = existing?.customName?.takeIf { it.isNotBlank() } ?: dev.customName

            database.networkDeviceDao().insertOrUpdate(
                NetworkDeviceEntity(
                    macAddress = dev.macAddress,
                    ipAddress = dev.ip,
                    vendor = dev.vendor,
                    customName = customName,
                    isAuthorized = isAuth,
                    isBlocked = isBlocked,
                    firstSeen = existing?.firstSeen ?: System.currentTimeMillis(),
                    lastSeen = System.currentTimeMillis()
                )
            )

            // Check if device is unauthorized and generate security alert if not recognized
            if (!isAuth && !dev.isSelf && !dev.isGateway && !dev.isFalsePositiveSuppressed) {
                // Raise alert if it's new and not an unresolvable SELinux ARP-fallback placeholder
                val isSyntheticFallback = MacSanitizer.isPlaceholderOrPrivacyMac(dev.macAddress)
                if (existing == null && !isSyntheticFallback) {
                    val isRandom = dev.isRandomizedMac
                    database.securityAlertDao().insert(
                        SecurityAlertEntity(
                            title = if (isRandom) "Unverified Host (Private MAC)" else "Zero-Tolerance: Unauthorized Host",
                            description = if (isRandom) {
                                "Host at ${dev.ip} (${dev.macAddress}) [${dev.vendor}] is using Private Wi-Fi MAC randomization. Zero-FP engine recommends fingerprint authorization."
                            } else {
                                "Zero-Tolerance alert: Intruder host detected at ${dev.ip} (${dev.macAddress}) [${dev.vendor}]. Unverified on subnet."
                            },
                            deviceIp = dev.ip,
                            deviceMac = dev.macAddress,
                            severity = if (isRandom) "WARNING" else "CRITICAL",
                            confidencePercent = dev.confidencePercent
                        )
                    )
                }
            }

            dev.copy(
                isAuthorized = isAuth && !isBlocked,
                isBlocked = isBlocked,
                responseTimeMs = if (isBlocked) 0L else dev.responseTimeMs,
                corroborationVector = if (isBlocked) "Quarantine Policy Recorded • Enforcement Unavailable" else dev.corroborationVector,
                customName = customName,
                threatLevel = when {
                    isBlocked -> ThreatLevel.UNAUTHORIZED_INTRUDER
                    isAuth -> ThreatLevel.SAFE
                    else -> ThreatLevel.UNAUTHORIZED_INTRUDER
                }
            )
        }

        return enriched
    }

    suspend fun setDeviceAuthorized(mac: String, authorized: Boolean) {
        database.networkDeviceDao().setAuthorized(mac, authorized)
        if (authorized) {
            networkAccessEnforcer?.unblockDeviceNetworkAccess(mac)
        }
    }

    suspend fun setDeviceBlocked(mac: String, blocked: Boolean) {
        database.networkDeviceDao().setBlocked(mac, blocked)
        if (blocked) {
            networkAccessEnforcer?.blockDeviceNetworkAccess(mac)
        } else {
            networkAccessEnforcer?.unblockDeviceNetworkAccess(mac)
        }
    }

    suspend fun markAlertFalsePositive(alertId: Long, deviceMac: String) {
        database.securityAlertDao().markFalsePositive(alertId)
        database.networkDeviceDao().setAuthorized(deviceMac, true)
    }

    suspend fun suppressDeviceAsFalsePositive(mac: String) {
        database.securityAlertDao().markFalsePositiveByMac(mac)
        database.networkDeviceDao().setAuthorized(mac, true)
    }

    suspend fun addDeviceToWhitelist(device: DiscoveredDevice) {
        val existing = database.networkDeviceDao().getDeviceByMac(device.macAddress)
        val entity = existing?.copy(isAuthorized = true, isBlocked = false)
            ?: NetworkDeviceEntity(
                macAddress = device.macAddress,
                ipAddress = device.ip,
                vendor = device.vendor,
                customName = device.customName,
                isAuthorized = true,
                isBlocked = false
            )
        database.networkDeviceDao().insertOrUpdate(entity)
        networkAccessEnforcer?.unblockDeviceNetworkAccess(device.macAddress)
    }

    suspend fun removeDeviceFromWhitelist(mac: String) {
        database.networkDeviceDao().setAuthorized(mac, false)
    }

    suspend fun getWhitelistedDevicesList(): List<NetworkDeviceEntity> {
        return database.networkDeviceDao().getWhitelistedDevicesList()
    }

    suspend fun recordSecurityAlert(
        title: String,
        description: String,
        deviceIp: String,
        deviceMac: String,
        severity: String = "CRITICAL",
        confidencePercent: Int = 99
    ) {
        val safeTitle = MacSanitizer.sanitizeTelecomPii(title)
        val safeDescription = MacSanitizer.sanitizeTelecomPii(description)
        database.securityAlertDao().insert(
            SecurityAlertEntity(
                title = safeTitle,
                description = safeDescription,
                deviceIp = deviceIp,
                deviceMac = deviceMac,
                severity = severity,
                confidencePercent = confidencePercent
            )
        )
    }

    fun toggleBtTrust(address: String) {
        btSentryScanner.toggleTrustDevice(address)
    }

    fun dismissBtFalsePositive(address: String) {
        btSentryScanner.dismissBtFalsePositive(address)
    }

    suspend fun setDeviceCustomName(mac: String, name: String) {
        database.networkDeviceDao().setCustomName(mac, name)
    }

    suspend fun deleteDevice(mac: String) {
        database.networkDeviceDao().deleteDevice(mac)
    }

    suspend fun logSignalSample(locationName: String, state: WifiConnectionState) {
        database.signalLogDao().insert(
            SignalLogEntity(
                locationName = locationName,
                rssiDbm = state.rssi,
                speedMbps = state.linkSpeedMbps,
                frequencyMhz = state.frequencyMhz,
                channel = state.channel
            )
        )
    }

    suspend fun clearSignalLogs() {
        database.signalLogDao().clearAll()
    }

    suspend fun deleteSignalLog(id: Long) {
        database.signalLogDao().delete(id)
    }

    suspend fun acknowledgeAlert(id: Long) {
        database.securityAlertDao().acknowledgeAlert(id)
    }

    suspend fun acknowledgeAllAlerts() {
        database.securityAlertDao().acknowledgeAll()
    }

    suspend fun clearAlerts() {
        database.securityAlertDao().clearAll()
    }

    suspend fun generateAiOptimization(
        state: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        accessPoints: List<NearbyAccessPoint>,
        rogueApReport: RogueApAuditReport? = null,
        antiFraudSummary: AntiFraudPostureSummary? = null,
        simGuardState: SimGuardUiState? = null,
        btFlaggedCount: Int = 0,
        forceRefresh: Boolean = false
    ): AiOptimizationReport {
        return geminiService.analyzeWifiAndOptimize(
            telemetry = state,
            devices = devices,
            accessPoints = accessPoints,
            rogueApReport = rogueApReport,
            antiFraudSummary = antiFraudSummary,
            simGuardState = simGuardState,
            btFlaggedCount = btFlaggedCount,
            forceRefresh = forceRefresh
        )
    }

    fun auditRogueAccessPoints(
        state: WifiConnectionState,
        accessPoints: List<NearbyAccessPoint>,
        whitelistedBssids: Set<String> = emptySet()
    ): RogueApAuditReport {
        return RogueApSentryEngine.auditAccessPoints(state, accessPoints, whitelistedBssids)
    }

    suspend fun askAiAdvisor(
        prompt: String,
        state: WifiConnectionState,
        devices: List<DiscoveredDevice>,
        antiFraudSummary: AntiFraudPostureSummary? = null,
        simGuardState: SimGuardUiState? = null,
        onChunk: ((String) -> Unit)? = null
    ): String {
        return geminiService.askAdvisor(
            userQuestion = prompt,
            telemetry = state,
            devices = devices,
            antiFraudSummary = antiFraudSummary,
            simGuardState = simGuardState,
            onChunk = onChunk
        )
    }

    fun clearAiChatSession() {
        geminiService.clearChatSession()
    }

    suspend fun analyzeUrlFraudWithAi(result: WebUrlFraudResult): String? {
        return geminiService.analyzeUrlFraudWithAi(result)
    }

    suspend fun generateNetworkHardeningRecommendations(
        unknownDevices: List<DiscoveredDevice>,
        state: WifiConnectionState,
        forceRefresh: Boolean = false
    ): List<NetworkHardeningRecommendation> {
        return geminiService.generateNetworkHardeningRecommendations(unknownDevices, state, forceRefresh)
    }

    suspend fun analyzeNetworkRiskScore(
        state: WifiConnectionState,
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
    ): NetworkRiskAssessment {
        return geminiService.analyzeCurrentNetworkRiskScore(
            telemetry = state,
            devices = devices,
            unauthorizedCount = unauthorizedCount,
            quarantinedCount = quarantinedCount,
            unethicalCount = unethicalCount,
            gatewaysCount = gatewaysCount,
            hasRogueGateway = hasRogueGateway,
            hasArpSpoofing = hasArpSpoofing,
            rogueApReport = rogueApReport,
            antiFraudSummary = antiFraudSummary,
            simGuardState = simGuardState,
            forceRefresh = forceRefresh
        )
    }

    suspend fun auditUnethicalBehaviors(
        devices: List<DiscoveredDevice>,
        state: WifiConnectionState
    ): List<UnethicalDevice> {
        return geminiService.auditUnethicalBehaviors(devices, state)
    }

    fun startBtPerimeterScan(onThreat: (BtPerimeterDevice) -> Unit) {
        btSentryScanner.startPerimeterScan(onThreat)
    }

    fun stopBtPerimeterScan() {
        btSentryScanner.stopPerimeterScan()
    }

    fun toggleBtQuarantine(address: String) {
        btSentryScanner.toggleQuarantine(address)
    }

    fun injectSimulatedBtThreat(name: String, type: BtDeviceType, rssi: Int = -52): BtPerimeterDevice {
        return btSentryScanner.injectSimulatedThreat(name, type, rssi)
    }

    suspend fun recordBtIntrusionAlert(device: BtPerimeterDevice) {
        database.securityAlertDao().insert(
            SecurityAlertEntity(
                title = "ZERO-TOLERANCE: Bluetooth Device Detected",
                description = "Rogue BT Peripheral [${device.name}] detected at ${device.rssi} dBm (${device.proximity}) [MAC: ${device.address}]",
                deviceIp = "BLE Perimeter",
                deviceMac = device.address,
                severity = "CRITICAL"
            )
        )
    }

    suspend fun recordGatewayTransitionAlert(event: GatewayTransitionEvent) {
        database.securityAlertDao().insert(
            SecurityAlertEntity(
                title = "GATEWAY SHIFT: ${event.switchType.label}",
                description = event.details,
                deviceIp = event.newGatewayIp,
                deviceMac = event.newGatewayMac,
                severity = event.severity
            )
        )
    }

    suspend fun recordDuplicationAlert(title: String, description: String, ip: String, mac: String) {
        database.securityAlertDao().insert(
            SecurityAlertEntity(
                title = title,
                description = description,
                deviceIp = ip,
                deviceMac = mac,
                severity = "CRITICAL",
                confidencePercent = 100
            )
        )
    }

    suspend fun getRecentSecurityAlertsList(limit: Int = 20): List<SecurityAlertEntity> {
        return database.securityAlertDao().getRecentAlertsList(limit)
    }

    suspend fun saveTrustedGateway(gateway: TrustedGateway) {
        database.trustedGatewayDao().insertOrUpdate(gateway)
    }

    suspend fun setPrimaryTrustedGateway(gatewayIp: String) {
        database.trustedGatewayDao().setAsPrimary(gatewayIp)
    }

    suspend fun deleteTrustedGateway(gatewayIp: String) {
        database.trustedGatewayDao().deleteGateway(gatewayIp)
    }

    suspend fun getTrustedGateway(gatewayIp: String): TrustedGateway? {
        return database.trustedGatewayDao().getGatewayByIp(gatewayIp)
    }

    suspend fun updateGatewayLastSeen(gatewayIp: String) {
        database.trustedGatewayDao().updateLastSeen(gatewayIp)
    }

    suspend fun getAllTrustedGatewaysList(): List<TrustedGateway> {
        return database.trustedGatewayDao().getAllTrustedGateways().first()
    }

    // --- Historical Network Connection Operations (POTRAZ CDPA [Chapter 12:07] Compliant) ---

    suspend fun recordConnectionSession(
        ssid: String,
        bssid: String,
        gatewayIp: String,
        gatewayMac: String,
        localIp: String,
        frequencyMhz: Int,
        channel: Int,
        securityType: String,
        rssiDbm: Int,
        linkSpeedMbps: Int,
        safetyScore: Int = 100,
        isCaptivePortal: Boolean = false,
        dnsServers: String = "",
        isVpnActive: Boolean = false,
        notes: String = ""
    ): Long {
        val pseudonym = MacSanitizer.hashIdentifier("$bssid:$ssid")
        val entity = NetworkConnectionHistoryEntity(
            ssid = ssid,
            bssid = bssid,
            gatewayIp = gatewayIp,
            gatewayMac = gatewayMac,
            localIp = localIp,
            frequencyMhz = frequencyMhz,
            channel = channel,
            securityType = securityType,
            rssiDbm = rssiDbm,
            linkSpeedMbps = linkSpeedMbps,
            connectedTimestamp = System.currentTimeMillis(),
            safetyScore = safetyScore,
            pseudonymHash = pseudonym,
            isCaptivePortal = isCaptivePortal,
            dnsServers = dnsServers,
            isVpnActive = isVpnActive,
            notes = notes
        )
        return database.networkConnectionHistoryDao().insert(entity)
    }

    suspend fun insertConnectionHistory(entity: NetworkConnectionHistoryEntity): Long {
        return database.networkConnectionHistoryDao().insert(entity)
    }

    suspend fun closeConnectionSession(id: Long, disconnectedTimestamp: Long = System.currentTimeMillis(), durationSeconds: Long) {
        database.networkConnectionHistoryDao().closeSession(id, disconnectedTimestamp, durationSeconds)
    }

    suspend fun updateConnectionSafetyScore(id: Long, score: Int) {
        database.networkConnectionHistoryDao().updateSafetyScore(id, score)
    }

    suspend fun getRecentConnections(limit: Int = 20): List<NetworkConnectionHistoryEntity> {
        return database.networkConnectionHistoryDao().getRecentConnections(limit)
    }

    suspend fun getActiveConnection(): NetworkConnectionHistoryEntity? {
        return database.networkConnectionHistoryDao().getActiveConnection()
    }

    suspend fun getConnectionById(id: Long): NetworkConnectionHistoryEntity? {
        return database.networkConnectionHistoryDao().getConnectionById(id)
    }

    suspend fun deleteConnectionHistoryById(id: Long) {
        database.networkConnectionHistoryDao().deleteById(id)
    }

    suspend fun pruneOldConnectionHistory(cutoffTimestamp: Long): Int {
        return database.networkConnectionHistoryDao().deleteOlderThan(cutoffTimestamp)
    }

    suspend fun clearAllConnectionHistory() {
        database.networkConnectionHistoryDao().clearAll()
    }

    // --- Detected Threats Operations (Statutory POTRAZ Minimization) ---

    suspend fun recordDetectedThreat(
        threatType: String,
        severity: String,
        title: String,
        description: String,
        sourceIp: String,
        sourceMac: String,
        targetSsid: String = "",
        targetBssid: String = "",
        channel: Int = 0,
        rssiDbm: Int = 0,
        mitigationAction: String = "",
        confidencePercent: Int = 95
    ): Long {
        val pseudonym = MacSanitizer.hashIdentifier(sourceMac)
        val threat = DetectedThreatEntity(
            threatType = threatType,
            severity = severity,
            title = title,
            description = description,
            sourceIp = sourceIp,
            sourceMac = sourceMac,
            pseudonymHash = pseudonym,
            targetSsid = targetSsid,
            targetBssid = targetBssid,
            channel = channel,
            rssiDbm = rssiDbm,
            mitigationAction = mitigationAction,
            isMitigated = false,
            isFalsePositive = false,
            timestamp = System.currentTimeMillis(),
            confidencePercent = confidencePercent
        )
        return database.detectedThreatDao().insert(threat)
    }

    suspend fun insertDetectedThreat(threat: DetectedThreatEntity): Long {
        return database.detectedThreatDao().insert(threat)
    }

    suspend fun mitigateThreat(threatId: Long, mitigationAction: String) {
        database.detectedThreatDao().updateMitigation(threatId, isMitigated = true, mitigationAction = mitigationAction)
    }

    suspend fun markThreatFalsePositive(threatId: Long) {
        database.detectedThreatDao().markFalsePositive(threatId)
    }

    suspend fun markThreatFalsePositiveByMac(sourceMac: String) {
        database.detectedThreatDao().markFalsePositiveByMac(sourceMac)
    }

    suspend fun getThreatById(id: Long): DetectedThreatEntity? {
        return database.detectedThreatDao().getThreatById(id)
    }

    suspend fun getRecentThreats(limit: Int = 20): List<DetectedThreatEntity> {
        return database.detectedThreatDao().getRecentThreatsList(limit)
    }

    suspend fun pruneOldThreats(cutoffTimestamp: Long): Int {
        return database.detectedThreatDao().deleteOlderThan(cutoffTimestamp)
    }

    suspend fun clearAllDetectedThreats() {
        database.detectedThreatDao().clearAll()
    }
}
