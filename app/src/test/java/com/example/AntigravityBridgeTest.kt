package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AntigravityBridgeConfig
import com.example.service.AntigravityBridgeManager
import com.example.service.LinuxSentryManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AntigravityBridgeTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AntigravityBridgeManager.resetForTesting()
        AntigravityBridgeManager.init(context)
    }

    @Test
    fun testCloudProjectIdValidationAndPersistence() {
        assertTrue(AntigravityBridgeConfig.isValidGcpProjectId("gen-lang-client-0123456789"))
        assertTrue(AntigravityBridgeConfig.isValidGcpProjectId("gois-sentinel-prod"))
        assertFalse(AntigravityBridgeConfig.isValidGcpProjectId("123-starts-with-digit"))
        assertFalse(AntigravityBridgeConfig.isValidGcpProjectId("bad"))

        AntigravityBridgeManager.updateCloudProjectConfig(
            projectId = "gen-lang-client-0987654321",
            operatorEmail = "libertykondo9836@gmail.com"
        )

        val cfg = AntigravityBridgeManager.config.value
        assertTrue(cfg.isProjectConfigured)
        assertEquals("gen-lang-client-0987654321", cfg.gcpProjectId)

        val gcloudScript = AntigravityBridgeManager.buildGcloudLoginScript()
        assertTrue(gcloudScript.contains("cloudaicompanion.googleapis.com"))
        assertTrue(gcloudScript.contains("gen-lang-client-0987654321"))

        val mcpJson = JSONObject(AntigravityBridgeManager.buildMcpConfigJson("192.168.1.229"))
        val server = mcpJson.getJSONObject("mcpServers").getJSONObject("wifi-sentinel-soc")
        assertEquals("python3", server.getString("command"))
        assertEquals("192.168.1.229", server.getJSONObject("env").getString("SENTINEL_HUB_HOST"))
        assertEquals("gen-lang-client-0987654321", server.getJSONObject("env").getString("GOOGLE_CLOUD_PROJECT"))
    }

    @Test
    fun testPotrazSanitizedContextMasksHardwareMacs() = runBlocking {
        AntigravityBridgeManager.setPotrazStrictRedaction(true)
        val rawJson = AntigravityBridgeManager.buildSanitizedContextJson("192.168.1.190")
        val parsed = JSONObject(rawJson)

        assertEquals("BENEDICTUS", parsed.getString("status"))
        assertEquals("STRICT_SHA256_PSEUDONYMIZED", parsed.getString("potrazCompliance"))

        val nodes = parsed.getJSONArray("linuxClusterNodes")
        assertTrue(nodes.length() >= 1)
        val firstNode = nodes.getJSONObject(0)
        assertTrue(firstNode.getString("mac").contains("**:**:**"))
        assertEquals(64, firstNode.getString("pseudonymHash").length)
    }

    @Test
    fun testIdempotentAntigravityMcpActions() = runBlocking {
        val pingResp = JSONObject(
            AntigravityBridgeManager.handleAntigravityActionJson("""{"action":"PING_HANDSHAKE"}""", "127.0.0.1")
        )
        assertTrue(pingResp.getBoolean("accepted"))
        assertTrue(AntigravityBridgeManager.config.value.isHandshakeVerified)

        // Ensure NODE-PERGAMUS-DESKTOP starts unisolated for deterministic test
        val initialNode = LinuxSentryManager.linuxNodes.value.first { it.nodeId == "NODE-PERGAMUS-DESKTOP" }
        if (initialNode.isIsolated) {
            LinuxSentryManager.toggleIsolateNode("NODE-PERGAMUS-DESKTOP")
        }

        // First ISOLATE_NODE mutates state to isolated
        val firstIsolate = JSONObject(
            AntigravityBridgeManager.handleAntigravityActionJson(
                """{"action":"ISOLATE_NODE","targetId":"NODE-PERGAMUS-DESKTOP"}""",
                "192.168.1.190"
            )
        )
        assertTrue(firstIsolate.getBoolean("accepted"))
        assertTrue(firstIsolate.getBoolean("isolated"))
        assertTrue(firstIsolate.getBoolean("stateChanged"))

        // Second identical ISOLATE_NODE satisfies f(f(x)) = f(x) (remains isolated, stateChanged = false)
        val secondIsolate = JSONObject(
            AntigravityBridgeManager.handleAntigravityActionJson(
                """{"action":"ISOLATE_NODE","targetId":"NODE-PERGAMUS-DESKTOP"}""",
                "192.168.1.190"
            )
        )
        assertTrue(secondIsolate.getBoolean("accepted"))
        assertTrue(secondIsolate.getBoolean("isolated"))
        assertFalse(secondIsolate.getBoolean("stateChanged"))

        val finalNode = LinuxSentryManager.linuxNodes.value.first { it.nodeId == "NODE-PERGAMUS-DESKTOP" }
        assertTrue(finalNode.isIsolated)

        // Restore default unisolated state
        LinuxSentryManager.toggleIsolateNode("NODE-PERGAMUS-DESKTOP")
    }
}
