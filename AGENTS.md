# WiFi Sentinel — Antigravity Agent Workspace Guide

**Organization:** Global Opifex Innovative Solutions (GOIS)  
**Lead Architect:** Liberty Tendai Kondo (`GOIS9836` • `libertykondo9836@gmail.com`)  
**Cluster Node:** `Nodes-Pergamus`  
**Android Application ID:** `com.aistudio.wifimanager.sentinel`  

---

## 1. Core Architectural & Governance Invariants

1. **POTRAZ CDPA [Chapter 12:07] Data Minimization (Mandatory):**
   - Never persist or transmit raw subscriber PII (`+263...` MSISDN, `89263...` ICCID, `648...` IMSI) in cleartext logs, JSON exports, or MCP payloads.
   - Always compute deterministic salted SHA-256 pseudonym hashes via `MacSanitizer.hashIdentifier(...)` (Kotlin) or `hash_identifier(...)` (Python) alongside network entity records.
2. **Mathematical Idempotency ($f(f(x)) = f(x)$ | 0.00% Drift):**
   - Device ingestion, quarantine toggling, gateway whitelisting, and firewall synchronization must produce identical system states when applied repeatedly.
3. **False-Positive Suppression on Non-Root Android:**
   - Treat placeholder/privacy MACs (`02:00:00:00:00:00`, `00:00:00:00:00:00`, `--`, `INCOMPLETE`) as unresolvable rather than duplicate-MAC clone attacks.
   - Distinguish IEEE 802 Locally Administered Addresses (LAA bit `0x02` on first octet) from hardware OUI spoofing.

---

## 2. Stack & Key Modules

- **Android App (`app/src/main/java/com/example/`):**
  - **UI:** Jetpack Compose + Material 3 (`WorkspaceClusterScreen.kt`, `AntigravityBridgeTab.kt`, `LinuxDesktopSentryTab.kt`, `SecurityScreen.kt`).
  - **Persistence (Room v5):** `AppDatabase.kt`, `Entities.kt` (`NetworkDeviceEntity`, `SignalLogEntity`, `SecurityAlertEntity`, `NetworkConnectionHistoryEntity`, `DetectedThreatEntity`), `TrustedGateway.kt`, and `Daos.kt`.
  - **Security & Sanitization:** `MacSanitizer.kt`, `RogueApSentryEngine.kt`, `ZeroToleranceDuplicationGuard.kt`.
  - **Hub & Antigravity Bridge (`:8721`):** `LinuxSentryHubServer.kt`, `LinuxSentryManager.kt`, `AntigravityBridgeManager.kt`.
- **Linux Desktop & MCP Tooling (Root):**
  - `wifi_sentinel_desktop.py` — Standalone Linux Tkinter/CLI WiFi Sentinel defender.
  - `sentinel_mcp_server.py` — Model Context Protocol (MCP) JSON-RPC 2.0 `stdio` server for Google Antigravity IDE.
  - `run_mac_sanitizer_test.py` — 36-suite deterministic SOC test harness.

---

## 3. Build & Verification Commands

- **Run SOC Python Test Harness:**
  ```bash
  python3 run_mac_sanitizer_test.py
  ```
- **Run Android JVM & Robolectric Unit Tests:**
  - All Robolectric tests target `@Config(sdk = [36])` matching local `compileSdk = 36`.
  - In the cloud build container use `gradle :app:testDebugUnitTest`; on local Linux workstations use `./gradlew :app:testDebugUnitTest` or `gradle :app:testDebugUnitTest`.
- **Google Cloud / Antigravity Auth Quick-Check:**
  ```bash
  gcloud auth login libertykondo9836@gmail.com
  gcloud projects list --format="table(projectId, name, projectNumber)"
  gcloud services enable cloudaicompanion.googleapis.com --project=<YOUR_PROJECT_ID>
  ```
