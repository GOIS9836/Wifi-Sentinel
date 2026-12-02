package com.example.data.model

data class AntigravityBridgeConfig(
    val gcpProjectId: String = "",
    val operatorEmail: String = "libertykondo9836@gmail.com",
    val hubHost: String = "127.0.0.1",
    val hubPort: Int = 8721,
    val potrazStrictRedaction: Boolean = true,
    val isHandshakeVerified: Boolean = false,
    val lastHandshakeEpochMs: Long = 0L,
    val mcpRequestsServed: Int = 0
) {
    val isProjectConfigured: Boolean
        get() = isValidGcpProjectId(gcpProjectId)

    companion object {
        private val GCP_PROJECT_ID_REGEX = Regex("^[a-z][a-z0-9-]{4,28}[a-z0-9]$")

        fun isValidGcpProjectId(projectId: String): Boolean {
            return GCP_PROJECT_ID_REGEX.matches(projectId.trim())
        }
    }
}

data class AntigravitySessionEvent(
    val eventId: String,
    val methodOrTool: String,
    val clientAddress: String,
    val status: String,
    val summary: String,
    val timestamp: Long = System.currentTimeMillis()
)
