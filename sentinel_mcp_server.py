#!/usr/bin/env python3
"""
=============================================================================
 GLOBAL OPIFEX • WIFI SENTINEL MCP SERVER FOR GOOGLE ANTIGRAVITY IDE
 Organization: Global Opifex Innovative Solutions (GOIS)
 Operator: Liberty Tendai Kondo (GOIS9836 • libertykondo9836@gmail.com)
 Protocol: Model Context Protocol (MCP) JSON-RPC 2.0 over stdio
 Standards: POTRAZ CDPA [Chapter 12:07] • CISSP D5/D8 • 0.00% Drift
=============================================================================
"""

import argparse
import io
import json
import os
import socket
import sys
import time
import urllib.error
import urllib.request
from typing import Any, Dict, List, Optional

# Ensure workspace root is importable regardless of current working directory
ROOT_DIR = os.path.dirname(os.path.abspath(__file__))
if ROOT_DIR not in sys.path:
    sys.path.insert(0, ROOT_DIR)

from run_mac_sanitizer_test import (
    MockIotChipsetSecurityEngine,
    SentinelTestBattery,
    hash_identifier,
    is_placeholder_mac,
    is_potraz_restricted_target,
    is_randomized_mac,
    mask_mac_address,
    sanitize_telecom_pii,
)

MCP_PROTOCOL_VERSION = "2024-11-05"
SERVER_NAME = "wifi-sentinel-soc"
SERVER_VERSION = "1.5.0"


def get_hub_base_url() -> str:
    host = os.environ.get("SENTINEL_HUB_HOST", "127.0.0.1").strip() or "127.0.0.1"
    port = os.environ.get("SENTINEL_HUB_PORT", "8721").strip() or "8721"
    return f"http://{host}:{port}"


def load_local_cluster_config() -> Dict[str, Any]:
    cfg_path = os.path.join(ROOT_DIR, "g4035_sentinel_config.json")
    if os.path.exists(cfg_path):
        try:
            with open(cfg_path, "r", encoding="utf-8") as f:
                return json.load(f)
        except Exception:
            pass
    return {}


def fetch_hub_json(path: str, method: str = "GET", payload: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    url = f"{get_hub_base_url()}{path}"
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {"Content-Type": "application/json", "X-Antigravity-Client": SERVER_NAME}
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=2.5) as resp:
        raw = resp.read().decode("utf-8")
        return json.loads(raw)


def build_sentinel_context() -> Dict[str, Any]:
    """Fetches live POTRAZ-sanitized context from the Android/Linux Hub (:8721) or local fallback."""
    try:
        live_ctx = fetch_hub_json("/api/v1/antigravity/context")
        live_ctx["source"] = "LIVE_SENTINEL_HUB"
        live_ctx["hubUrl"] = get_hub_base_url()
        return live_ctx
    except Exception as exc:
        local_cfg = load_local_cluster_config()
        hostname = socket.gethostname()
        return {
            "source": "LOCAL_WORKSPACE_FALLBACK",
            "hubUrl": get_hub_base_url(),
            "hubReachable": False,
            "hubNote": f"Android/Linux Hub (:8721) offline ({exc}); serving verified local Pergamus baseline.",
            "host": hostname,
            "operator": os.environ.get("SENTINEL_OPERATOR", "GOIS9836"),
            "potrazCompliance": "STRICT_SHA256_PSEUDONYMIZED",
            "sentinelVersion": local_cfg.get("version", "Sentinel-4.2"),
            "trustedGateways": local_cfg.get("trustedGateways", []),
            "whitelistedEndpointsCount": len(local_cfg.get("whitelistedEndpoints", [])),
            "iotSecurityPolicy": local_cfg.get("iotSecurityPolicy", {}),
            "timestamp": int(time.time() * 1000),
        }


TOOLS_MANIFEST: List[Dict[str, Any]] = [
    {
        "name": "sentinel_get_hub_context",
        "description": (
            "Retrieves POTRAZ Chapter 12:07 sanitized security posture, active threats, "
            "connection history summary, and Linux/Android Pergamus cluster telemetry from WiFi Sentinel."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
    {
        "name": "sentinel_sanitize_potraz_pii",
        "description": (
            "Scrubs Zimbabwean telecom PII (MSISDN +263, SIM ICCID 89263, IMSI 648), checks POTRAZ "
            "restricted domains, and computes deterministic SHA-256 pseudonym hashes."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "text": {
                    "type": "string",
                    "description": "Raw log, payload, domain, or identifier string to sanitize.",
                },
                "identifier": {
                    "type": "string",
                    "description": "Optional MAC/BSSID/IP identifier to pseudonymize with SHA-256.",
                },
            },
            "required": ["text"],
        },
    },
    {
        "name": "sentinel_audit_mac_endpoint",
        "description": (
            "Profiles a MAC/BSSID address for IEEE 802 LAA randomization, placeholder privacy masks, "
            "and Shadow IoT / offensive audit chipsets (Espressif ESP32, Tuya, Raspberry Pi)."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "mac_address": {
                    "type": "string",
                    "description": "Target MAC or BSSID (e.g., 'E4:5F:01:22:33:44').",
                },
                "is_authorized": {
                    "type": "boolean",
                    "description": "Whether the endpoint is explicitly whitelisted.",
                },
            },
            "required": ["mac_address"],
        },
    },
    {
        "name": "sentinel_run_soc_battery",
        "description": (
            "Executes the 36-suite deterministic WiFi Sentinel SOC test battery and verifies "
            "mathematical idempotency f(f(x)) = f(x) with 0.00% drift."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
    {
        "name": "sentinel_dispatch_action",
        "description": (
            "Dispatches an idempotent control action (PING_HANDSHAKE, ISOLATE_NODE, MITIGATE_THREAT) "
            "to the active WiFi Sentinel Hub (:8721)."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "action": {
                    "type": "string",
                    "enum": ["PING_HANDSHAKE", "ISOLATE_NODE", "MITIGATE_THREAT"],
                    "description": "Idempotent security action to execute on the Sentinel Hub.",
                },
                "target_id": {
                    "type": "string",
                    "description": "Node ID or Threat ID when isolating a node or mitigating a threat.",
                },
            },
            "required": ["action"],
        },
    },
]


def execute_tool(name: str, arguments: Dict[str, Any]) -> Dict[str, Any]:
    if name == "sentinel_get_hub_context":
        return build_sentinel_context()

    if name == "sentinel_sanitize_potraz_pii":
        raw_text = str(arguments.get("text", ""))
        ident = str(arguments.get("identifier", "")).strip()
        return {
            "sanitizedText": sanitize_telecom_pii(raw_text),
            "isRestrictedTarget": is_potraz_restricted_target(raw_text),
            "pseudonymHash": hash_identifier(ident) if ident else None,
            "maskedIdentifier": mask_mac_address(ident) if ident else None,
            "compliance": "POTRAZ CDPA [Chapter 12:07]",
        }

    if name == "sentinel_audit_mac_endpoint":
        mac = str(arguments.get("mac_address", "")).strip()
        is_auth = bool(arguments.get("is_authorized", False))
        chipset = MockIotChipsetSecurityEngine.profile_mac(mac)
        return {
            "maskedMac": mask_mac_address(mac),
            "pseudonymHash": hash_identifier(mac.upper()),
            "isPlaceholderOrPrivacyMac": is_placeholder_mac(mac),
            "isLocallyAdministeredRandomized": is_randomized_mac(mac),
            "isRogueIotViolation": MockIotChipsetSecurityEngine.is_rogue_iot_violation(mac, is_auth),
            "chipsetProfile": chipset.to_dict(),
        }

    if name == "sentinel_run_soc_battery":
        buf = io.StringIO()
        old_stdout = sys.stdout
        try:
            sys.stdout = buf
            battery = SentinelTestBattery(verbose=False)
            battery.run_mac_sanitizer_suite()
            battery.run_repository_suite()
            battery.run_viewmodel_suite()
            battery.run_iot_security_suite()
            battery.run_antivirus_heuristics_suite()
            battery.run_idempotency_audit_suite()
            battery.run_rogue_ap_sentry_suite()
            battery.run_frugal_cache_suite()
        finally:
            sys.stdout = old_stdout

        passed = sum(1 for r in battery.results if r["passed"])
        failed = len(battery.results) - passed
        return {
            "posture": "BENEDICTUS" if failed == 0 else "DRIFT_DETECTED",
            "totalSuites": len(battery.results),
            "passed": passed,
            "failed": failed,
            "driftPercent": 0.0 if failed == 0 else round((failed / max(1, len(battery.results))) * 100.0, 2),
        }

    if name == "sentinel_dispatch_action":
        action = str(arguments.get("action", "PING_HANDSHAKE")).strip().upper()
        target_id = str(arguments.get("target_id", "")).strip()
        payload = {
            "action": action,
            "targetId": target_id,
            "operator": os.environ.get("SENTINEL_OPERATOR", "GOIS9836"),
            "client": "Antigravity-MCP",
        }
        try:
            return fetch_hub_json("/api/v1/antigravity/action", method="POST", payload=payload)
        except Exception as exc:
            return {
                "accepted": False,
                "hubReachable": False,
                "action": action,
                "targetId": target_id,
                "message": f"Sentinel Hub (:8721) unreachable ({exc}). Start Hub in Workspace > Antigravity IDE tab.",
            }

    raise ValueError(f"Unknown MCP tool: {name}")


def handle_rpc_message(msg: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    method = msg.get("method", "")
    msg_id = msg.get("id")
    params = msg.get("params") or {}

    # Notifications (no id) require no JSON-RPC response
    if msg_id is None:
        return None

    if method == "initialize":
        client_version = params.get("protocolVersion", MCP_PROTOCOL_VERSION)
        return {
            "jsonrpc": "2.0",
            "id": msg_id,
            "result": {
                "protocolVersion": client_version,
                "capabilities": {
                    "tools": {"listChanged": False},
                },
                "serverInfo": {
                    "name": SERVER_NAME,
                    "version": SERVER_VERSION,
                },
            },
        }

    if method == "ping":
        return {"jsonrpc": "2.0", "id": msg_id, "result": {}}

    if method == "tools/list":
        return {
            "jsonrpc": "2.0",
            "id": msg_id,
            "result": {"tools": TOOLS_MANIFEST},
        }

    if method == "tools/call":
        tool_name = params.get("name", "")
        tool_args = params.get("arguments") or {}
        try:
            result_obj = execute_tool(tool_name, tool_args)
            return {
                "jsonrpc": "2.0",
                "id": msg_id,
                "result": {
                    "content": [
                        {
                            "type": "text",
                            "text": json.dumps(result_obj, indent=2),
                        }
                    ],
                    "isError": False,
                },
            }
        except Exception as exc:
            return {
                "jsonrpc": "2.0",
                "id": msg_id,
                "result": {
                    "content": [{"type": "text", "text": f"Error: {exc}"}],
                    "isError": True,
                },
            }

    return {
        "jsonrpc": "2.0",
        "id": msg_id,
        "error": {"code": -32601, "message": f"Method not found: {method}"},
    }


def serve_stdio() -> None:
    """Runs newline-delimited (and Content-Length compatible) MCP JSON-RPC 2.0 over stdio."""
    while True:
        line = sys.stdin.readline()
        if not line:
            break
        stripped = line.strip()
        if not stripped:
            continue

        # Support optional Content-Length framing as well as standard MCP JSONL stdio
        use_content_length = False
        if stripped.lower().startswith("content-length:"):
            use_content_length = True
            length = int(stripped.split(":", 1)[1].strip())
            while True:
                hdr = sys.stdin.readline()
                if not hdr or hdr in ("\r\n", "\n"):
                    break
            raw_body = sys.stdin.read(length)
        else:
            raw_body = stripped

        try:
            request_obj = json.loads(raw_body)
        except Exception as exc:
            err_resp = {
                "jsonrpc": "2.0",
                "id": None,
                "error": {"code": -32700, "message": f"Parse error: {exc}"},
            }
            sys.stdout.write(json.dumps(err_resp) + "\n")
            sys.stdout.flush()
            continue

        response_obj = handle_rpc_message(request_obj)
        if response_obj is not None:
            encoded = json.dumps(response_obj)
            if use_content_length:
                payload_bytes = encoded.encode("utf-8")
                sys.stdout.write(f"Content-Length: {len(payload_bytes)}\r\n\r\n{encoded}")
            else:
                sys.stdout.write(encoded + "\n")
            sys.stdout.flush()


def run_self_test() -> int:
    init_resp = handle_rpc_message(
        {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": MCP_PROTOCOL_VERSION}}
    )
    assert init_resp and init_resp["result"]["serverInfo"]["name"] == SERVER_NAME

    list_resp = handle_rpc_message({"jsonrpc": "2.0", "id": 2, "method": "tools/list"})
    tools = list_resp["result"]["tools"]
    assert len(tools) == 5

    san_resp = handle_rpc_message(
        {
            "jsonrpc": "2.0",
            "id": 3,
            "method": "tools/call",
            "params": {
                "name": "sentinel_sanitize_potraz_pii",
                "arguments": {"text": "Subscriber +263771234567 connected", "identifier": "AA:BB:CC:DD:EE:FF"},
            },
        }
    )
    parsed_san = json.loads(san_resp["result"]["content"][0]["text"])
    assert "+263771234567" not in parsed_san["sanitizedText"]
    assert parsed_san["maskedIdentifier"] == "AA:BB:**:**:**:FF"

    soc_resp = handle_rpc_message(
        {"jsonrpc": "2.0", "id": 4, "method": "tools/call", "params": {"name": "sentinel_run_soc_battery", "arguments": {}}}
    )
    parsed_soc = json.loads(soc_resp["result"]["content"][0]["text"])
    assert parsed_soc["posture"] == "BENEDICTUS" and parsed_soc["failed"] == 0

    print(
        json.dumps(
            {
                "mcpServer": SERVER_NAME,
                "version": SERVER_VERSION,
                "toolsRegistered": len(tools),
                "selfTest": "PASSED // BENEDICTUS",
                "driftPercent": 0.0,
            },
            indent=2,
        )
    )
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="WiFi Sentinel MCP Server for Google Antigravity IDE")
    parser.add_argument("--self-test", action="store_true", help="Run deterministic MCP protocol self-test and exit")
    parser.add_argument("--dump-context", action="store_true", help="Print POTRAZ-sanitized Sentinel context JSON and exit")
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()
    if args.dump_context:
        print(json.dumps(build_sentinel_context(), indent=2))
        return 0

    serve_stdio()
    return 0


if __name__ == "__main__":
    sys.exit(main())
