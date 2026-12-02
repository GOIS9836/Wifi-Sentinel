---
description: Run the full WiFi Sentinel SOC Python harness, MCP server self-check, and Android Robolectric unit test suite.
---

# Verify WiFi Sentinel (`/verify-sentinel`)

Execute the following steps in order and report pass/fail status and drift metrics:

1. **Run the 36-suite SOC Sanitizer & Idempotency Harness:**
   ```bash
   python3 run_mac_sanitizer_test.py
   ```
   Confirm `36 passed, 0 failed` and `0.00% Drift`.

2. **Run the Antigravity MCP Server Self-Test:**
   ```bash
   python3 sentinel_mcp_server.py --self-test
   ```
   Confirm MCP `initialize`, `tools/list`, and `tools/call` succeed cleanly.

3. **Run Android JVM & Robolectric Unit Tests:**
   ```bash
   gradle :app:testDebugUnitTest
   ```
   *(If `gradle` is not on `PATH` on a local Linux desktop, run `./gradlew :app:testDebugUnitTest`.)*
