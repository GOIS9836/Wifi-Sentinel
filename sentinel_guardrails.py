#!/usr/bin/env python3
"""
GLOBAL OPIFEX : WI-FI SENTINEL SEMANTIC & SENTRY GUARDRAILS
===============================================================================
Shared guardrail contract across:
  - Wi-Fi Sentinel Android App / Termux CLI (wifi_sentinel_android.py)
  - Wi-Fi Sentinel Desktop App (wifi_sentinel_desktop.py)
  - Wi-Fi Sentinel Google AI Studio / Vertex AI Cognitive Engine

Enforces:
  1. Unified ThreatLevel semantics (SAFE, ELEVATED, HIGH, CRITICAL)
  2. Deterministic containment invariants (never evict whitelisted assets)
  3. Strict AI Studio JSON output validation
  4. Sentry before_send PII scrubbing (Zimbabwe CDPA [Cap 12:07]) & throttling
===============================================================================
"""

import json
import os
import re
import time
from enum import Enum
from typing import Any, Dict, Optional, Tuple


DEFAULT_CONFIG_PATH = os.path.expanduser("~/Wifi-Sentinel/g4035_sentinel_config.json")

EMAIL_RE = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
TOKEN_RE = re.compile(r"ANDROID-WIFI-[A-F0-9]{8,32}", re.IGNORECASE)
SENSITIVE_KEYS = {
    "token", "api_key", "apikey", "secret", "password", "passwd",
    "imsi", "imei", "msisdn", "authorization", "cookie", "session"
}

# In-memory deduplication window (seconds) for Sentry alert-storm throttling
_SENTRY_THROTTLE_CACHE: Dict[str, float] = {}
SENTRY_THROTTLE_WINDOW_SEC = 60.0


class ThreatLevel(str, Enum):
    SAFE = "SAFE"
    ELEVATED = "ELEVATED"
    HIGH = "HIGH"
    CRITICAL = "CRITICAL"


def load_sentinel_config(config_path: str = DEFAULT_CONFIG_PATH) -> Dict[str, Any]:
    """Safely loads g4035_sentinel_config.json, returning {} on error."""
    try:
        with open(config_path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def is_protected_asset(
    ip: Optional[str] = None,
    mac: Optional[str] = None,
    config: Optional[Dict[str, Any]] = None,
) -> bool:
    """
    Deterministic invariant: returns True if the IP or MAC belongs to a
    whitelisted endpoint, whitelisted MAC, or trusted gateway.
    Protected assets must NEVER be targeted by automated containment/eviction.
    """
    cfg = config if config is not None else load_sentinel_config()
    norm_mac = mac.strip().lower() if mac else None
    norm_ip = ip.strip() if ip else None

    if norm_mac:
        whitelisted_macs = {m.strip().lower() for m in cfg.get("whitelistedMacs", [])}
        if norm_mac in whitelisted_macs:
            return True
        for node in cfg.get("whitelistedMobileNodes", []):
            if str(node.get("mac", "")).strip().lower() == norm_mac:
                return True

    for ep in cfg.get("whitelistedEndpoints", []):
        if norm_ip and str(ep.get("ip", "")).strip() == norm_ip:
            return True
        if norm_mac and str(ep.get("mac", "")).strip().lower() == norm_mac:
            return True

    for gw in cfg.get("trustedGateways", []):
        if norm_ip and str(gw.get("gatewayIp", "")).strip() == norm_ip:
            return True

    return False


def validate_ai_studio_action(
    payload: Dict[str, Any],
    config: Optional[Dict[str, Any]] = None,
) -> Tuple[bool, str]:
    """
    Validates a structured response from Google AI Studio / Vertex AI.
    Rejects malformed payloads, unknown ThreatLevels, or any containment
    action targeting a whitelisted/protected asset.
    """
    if not isinstance(payload, dict):
        return False, "Payload must be a JSON object."

    threat_raw = str(payload.get("threatLevel", "")).upper()
    if threat_raw not in {t.value for t in ThreatLevel}:
        return False, f"Invalid threatLevel: {threat_raw!r}"

    action = str(payload.get("recommendedAction", "NONE")).upper()
    target_ip = payload.get("targetIp")
    target_mac = payload.get("targetMac")

    if action in {"DROP_AND_EVICT", "DEAUTH", "ARP_EVICT", "QUARANTINE"}:
        if is_protected_asset(ip=target_ip, mac=target_mac, config=config):
            return False, (
                f"GUARDRAIL BLOCKED: Cannot execute {action} on protected "
                f"asset (ip={target_ip}, mac={target_mac})."
            )

    return True, "OK"


def scrub_pii(obj: Any) -> Any:
    """
    Recursively scrubs PII (emails, attestation tokens, sensitive keys)
    for Zimbabwe CDPA [Chapter 12:07] data minimization compliance.
    """
    if isinstance(obj, dict):
        cleaned = {}
        for k, v in obj.items():
            if str(k).strip().lower() in SENSITIVE_KEYS:
                cleaned[k] = "[REDACTED]"
            else:
                cleaned[k] = scrub_pii(v)
        return cleaned
    if isinstance(obj, list):
        return [scrub_pii(item) for item in obj]
    if isinstance(obj, str):
        s = EMAIL_RE.sub("[REDACTED_EMAIL]", obj)
        s = TOKEN_RE.sub("[REDACTED_TOKEN]", s)
        return s
    return obj


def sentry_before_send(event: Dict[str, Any], hint: Optional[Dict[str, Any]] = None) -> Optional[Dict[str, Any]]:
    """
    Sentry before_send guardrail hook:
      1. Deduplicates/throttles repeated events within SENTRY_THROTTLE_WINDOW_SEC.
      2. Scrubs PII and sensitive tokens before transmission.
    """
    now = time.monotonic()
    fingerprint = str(event.get("fingerprint") or event.get("message") or event.get("logger") or "default")
    last_seen = _SENTRY_THROTTLE_CACHE.get(fingerprint)
    if last_seen is not None and (now - last_seen) < SENTRY_THROTTLE_WINDOW_SEC:
        return None
    _SENTRY_THROTTLE_CACHE[fingerprint] = now

    return scrub_pii(event)
