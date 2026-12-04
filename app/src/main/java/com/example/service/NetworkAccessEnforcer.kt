package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Action applied to network packets matching an ACL rule.
 */
enum class AclAction {
    DROP,
    REJECT
}

/**
 * Precise status of network enforcement for a policy or ACL rule.
 *
 * - [NOT_REQUESTED]: No enforcement action was requested.
 * - [REQUESTED]: An enforcement provider received the request.
 * - [ENFORCED]: The provider reports that it applied the restriction.
 * - [VERIFIED]: Independent verification confirms the restriction.
 * - [FAILED]: The enforcement attempt failed.
 * - [UNAVAILABLE]: No compatible enforcement mechanism exists.
 * - [SIMULATED]: A demonstration or test operation was performed.
 */
enum class EnforcementStatus {
    NOT_REQUESTED,
    REQUESTED,
    ENFORCED,
    VERIFIED,
    FAILED,
    UNAVAILABLE,
    SIMULATED;

    fun displayLabel(): String = when (this) {
        NOT_REQUESTED -> "Not Requested"
        REQUESTED -> "Enforcement Requested"
        ENFORCED -> "Enforced"
        VERIFIED -> "Verified Enforced"
        FAILED -> "Enforcement Failed"
        UNAVAILABLE -> "Policy Recorded (Enforcement Unavailable)"
        SIMULATED -> "Simulated"
    }
}

/**
 * Data class representing a concrete firewall / router ACL rule generated to sever
 * network access for a blocked or quarantined device.
 */
data class FirewallAclRule(
    val id: String,
    val targetMac: String,
    val targetIp: String,
    val action: AclAction = AclAction.DROP,
    val chain: String = "FORWARD",
    val iptablesCommand: String,
    val arptablesCommand: String,
    val description: String,
    val packetsDropped: Long = 0L,
    val bytesBlocked: Long = 0L,
    val enforcementStatus: EnforcementStatus = EnforcementStatus.NOT_REQUESTED,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Result of testing or simulating a packet transmission through the firewall enforcer.
 */
data class PacketTransmissionResult(
    val sourceMac: String,
    val sourceIp: String,
    val destination: String,
    val isPermitted: Boolean,
    val matchedRule: FirewallAclRule? = null,
    val reason: String
)

/**
 * Records local policy decisions only. An Android app cannot install router or kernel firewall
 * rules for other Wi-Fi clients without privileged system/root access. Status is intentionally
 * reported as not enforced; use an authenticated router integration to apply network ACLs.
 */
class NetworkAccessEnforcer {
    private val _activeRules = MutableStateFlow<List<FirewallAclRule>>(emptyList())
    val activeRules: StateFlow<List<FirewallAclRule>> = _activeRules.asStateFlow()

    // Thread-safe map of blocked MAC (uppercase) -> Rule
    private val blockedMacsMap = ConcurrentHashMap<String, FirewallAclRule>()

    /**
     * Checks whether a device identified by [mac] or [ip] is allowed network access.
     * Returns `false` if the device is blocked or quarantined.
     */
    fun isNetworkAccessAllowed(mac: String, ip: String = ""): Boolean {
        // This is a policy classification only; it cannot determine actual network reachability.
        return !blockedMacsMap.containsKey(mac.uppercase().trim()) &&
            _activeRules.value.none { it.targetIp.isNotBlank() && it.targetIp == ip }
    }

    /**
     * Records a local quarantine decision. This does not change network traffic.
     */
    fun blockDeviceNetworkAccess(mac: String, ip: String = "", vendor: String = "Host") {
        val normalizedMac = mac.uppercase().trim()
        val ruleId = "ACL_DROP_${normalizedMac.replace(":", "")}"

        val iptablesCmd = ""
        val arptablesCmd = ""

        val rule = FirewallAclRule(
            id = ruleId,
            targetMac = normalizedMac,
            targetIp = ip,
            action = AclAction.DROP,
            chain = "FORWARD",
            iptablesCommand = iptablesCmd,
            arptablesCommand = arptablesCmd,
            description = "Quarantine recorded for $vendor ($normalizedMac / $ip); router enforcement unavailable",
            enforcementStatus = EnforcementStatus.UNAVAILABLE
        )

        blockedMacsMap[normalizedMac] = rule
        updateRulesFlow()
    }

    /**
     * Records a quarantine decision. No deauthentication, ARP eviction, or network ACL is applied.
     */
    fun severAndEvictFromNetwork(mac: String, ip: String = "", vendor: String = "Quarantined Host"): FirewallAclRule {
        val normalizedMac = mac.uppercase().trim()
        val ruleId = "EVICT_DROP_${normalizedMac.replace(":", "")}"

        val iptablesCmd = ""
        val arptablesCmd = ""

        val rule = FirewallAclRule(
            id = ruleId,
            targetMac = normalizedMac,
            targetIp = ip,
            action = AclAction.DROP,
            chain = "FORWARD/INPUT/ARP",
            iptablesCommand = iptablesCmd,
            arptablesCommand = arptablesCmd,
            description = "Quarantine recorded for $vendor ($normalizedMac / $ip); router enforcement unavailable",
            enforcementStatus = EnforcementStatus.UNAVAILABLE
        )

        blockedMacsMap[normalizedMac] = rule
        updateRulesFlow()
        return rule
    }

    /**
     * Batch evicts a list of quarantined hosts from the network.
     */
    fun severAndEvictAll(devices: List<Pair<String, String>>): Int {
        var count = 0
        devices.forEach { (mac, ip) ->
            severAndEvictFromNetwork(mac, ip)
            count++
        }
        return count
    }

    /**
     * Restores network access for a device when unblocked or authorized.
     */
    fun unblockDeviceNetworkAccess(mac: String) {
        val normalizedMac = mac.uppercase().trim()
        if (blockedMacsMap.remove(normalizedMac) != null) {
            updateRulesFlow()
        }
    }

    /**
     * Records an app quarantine decision. Per-app firewall enforcement needs privileged access.
     */
    fun quarantineAppNetworkAccess(packageName: String, appName: String = packageName, uid: Int = -1): FirewallAclRule {
        val targetKey = "APP_PKG:${packageName.lowercase().trim()}"
        val ruleId = "APP_DROP_${packageName.replace(".", "_")}"
        val uidStr = if (uid > 0) uid.toString() else "pkg:$packageName"
        val iptablesCmd = ""

        val rule = FirewallAclRule(
            id = ruleId,
            targetMac = targetKey,
            targetIp = "0.0.0.0",
            action = AclAction.DROP,
            chain = "OUTPUT/INPUT (App Sandbox)",
            iptablesCommand = iptablesCmd,
            arptablesCommand = "",
            description = "Quarantine recorded for unsafe app $appName ($packageName); OS enforcement unavailable",
            enforcementStatus = EnforcementStatus.UNAVAILABLE
        )

        blockedMacsMap[targetKey] = rule
        updateRulesFlow()
        return rule
    }

    /**
     * Restores socket and network access for a quarantined application.
     */
    fun unquarantineAppNetworkAccess(packageName: String) {
        val targetKey = "APP_PKG:${packageName.lowercase().trim()}"
        if (blockedMacsMap.remove(targetKey) != null) {
            updateRulesFlow()
        }
    }

    /**
     * Synchronizes enforcer state with the given set of blocked MAC addresses.
     */
    fun syncBlockedDevices(blockedDevices: Set<String>, ipLookup: Map<String, String> = emptyMap()) {
        val normalized = blockedDevices.map { it.uppercase().trim() }.toSet()

        // Remove unblocked, while preserving permanently evicted/severed hosts and app quarantine drop rules
        val iterator = blockedMacsMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val existing = entry.key
            val rule = entry.value
            if (rule.id.startsWith("EVICT_DROP_") || rule.id.startsWith("APP_DROP_")) {
                continue
            }
            if (!normalized.contains(existing)) {
                iterator.remove()
            }
        }

        // Add newly blocked
        for (mac in normalized) {
            if (!blockedMacsMap.containsKey(mac)) {
                val ip = ipLookup[mac] ?: ""
                blockDeviceNetworkAccess(mac, ip)
            }
        }
        updateRulesFlow()
    }

    /**
     * Evaluates packet transmission against active firewall rules.
     */
    fun verifyPacketTransmission(
        sourceMac: String,
        sourceIp: String,
        destination: String = "192.168.1.1"
    ): PacketTransmissionResult {
        val normalizedMac = sourceMac.uppercase().trim()
        val rule = blockedMacsMap[normalizedMac]
        return if (rule != null) {
            PacketTransmissionResult(
                sourceMac = sourceMac,
                sourceIp = sourceIp,
                destination = destination,
                isPermitted = false,
                matchedRule = rule,
                reason = "Policy flagged this device; network enforcement is unavailable and traffic may pass."
            )
        } else {
            PacketTransmissionResult(
                sourceMac = sourceMac,
                sourceIp = sourceIp,
                destination = destination,
                isPermitted = true,
                matchedRule = null,
                reason = "No quarantine policy matched. Actual network reachability was not tested."
            )
        }
    }

    /**
     * Returns the active set of blocked MAC addresses.
     */
    fun getBlockedMacs(): Set<String> {
        return blockedMacsMap.keys.toSet()
    }

    private fun updateRulesFlow() {
        val list = blockedMacsMap.values.toList()
        _activeRules.value = list
    }

}
