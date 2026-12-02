---
description: Authenticate Google Cloud Project for Antigravity and verify connectivity to the WiFi Sentinel Hub (:8721).
---

# Sync WiFi Sentinel Hub & Antigravity Cloud Project (`/sync-sentinel-hub`)

1. **Check Active Google Cloud Project & Companion API (for Antigravity Login):**
   ```bash
   gcloud config get-value account
   gcloud projects list --format="table(projectId, name, projectNumber)"
   ```
   If `cloudaicompanion.googleapis.com` is not yet enabled on your target `<PROJECT_ID>`, enable it:
   ```bash
   gcloud config set project <PROJECT_ID>
   gcloud services enable cloudaicompanion.googleapis.com --project=<PROJECT_ID>
   ```

2. **Verify Android / Linux WiFi Sentinel Hub Reachability (`:8721`):**
   Set `SENTINEL_HUB_HOST` (defaults to `127.0.0.1`, or set to your Android device LAN IP such as `192.168.1.229`):
   ```bash
   curl -s http://${SENTINEL_HUB_HOST:-127.0.0.1}:8721/api/v1/antigravity/status
   ```

3. **Query POTRAZ-Sanitized Security Context via MCP Server:**
   ```bash
   python3 sentinel_mcp_server.py --dump-context
   ```
