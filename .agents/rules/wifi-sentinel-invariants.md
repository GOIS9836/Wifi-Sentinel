# WiFi Sentinel Workspace Rules (GOIS-9836)

1. **POTRAZ Chapter 12:07 Compliance:** All persistent Room entities (`NetworkConnectionHistoryEntity`, `DetectedThreatEntity`, `SentinelDeviceEntity`, `SentinelAlertEntity`) and external telemetry bridges (`LinuxSentryHubServer`, `AntigravityBridgeManager`, `sentinel_mcp_server.py`) MUST scrub Zimbabwean telecom PII (`MSISDN`, `ICCID`, `IMSI`) and attach deterministic SHA-256 pseudonym hashes via `MacSanitizer`.
2. **Idempotency Guarantee:** Every mutation in repositories, firewall syncs, and Antigravity MCP actions must satisfy $f(f(x)) = f(x)$ with `0.00%` state drift.
3. **Android Architecture:** Use Kotlin, Jetpack Compose (Material 3), `StateFlow`, and Room (`Flow<List<T>>` queries + `suspend` writes). Keep `namespace = "com.example"` and `applicationId = "com.aistudio.wifimanager.sentinel"`.
4. **Robolectric Test Alignment:** Always annotate Robolectric unit tests with `@Config(sdk = [36])` and `@RunWith(RobolectricTestRunner::class)`. Never write `androidTest` Espresso tests when JVM Robolectric tests cover the journey.
5. **Secrets & Credentials:** Never hardcode API keys or tokens in source files or Gradle scripts; read runtime secrets via `BuildConfig` / `.env` or local `SharedPreferences` / environment variables.
