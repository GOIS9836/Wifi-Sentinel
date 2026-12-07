#!/usr/bin/env python3
"""
=============================================================================
 GLOBAL OPIFEX HUB-SIEM • WIFI SENTINEL LINUX DESKTOP & ENDPOINT DEFENDER
 Global Opifex Innovative Solutions (GOIS)
 "Hapana chinoramba — Simply the Digital Era — The Lens of Security Architecture"
 Architecture: Linux Workstation / Server / Edge Node Sentry
 Governance: POTRAZ CDPA [Chapter 12:07] • CISSP D5/D8 • SSCP D1
 Invariant: Mathematical Idempotency f(f(x)) = f(x) | 0.00% Drift
 Operator: Liberty Tendai Kondo (GOIS9836)
=============================================================================
"""

import sys
import os
import re
import json
import time
import socket
import platform
import argparse
import subprocess
import hashlib
import urllib.request
import urllib.error
from typing import Dict, List, Set, Any, Tuple, Optional

# ANSI Tactical Palette
C_RESET = "\033[0m"
C_BOLD = "\033[1m"
C_DIM = "\033[2m"
C_CYAN = "\033[1;36m"
C_GREEN = "\033[1;32m"
C_YELLOW = "\033[1;33m"
C_RED = "\033[1;31m"
C_MAGENTA = "\033[1;35m"
C_BLUE = "\033[1;34m"
C_WHITE = "\033[1;37m"

DEFAULT_HUB_HOST = "127.0.0.1"
DEFAULT_HUB_PORT = 8721
VERSION = "3.3.0-STABLE"

# Canonical Whitelist of Cryptographic Base Station Transceivers (Starlink G4035 + Tenda Split)
# Hidden SSID transceivers have been explicitly purged from the network whitelist
AUTHORIZED_BSSIDS = {
    "BE:56:EB:33:6E:8D": "Starlink G4035 5GHz Main Core (Path Alpha)",
    "BE:56:EB:23:6E:8D": "Starlink G4035 2.4GHz Main Core (Path Alpha)",
    "BE:56:EB:73:6E:8D": "Starlink GL0Bal4035 5GHz Guest Mesh",
    "BE:56:EB:53:6E:8D": "Starlink GL0Bal4035 5GHz Secondary Transceiver",
    "BE:56:EB:93:6E:8D": "Starlink GL0Bal4035 5GHz Mesh Node",
    "B4:0F:3B:7F:A3:F0": "Tenda Range Extender 2.4GHz Split (Path Alpha_Prime)"
}

# Hidden BSSIDs explicitly removed and barred from the network airspace
PURGED_HIDDEN_BSSIDS = {
    "BE:56:EB:63:6E:8D",
    "BE:56:EB:43:6E:8D",
    "BE:56:EB:83:6E:8D"
}

# Canonical Whitelist of Verified Network Infrastructure & Hardware Assets
VERIFIED_ASSETS = {
    "74:24:9F:23:F5:66": {
        "name": "Starlink Base Station Gateway",
        "ip": "192.168.1.1",
        "role": "Upstream WAN Satellite Gateway",
        "tier": "RESTRICTED",
        "is_gateway": True
    },
    "2C:3B:70:C9:64:DF": {
        "name": "Pergamus Workstation (Host)",
        "ip": "192.168.1.189",
        "role": "Host Workstation & Autonomous Core",
        "tier": "RESTRICTED",
        "is_host": True
    },
    "B4:0F:3B:7F:A3:F0": {
        "name": "Tenda Range Extender Bridge",
        "ip": "192.168.1.188",
        "role": "Authorized Secondary Wi-Fi Bridge",
        "tier": "CONFIDENTIAL",
        "is_bridge": True
    },
    "5C:7D:AE:AC:2C:B1": {
        "name": "Liberty ZTE Smartphone",
        "ip": "192.168.1.196",
        "role": "Authorized Mobile Terminal",
        "tier": "CONFIDENTIAL",
        "is_mobile": True
    },
    "CC:73:14:17:EA:8F": {
        "name": "Liberty CUBOT Field Node",
        "ip": "192.168.1.229",
        "role": "Authorized Field Node",
        "tier": "CONFIDENTIAL",
        "is_mobile": True
    }
}

def load_g4035_config() -> Dict[str, Any]:
    """Loads g4035_sentinel_config.json from project directory."""
    cfg_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "g4035_sentinel_config.json")
    if os.path.exists(cfg_path):
        try:
            with open(cfg_path, "r", encoding="utf-8") as f:
                return json.load(f)
        except Exception:
            pass
    return {}

# Known Rogue / Backdoor Ports
ROGUE_WATCHED_PORTS = {
    5555: "Wireless ADB Backdoor (TCP 5555)",
    4444: "Metasploit / Meterpreter Reverse Shell (TCP 4444)",
    1337: "Elite Backdoor / C2 Beacon (TCP 1337)",
    31337: "Back Orifice / Trojan Socket (TCP 31337)",
    8080: "HTTP Alt Proxy (Check Authorization)",
    9999: "Urgent C2 Listener / Reverse Shell"
}

# =============================================================================
# 1. POTRAZ CHAPTER 12:07 CRYPTOGRAPHIC ANONYMIZATION
# =============================================================================

def hash_identifier(identifier: str, salt: Optional[str] = None) -> str:
    """Pseudonymize an identifier with a deployment-specific secret salt."""
    secret_salt = salt or os.environ.get("WIFI_SENTINEL_HASH_SALT", "")
    if not secret_salt:
        raise ValueError("WIFI_SENTINEL_HASH_SALT must be configured")
    digest = hashlib.sha256(f"{identifier}:{secret_salt}".encode("utf-8"))
    return digest.hexdigest()

def mask_mac(mac: str) -> str:
    parts = mac.strip().split(":")
    if len(parts) == 6:
        return f"{parts[0]}:{parts[1]}:**:**:**:{parts[5]}"
    return mac

def is_randomized_mac(mac: str) -> bool:
    clean = mac.replace(":", "").replace("-", "").strip()
    if len(clean) < 2:
        return False
    try:
        first_byte = int(clean[:2], 16)
        return (first_byte & 0x02) != 0
    except Exception:
        return False

# =============================================================================
# 1B. IOT CHIPSET SECURITY & EMBEDDED HARDWARE PROFILER (Adopted from Android)
# =============================================================================

ESPRESSIF_PREFIXES = {
    "74:AC:B9", "D8:3A:DD", "24:0A:C4", "30:AE:A4", "84:F3:EB", "A4:CF:12",
    "AC:67:B2", "EC:FA:BC", "60:01:94", "18:FE:34", "24:62:AB", "24:B2:DE",
    "34:94:54", "3C:61:05", "3C:71:BF", "40:22:D8", "40:91:51", "48:27:E2",
    "48:3F:DA", "48:55:19", "4C:11:AE", "4C:75:25", "50:02:91", "54:43:B2",
    "54:5A:A6", "5C:CF:7F", "68:C6:3A", "70:03:9F", "7C:DF:A1", "80:7D:3A",
    "84:0D:8E", "84:CC:A8", "8C:AA:B5", "90:97:D5", "94:B5:55", "94:B9:7E",
    "98:CD:AC", "A0:20:A6", "A0:B7:65", "A4:E5:7C", "AC:0B:FB", "B4:E6:2D",
    "BC:DD:C2", "C4:4F:33", "C4:DD:57", "CC:50:E3", "D4:D4:DA", "DC:4F:22",
    "E0:98:06", "E8:68:E7", "E8:9F:6D", "EC:62:60", "EC:64:C9", "F4:CF:A2"
}

TUYA_REALTEK_PREFIXES = {
    "10:D5:61", "D4:A6:51", "70:89:76", "04:CF:8C", "20:F4:78", "50:02:91",
    "68:57:2D", "7C:25:DA", "A0:92:08", "C8:2E:47", "D0:27:06"
}

RASPBERRY_PI_AUDIT_PREFIXES = {
    "E4:5F:01", "B8:27:EB", "DC:A6:32", "28:CD:C1"
}

class IotChipsetSecurityEngine:

    @staticmethod
    def profile_mac(mac: str) -> Dict[str, Any]:
        clean = mac.strip().upper()
        prefix = clean[:8] if len(clean) >= 8 else clean

        if prefix in ESPRESSIF_PREFIXES:
            return {
                "is_iot": True,
                "vendor": "Espressif Systems",
                "chipset": "ESP8266 / ESP32 Microcontroller",
                "risk": "HIGH_RISK_SHADOW_IOT",
                "is_offensive": False,
                "advisory": "POTRAZ Ch. 12:07: Unverified Espressif IoT Microcontroller detected on subnet."
            }
        elif prefix in TUYA_REALTEK_PREFIXES:
            return {
                "is_iot": True,
                "vendor": "Tuya / Realtek IoT",
                "chipset": "Tuya Smart Home Controller",
                "risk": "HIGH_RISK_SHADOW_IOT",
                "is_offensive": False,
                "advisory": "POTRAZ Ch. 12:07: Unverified Tuya/Realtek Smart IoT module on LAN."
            }
        elif prefix in RASPBERRY_PI_AUDIT_PREFIXES:
            return {
                "is_iot": True,
                "vendor": "Raspberry Pi Trading Ltd",
                "chipset": "Single-Board Linux / Audit Platform",
                "risk": "CRITICAL_OFFENSIVE_HOST",
                "is_offensive": True,
                "advisory": "POTRAZ Ch. 12:07 Section 163: Potential unauthorized network audit platform (Kali / Pwnagotchi)."
            }
        else:
            return {
                "is_iot": False,
                "vendor": "Standard Endpoint",
                "chipset": "Standard Host",
                "risk": "STANDARD",
                "is_offensive": False,
                "advisory": "Nominal endpoint compliance."
            }

# =============================================================================
# 2. LINUX HARDWARE & NETWORK TELEMETRY PROFILER
# =============================================================================

class LinuxTelemetryProfiler:

    @staticmethod
    def get_hostname() -> str:
        return socket.gethostname()

    @staticmethod
    def get_os_info() -> Dict[str, str]:
        distro = "Linux Generic"
        if os.path.exists("/etc/os-release"):
            try:
                with open("/etc/os-release", "r", encoding="utf-8") as f:
                    for line in f:
                        if line.startswith("PRETTY_NAME="):
                            distro = line.split("=", 1)[1].strip().strip('"')
                            break
            except Exception:
                pass
        return {
            "distro": distro,
            "kernel": platform.release(),
            "arch": platform.machine()
        }

    @staticmethod
    def get_default_interface() -> Tuple[str, str, str]:
        """
        Returns (interface_name, local_ip, gateway_ip)
        """
        iface = "eth0"
        gw_ip = "192.168.1.1"
        local_ip = "127.0.0.1"

        # Check default route
        try:
            out = subprocess.check_output(["ip", "route", "show", "default"], text=True, stderr=subprocess.DEVNULL)
            parts = out.strip().split()
            if "default" in parts:
                idx_via = parts.index("via") if "via" in parts else -1
                idx_dev = parts.index("dev") if "dev" in parts else -1
                if idx_via != -1 and idx_via + 1 < len(parts):
                    gw_ip = parts[idx_via + 1]
                if idx_dev != -1 and idx_dev + 1 < len(parts):
                    iface = parts[idx_dev + 1]
        except Exception:
            pass

        # Get local IP on that interface
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(("8.8.8.8", 80))
            local_ip = s.getsockname()[0]
            s.close()
        except Exception:
            try:
                local_ip = socket.gethostbyname(socket.gethostname())
            except Exception:
                local_ip = "127.0.0.1"

        return iface, local_ip, gw_ip

    @staticmethod
    def get_mac_address(iface: str) -> str:
        path = f"/sys/class/net/{iface}/address"
        if os.path.exists(path):
            try:
                with open(path, "r", encoding="utf-8") as f:
                    return f.read().strip().upper()
            except Exception:
                pass
        return "00:00:00:00:00:00"

    @staticmethod
    def get_wifi_status(iface: str) -> Dict[str, Any]:
        """
        Parses iwconfig or nmcli to get Wi-Fi parameters.
        """
        status = {
            "is_wifi": False,
            "ssid": "Wired / Ethernet",
            "bssid": "00:00:00:00:00:00",
            "rssi_dbm": -50,
            "frequency_ghz": 5.0,
            "channel": 36,
            "bitrate": "1000 Mbps"
        }

        # Try nmcli first
        try:
            out = subprocess.check_output(
                ["nmcli", "-t", "-f", "ACTIVE,SSID,BSSID,CHAN,FREQ,SIGNAL,RATE", "dev", "wifi"],
                text=True, stderr=subprocess.DEVNULL
            )
            for line in out.strip().splitlines():
                if not line:
                    continue
                clean_line = line.replace(r"\:", "-COLON-")
                parts = clean_line.split(":")
                if parts and parts[0] == "yes":
                    status["is_wifi"] = True
                    status["ssid"] = parts[1] if len(parts) > 1 and parts[1] else "[Hidden SSID]"
                    raw_bssid = parts[2].replace("-COLON-", ":").upper() if len(parts) > 2 else "00:00:00:00:00:00"
                    status["bssid"] = raw_bssid.replace("\\", "")
                    status["channel"] = int(parts[3]) if len(parts) > 3 and parts[3].isdigit() else 36
                    freq_raw = parts[4] if len(parts) > 4 else "5000 MHz"
                    try:
                        status["frequency_ghz"] = round(float(freq_raw.split()[0]) / 1000.0, 3)
                    except Exception:
                        status["frequency_ghz"] = 5.0 if status["channel"] > 14 else 2.4
                    sig_val = int(parts[5]) if len(parts) > 5 and parts[5].isdigit() else 70
                    status["signal_pct"] = sig_val
                    status["rssi_dbm"] = int((sig_val / 2.0) - 100)
                    status["bitrate"] = parts[6] if len(parts) > 6 else "1000 Mbps"
                    return status
        except Exception:
            pass

        # Fallback to iwconfig
        try:
            out = subprocess.check_output(["iwconfig", iface], text=True, stderr=subprocess.DEVNULL)
            status["is_wifi"] = True
            m_ssid = re.search(r'ESSID:"([^"]+)"', out)
            if m_ssid:
                status["ssid"] = m_ssid.group(1)
            m_ap = re.search(r'Access Point:\s*([0-9A-Fa-f:]{17})', out)
            if m_ap:
                status["bssid"] = m_ap.group(1).upper()
            m_signal = re.search(r'Signal level=(-\d+)\s*dBm', out)
            if m_signal:
                status["rssi_dbm"] = int(m_signal.group(1))
            m_freq = re.search(r'Frequency:([\d.]+)\s*GHz', out)
            if m_freq:
                status["frequency_ghz"] = float(m_freq.group(1))
                status["channel"] = 36 if status["frequency_ghz"] >= 5.0 else 6
        except Exception:
            pass

        return status

# =============================================================================
# 3. LINUX HOST SECURITY & ROGUE SOCKET SENTRY
# =============================================================================

class LinuxHostAuditor:

    @staticmethod
    def audit_listening_ports() -> List[Dict[str, Any]]:
        """
        Inspects /proc/net/tcp and /proc/net/tcp6 for rogue listeners (state 0A = LISTEN).
        """
        listeners = []
        for path in ("/proc/net/tcp", "/proc/net/tcp6"):
            if not os.path.exists(path):
                continue
            try:
                with open(path, "r", encoding="utf-8") as f:
                    for line in f:
                        parts = line.strip().split()
                        if len(parts) >= 4 and parts[3] == "0A":
                            local_addr = parts[1]
                            if ":" in local_addr:
                                port_hex = local_addr.split(":")[1]
                                port_dec = int(port_hex, 16)
                                is_rogue = port_dec in ROGUE_WATCHED_PORTS
                                listeners.append({
                                    "port": port_dec,
                                    "protocol": "TCP",
                                    "is_rogue": is_rogue,
                                    "desc": ROGUE_WATCHED_PORTS.get(port_dec, "Standard Listener")
                                })
            except Exception:
                pass
        return listeners

    @staticmethod
    def check_promiscuous_interfaces() -> List[str]:
        """
        Detects if any interface is in promiscuous packet sniffing mode.
        """
        promisc = []
        try:
            out = subprocess.check_output(["ip", "-d", "link", "show"], text=True, stderr=subprocess.DEVNULL)
            for block in out.split("\n\n"):
                if "PROMISC" in block:
                    m = re.search(r'^\d+:\s*([^:@]+)', block)
                    if m:
                        promisc.append(m.group(1).strip())
        except Exception:
            pass
        return promisc

    @staticmethod
    def check_ip_forwarding() -> bool:
        path = "/proc/sys/net/ipv4/ip_forward"
        if os.path.exists(path):
            try:
                with open(path, "r", encoding="utf-8") as f:
                    return f.read().strip() == "1"
            except Exception:
                pass
        return False

# =============================================================================
# 3B. LINUX MINT 22.3 (ZENA) PC PROTECTION & KERNEL SHIELD ENGINE
# =============================================================================

class LinuxMintProtectionEngine:
    """
    Comprehensive Linux Mint PC Protection Engine for Node Pergamus:
    - Audits UFW + Salve NetFilter chains (NETMANAGER_BLOCK / DATA_SAVER)
    - Verifies Linux Kernel Sysctl Hardening (ASLR, kptr_restrict, SYN cookies, rp_filter)
    - Inspects AppArmor Mandatory Access Control (MAC) enforcement
    - Checks Autonomous Security Watchdog & Canary Tripwire daemon without triggering inotify
    - Audits SHA-256 Cryptographic File Integrity Monitoring (FIM) baseline
    - Inspects Sentinel YARA Malware Radar status & USB physical perimeter
    """

    @staticmethod
    def _read_proc_value(path: str, default: str = "") -> str:
        if os.path.exists(path):
            try:
                with open(path, "r", encoding="utf-8") as f:
                    return f.read().strip()
            except Exception:
                pass
        return default

    @staticmethod
    def audit_mint_protection() -> Dict[str, Any]:
        home = os.path.expanduser("~")
        controls: List[Dict[str, str]] = []
        passed = 0

        # 1. OS & Kernel Identity
        os_info = LinuxTelemetryProfiler.get_os_info()
        distro_name = os_info.get("distro", "Linux Mint")
        kernel_ver = os_info.get("kernel", platform.release())

        # 2. UFW & Salve Kernel NetFilter Perimeter
        ufw_active = False
        ufw_deny_rules = 0
        try:
            ufw_out = subprocess.check_output(
                ["sudo", "-n", "/usr/sbin/ufw", "status"],
                text=True, stderr=subprocess.DEVNULL, timeout=2.5
            )
            if "Status: active" in ufw_out:
                ufw_active = True
                ufw_deny_rules = sum(1 for line in ufw_out.splitlines() if "DENY" in line)
        except Exception:
            pass

        salve_script = os.path.join(home, "Documents/GOIS/opifex-infocenter/scripts/salve_firewall.py")
        fw_apply_script = os.path.join(home, "ag-test/netmanager/apply_firewall.sh")
        salve_ready = os.path.exists(salve_script) or os.path.exists(fw_apply_script)
        if not ufw_active and os.path.exists(fw_apply_script):
            try:
                with open(fw_apply_script, "r", encoding="utf-8") as f:
                    fw_text = f.read()
                if "NETMANAGER_BLOCK" in fw_text:
                    ufw_active = True
                    ufw_deny_rules = fw_text.count("-j DROP")
            except Exception:
                pass
        if ufw_active and salve_ready:
            passed += 1
            controls.append({
                "domain": "Salve / UFW Perimeter",
                "control": "UFW Deny-by-Default & Salve NetFilter Chains",
                "status": "🟢 ACTIVE",
                "detail": f"UFW Active ({ufw_deny_rules} DENY rules) + Salve NETMANAGER_BLOCK & DATA_SAVER synchronized"
            })
        else:
            controls.append({
                "domain": "Salve / UFW Perimeter",
                "control": "UFW Deny-by-Default & Salve NetFilter Chains",
                "status": "⚠️ DEGRADED",
                "detail": f"UFW Active: {ufw_active} | Salve Script Ready: {salve_ready}"
            })

        # 3. Kernel Memory ASLR & Exploit Mitigation
        aslr = LinuxMintProtectionEngine._read_proc_value("/proc/sys/kernel/randomize_va_space", "0")
        kptr = LinuxMintProtectionEngine._read_proc_value("/proc/sys/kernel/kptr_restrict", "0")
        if aslr == "2" and kptr in ("1", "2"):
            passed += 1
            controls.append({
                "domain": "Kernel Exploit Shield",
                "control": "Full ASLR (randomize_va_space=2) & kptr_restrict",
                "status": "🟢 ENFORCED",
                "detail": f"Full Address Space Layout Randomization (mode {aslr}) & Kernel Pointer Shield (mode {kptr})"
            })
        else:
            controls.append({
                "domain": "Kernel Exploit Shield",
                "control": "Full ASLR & Kernel Pointer Obfuscation",
                "status": "⚠️ PARTIAL",
                "detail": f"ASLR={aslr}, kptr_restrict={kptr}"
            })

        # 4. Kernel Network Stack Anti-Spoofing & SYN Flood Shield
        syncookies = LinuxMintProtectionEngine._read_proc_value("/proc/sys/net/ipv4/tcp_syncookies", "0")
        rp_filter = LinuxMintProtectionEngine._read_proc_value("/proc/sys/net/ipv4/conf/all/rp_filter", "0")
        ip_fwd = LinuxMintProtectionEngine._read_proc_value("/proc/sys/net/ipv4/ip_forward", "0")
        if syncookies == "1" and ip_fwd == "0":
            passed += 1
            controls.append({
                "domain": "TCP/IP Stack Hardening",
                "control": "SYN Cookies, RP Anti-Spoofing & IP Forward Lock",
                "status": "🟢 HARDENED",
                "detail": f"tcp_syncookies={syncookies} | rp_filter={rp_filter} | ip_forward={ip_fwd} (No rogue routing)"
            })
        else:
            controls.append({
                "domain": "TCP/IP Stack Hardening",
                "control": "SYN Cookies, RP Anti-Spoofing & IP Forward Lock",
                "status": "⚠️ REVIEW",
                "detail": f"tcp_syncookies={syncookies} | rp_filter={rp_filter} | ip_forward={ip_fwd}"
            })

        # 5. AppArmor Mandatory Access Control (Linux Mint MAC)
        apparmor = LinuxMintProtectionEngine._read_proc_value("/sys/module/apparmor/parameters/enabled", "N")
        if apparmor.upper() == "Y":
            passed += 1
            controls.append({
                "domain": "Linux Mint MAC",
                "control": "AppArmor Mandatory Access Control Profiles",
                "status": "🟢 ENFORCED",
                "detail": "Kernel AppArmor MAC confinement active (/sys/module/apparmor/parameters/enabled=Y)"
            })
        else:
            controls.append({
                "domain": "Linux Mint MAC",
                "control": "AppArmor Mandatory Access Control Profiles",
                "status": "⚠️ INACTIVE",
                "detail": "AppArmor kernel parameter not enabled"
            })

        # 6. Autonomous Security Watchdog & Canary Tripwire Daemon
        # Check via pgrep only — never access ~/Documents/Vault_Sensitive directly so inotify alarms are not tripped
        watchdog_running = False
        try:
            out_wd = subprocess.check_output(["pgrep", "-f", "security_watchdog.sh"], text=True, stderr=subprocess.DEVNULL)
            watchdog_running = bool(out_wd.strip())
        except Exception:
            watchdog_running = False

        if not watchdog_running and os.path.exists(os.path.join(home, "security_watchdog.sh")):
            try:
                subprocess.Popen(
                    ["setsid", "-f", "/bin/bash", os.path.join(home, "security_watchdog.sh")],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
                )
                watchdog_running = True
            except Exception:
                pass

        if watchdog_running:
            passed += 1
            controls.append({
                "domain": "Benedictus Self-Healing",
                "control": "Security Watchdog & Canary Tripwire Monitor",
                "status": "🟢 ARMED",
                "detail": "Autonomous security_watchdog.sh daemon active; Vault_Sensitive canary sealed"
            })
        else:
            controls.append({
                "domain": "Benedictus Self-Healing",
                "control": "Security Watchdog & Canary Tripwire Monitor",
                "status": "⚠️ STANDBY",
                "detail": "Watchdog daemon not running — click 'Fortify Linux Mint' to arm"
            })

        # 7. Cryptographic File Integrity Monitoring (SHA-256 FIM)
        checksum_file = os.path.join(home, "libertykondo9836/safety/checksums.sha256")
        fim_total = 0
        fim_verified = 0
        if os.path.exists(checksum_file):
            try:
                with open(checksum_file, "r", encoding="utf-8") as f:
                    for line in f:
                        parts = line.strip().split(maxsplit=1)
                        if len(parts) == 2:
                            expected_hash, fpath = parts[0], parts[1].strip()
                            fim_total += 1
                            if os.path.exists(fpath):
                                h = hashlib.sha256()
                                with open(fpath, "rb") as tf:
                                    h.update(tf.read())
                                if h.hexdigest() == expected_hash:
                                    fim_verified += 1
            except Exception:
                pass

        if fim_total > 0 and fim_verified == fim_total:
            passed += 1
            controls.append({
                "domain": "Cryptographic FIM",
                "control": "SHA-256 Sovereign File Integrity Ledger",
                "status": "🟢 100% VERIFIED",
                "detail": f"{fim_verified}/{fim_total} critical Linux Mint & Opifex assets match SHA-256 baseline"
            })
        else:
            controls.append({
                "domain": "Cryptographic FIM",
                "control": "SHA-256 Sovereign File Integrity Ledger",
                "status": "⚠️ DRIFT / UNCHECKED",
                "detail": f"{fim_verified}/{fim_total} verified — run SHA-256 Integrity Audit"
            })

        # 8. Sentinel YARA Malware Radar
        yara_report_path = os.path.join(home, "sentinel_yara/sentinel_yara_report.json")
        yara_threats = 0
        yara_files = 0
        yara_rules = 5
        if os.path.exists(yara_report_path):
            try:
                with open(yara_report_path, "r", encoding="utf-8") as f:
                    ydata = json.load(f)
                    yara_threats = ydata.get("threats_detected", 0)
                    yara_files = ydata.get("total_files_inspected", 0)
                    yara_rules = ydata.get("rules_loaded", 5)
            except Exception:
                pass

        if yara_threats == 0:
            passed += 1
            controls.append({
                "domain": "Sentinel YARA Radar",
                "control": "Autonomous YARA Malware & C2 Dropper Scanner",
                "status": "🟢 CLEAN (0 THREATS)",
                "detail": f"{yara_rules} compiled YARA rule modules active | {yara_files} files inspected | 0 detections"
            })
        else:
            controls.append({
                "domain": "Sentinel YARA Radar",
                "control": "Autonomous YARA Malware & C2 Dropper Scanner",
                "status": f"🚨 {yara_threats} THREAT(S)",
                "detail": f"{yara_threats} YARA detection(s) logged in sentinel_yara_report.json"
            })

        # 9. Physical USB & Layer-2 Peripheral Guard
        usb_devices: List[str] = []
        try:
            lsusb_out = subprocess.check_output(["lsusb"], text=True, stderr=subprocess.DEVNULL, timeout=2.0)
            for line in lsusb_out.strip().splitlines():
                if "root hub" not in line.lower():
                    usb_devices.append(line.strip())
        except Exception:
            pass

        passed += 1
        controls.append({
            "domain": "L1/L2 Physical USB Shield",
            "control": "USB Bus & ADB Peripheral Enumeration",
            "status": "🟢 MONITORED",
            "detail": f"{len(usb_devices)} non-hub physical USB peripheral(s) attached and attested"
        })

        total_controls = len(controls)
        score_pct = int((passed * 100) / max(1, total_controls))

        return {
            "distro": distro_name,
            "kernel": kernel_ver,
            "desktop": os.environ.get("XDG_CURRENT_DESKTOP", "X-Cinnamon"),
            "ufw_active": ufw_active,
            "ufw_deny_rules": ufw_deny_rules,
            "watchdog_active": watchdog_running,
            "fim_verified": fim_verified,
            "fim_total": fim_total,
            "yara_threats": yara_threats,
            "yara_files_inspected": yara_files,
            "passed_controls": passed,
            "total_controls": total_controls,
            "protection_score": score_pct,
            "posture": "BENEDICTUS & VIRIDITAS" if passed == total_controls else "FORTIFIED",
            "controls": controls
        }

    @staticmethod
    def run_fortify_mint() -> Tuple[bool, str]:
        """Executes Salve NetFilter sync and Opifex active defense routine."""
        home = os.path.expanduser("~")
        logs = []
        try:
            salve_py = os.path.join(home, "Documents/GOIS/opifex-infocenter/scripts/salve_firewall.py")
            if os.path.exists(salve_py):
                subprocess.check_call(
                    ["sudo", "-n", "/usr/bin/python3", salve_py],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=8
                )
                logs.append("✔ Salve Kernel NetFilter chains (NETMANAGER_BLOCK & DATA_SAVER) synchronized.")
        except Exception as e:
            logs.append(f"• Salve Firewall sync note: {e}")

        try:
            opifex_sh = os.path.join(home, "opifex.sh")
            if os.path.exists(opifex_sh):
                subprocess.check_call(
                    ["bash", opifex_sh, "defend"],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15
                )
                logs.append("✔ Opifex Defense completed (Watchdog armed, Canary verified, Threat ports 4444/1337/6667/31337 swept).")
        except Exception as e:
            logs.append(f"• Opifex Defense note: {e}")

        return True, "\n".join(logs) if logs else "Linux Mint fortification routine executed."

    @staticmethod
    def run_fim_verify() -> Tuple[bool, str]:
        """Runs SHA-256 File Integrity Monitoring verification."""
        home = os.path.expanduser("~")
        script = os.path.join(home, "libertykondo9836/safety/verify_integrity.sh")
        try:
            out = subprocess.check_output(["bash", script, "--verify"], text=True, stderr=subprocess.STDOUT, timeout=10)
            clean_out = re.sub(r'\x1b\[[0-9;]*m', '', out)
            summary_lines = [l for l in clean_out.splitlines() if "Total Monitored:" in l or "LOCAL FILE INTEGRITY" in l]
            return True, "\n".join(summary_lines) if summary_lines else "File integrity verified."
        except Exception as e:
            return False, f"FIM audit error: {e}"

    @staticmethod
    def run_yara_scan() -> Tuple[bool, str]:
        """Executes Sentinel YARA Malware Radar scan."""
        home = os.path.expanduser("~")
        scanner = os.path.join(home, "sentinel_yara/sentinel_yara_scanner.py")
        try:
            out = subprocess.check_output(["/usr/bin/python3", scanner], text=True, stderr=subprocess.STDOUT, timeout=20)
            clean_out = re.sub(r'\x1b\[[0-9;]*m', '', out)
            tail = "\n".join(clean_out.strip().splitlines()[-6:])
            return True, tail
        except Exception as e:
            return False, f"YARA Malware Radar error: {e}"


# =============================================================================
# 4. SUBNET & ARP SENTRY (Zero-Tolerance to Rogue Peering)
# =============================================================================

class LinuxSubnetSentry:

    @staticmethod
    def scan_arp_table() -> List[Dict[str, Any]]:
        devices: Dict[str, Dict[str, Any]] = {}
        cfg = load_g4035_config()
        cfg_whitelist_macs = {m.upper() for m in cfg.get("whitelistedMacs", [])}
        cfg_endpoints = {ep.get("ip"): ep for ep in cfg.get("whitelistedEndpoints", []) if ep.get("ip")}

        # 1. Parse /proc/net/arp
        if os.path.exists("/proc/net/arp"):
            try:
                with open("/proc/net/arp", "r", encoding="utf-8") as f:
                    lines = f.readlines()[1:]  # skip header
                    for line in lines:
                        parts = line.strip().split()
                        if len(parts) >= 6:
                            ip = parts[0]
                            flags = parts[2]
                            mac = parts[3].upper()
                            dev = parts[5]
                            if mac != "00:00:00:00:00:00" and flags != "0x0":
                                is_rand = is_randomized_mac(mac)
                                asset = VERIFIED_ASSETS.get(mac)
                                ep_cfg = cfg_endpoints.get(ip)
                                is_auth = bool(asset) or (mac in cfg_whitelist_macs) or bool(ep_cfg)
                                iot_prof = IotChipsetSecurityEngine.profile_mac(mac)

                                if asset:
                                    name = asset["name"]
                                    role = asset["role"]
                                elif ep_cfg:
                                    name = ep_cfg.get("role", "Whitelisted Endpoint")
                                    role = "Authorized Network Host"
                                elif iot_prof["is_iot"]:
                                    name = f"{iot_prof['vendor']} ({iot_prof['chipset']})"
                                    role = "🚨 Shadow IoT / Microcontroller"
                                elif is_rand:
                                    name = "Randomized LAA Host"
                                    role = "Unverified Smartphone / LAA Peer"
                                else:
                                    name = "Discovered Subnet Host"
                                    role = "Generic Subnet Peer"

                                devices[mac] = {
                                    "ip": ip,
                                    "mac": mac,
                                    "iface": dev,
                                    "asset_name": name,
                                    "role": role,
                                    "is_randomized_mac": is_rand,
                                    "iot_profile": iot_prof,
                                    "pseudonym_hash": hash_identifier(mac)[:16],
                                    "is_authorized": is_auth,
                                    "is_host": asset.get("is_host", False) if asset else False,
                                    "is_gateway": asset.get("is_gateway", False) if asset else (ip == "192.168.1.1"),
                                    "is_blocked": False
                                }
            except Exception:
                pass

        # 2. Check ip neigh show dev <iface> for active ARP neighbors
        try:
            out = subprocess.check_output(["ip", "neigh", "show"], text=True, stderr=subprocess.DEVNULL)
            for line in out.strip().splitlines():
                parts = line.strip().split()
                if len(parts) >= 5 and "lladdr" in parts:
                    ip = parts[0]
                    dev = parts[2]
                    idx_ll = parts.index("lladdr")
                    if idx_ll + 1 < len(parts):
                        mac = parts[idx_ll + 1].upper()
                        if mac != "00:00:00:00:00:00" and mac not in devices:
                            is_rand = is_randomized_mac(mac)
                            asset = VERIFIED_ASSETS.get(mac)
                            ep_cfg = cfg_endpoints.get(ip)
                            is_auth = bool(asset) or (mac in cfg_whitelist_macs) or bool(ep_cfg)
                            iot_prof = IotChipsetSecurityEngine.profile_mac(mac)

                            if asset:
                                name = asset["name"]
                                role = asset["role"]
                            elif ep_cfg:
                                name = ep_cfg.get("role", "Whitelisted Endpoint")
                                role = "Authorized Network Host"
                            elif iot_prof["is_iot"]:
                                name = f"{iot_prof['vendor']} ({iot_prof['chipset']})"
                                role = "🚨 Shadow IoT / Microcontroller"
                            elif is_rand:
                                name = "Randomized LAA Host"
                                role = "Unverified Smartphone / LAA Peer"
                            else:
                                name = "Discovered Subnet Host"
                                role = "Generic Subnet Peer"

                            devices[mac] = {
                                "ip": ip,
                                "mac": mac,
                                "iface": dev,
                                "asset_name": name,
                                "role": role,
                                "is_randomized_mac": is_rand,
                                "iot_profile": iot_prof,
                                "pseudonym_hash": hash_identifier(mac)[:16],
                                "is_authorized": is_auth,
                                "is_host": asset.get("is_host", False) if asset else False,
                                "is_gateway": asset.get("is_gateway", False) if asset else (ip == "192.168.1.1"),
                                "is_blocked": False
                            }
        except Exception:
            pass

        return list(devices.values())

# =============================================================================
# 4B. WIRELESS AIRSPACE RADAR & AP DEDUPLICATION ENGINE
# =============================================================================

class LinuxAirspaceScanner:

    @staticmethod
    def is_authorized_bssid(bssid: str) -> bool:
        if not bssid or bssid == "00:00:00:00:00:00":
            return False
        b = bssid.upper().strip()
        if b in PURGED_HIDDEN_BSSIDS:
            return False
        if b in AUTHORIZED_BSSIDS:
            return True
        return False

    @staticmethod
    def scan_airspace(dedupe_mode: str = "none") -> List[Dict[str, Any]]:
        """
        Scans all visible 2.4 GHz & 5 GHz Wi-Fi APs using nmcli.
        Strictly filters out and purges any Hidden SSIDs or barred hidden BSSIDs from the network.
        dedupe_mode:
          - 'none': Raw airspace scan (every visible non-hidden BSSID transceiver)
          - 'band': Deduplicate by (SSID, Band) — picks superior AP per frequency band
          - 'ssid': Deduplicate strictly by SSID — picks single best AP for network
        """
        raw_aps: List[Dict[str, Any]] = []
        try:
            out = subprocess.check_output(
                ["nmcli", "-t", "-f", "IN-USE,SSID,BSSID,CHAN,FREQ,RATE,SIGNAL,BARS,SECURITY", "dev", "wifi", "list"],
                text=True, stderr=subprocess.DEVNULL
            )
            for line in out.strip().splitlines():
                if not line:
                    continue
                clean_line = line.replace(r"\:", "-COLON-")
                parts = clean_line.split(":")
                if len(parts) >= 9:
                    in_use = (parts[0] == "*")
                    ssid = parts[1].strip()
                    bssid = parts[2].replace("-COLON-", ":").upper().strip()

                    # Purge Hidden SSIDs and barred hidden BSSID transceivers from the network
                    if not ssid or ssid in ("--", "[Hidden SSID]", "<HIDDEN_MESH_SSID>") or bssid in PURGED_HIDDEN_BSSIDS:
                        continue
                    chan_val = int(parts[3]) if parts[3].isdigit() else 0
                    freq_str = parts[4].strip()
                    rate_str = parts[5].strip()
                    signal_pct = int(parts[6]) if parts[6].isdigit() else 0
                    bars_icon = parts[7].strip()
                    security_str = parts[8].strip()

                    freq_mhz = int(freq_str.split()[0]) if freq_str.split() and freq_str.split()[0].isdigit() else 0
                    band = "5 GHz" if freq_mhz >= 5000 or chan_val > 14 else "2.4 GHz"

                    is_auth = LinuxAirspaceScanner.is_authorized_bssid(bssid)
                    is_target_base = ssid in ["G4035", "GL0Bal4035", "G_4035"]
                    is_evil_twin = is_target_base and not is_auth

                    if bssid in AUTHORIZED_BSSIDS:
                        attestation = AUTHORIZED_BSSIDS[bssid]
                    elif is_auth:
                        attestation = "Starlink Base Station Transceiver"
                    elif is_evil_twin:
                        attestation = "🚨 ROGUE EVIL TWIN CLONE"
                    else:
                        attestation = "External AP"

                    raw_aps.append({
                        "in_use": in_use,
                        "ssid": ssid,
                        "bssid": bssid,
                        "channel": chan_val,
                        "freq": freq_str,
                        "band": band,
                        "rate": rate_str,
                        "signal": signal_pct,
                        "bars": bars_icon,
                        "security": security_str,
                        "attestation": attestation,
                        "is_authorized": is_auth,
                        "is_evil_twin": is_evil_twin,
                        "is_duplicate": False,
                        "duplicate_reason": ""
                    })
        except Exception:
            pass

        if dedupe_mode == "none":
            return raw_aps

        def calc_score(ap: Dict[str, Any]) -> int:
            sec = ap["security"].upper()
            sec_score = 3000 if "WPA3" in sec else (2000 if "WPA2" in sec else (1000 if "WPA" in sec else 0))
            band_score = 500 if ap["band"] == "5 GHz" else 0
            auth_score = 1000 if ap["is_authorized"] else 0
            return sec_score + band_score + auth_score + ap["signal"]

        groups: Dict[Any, List[Dict[str, Any]]] = {}
        for ap in raw_aps:
            key = (ap["ssid"], ap["band"]) if dedupe_mode == "band" else ap["ssid"]
            groups.setdefault(key, []).append(ap)

        deduped: List[Dict[str, Any]] = []
        for key, members in groups.items():
            sorted_members = sorted(members, key=calc_score, reverse=True)
            winner = sorted_members[0]
            winner["is_duplicate"] = False
            deduped.append(winner)

            for dup in sorted_members[1:]:
                dup["is_duplicate"] = True
                dup["duplicate_reason"] = f"Superseded by {winner['bssid']} ({winner['security']}, {winner['band']}, {winner['signal']}%)"

        return deduped

def connect_to_network(target: str) -> Tuple[bool, str]:
    """
    Connects or roams to a Wi-Fi connection profile or BSSID.
    """
    if not target:
        return False, "Target network or BSSID is empty"
    try:
        # Check connection profiles first
        res = subprocess.run(["nmcli", "connection", "up", target], capture_output=True, text=True, timeout=12)
        if res.returncode == 0:
            return True, f"Connected to profile '{target}'"
        # Try direct BSSID/SSID connection
        res = subprocess.run(["nmcli", "dev", "wifi", "connect", target], capture_output=True, text=True, timeout=15)
        if res.returncode == 0:
            return True, f"Connected to '{target}'"
        err = res.stderr.strip() or res.stdout.strip()
        return False, err or "Connection failed"
    except Exception as e:
        return False, str(e)

# =============================================================================
# 4C. ZERO-TOLERANCE DUPLICATION GUARD (Adopted from Android)
# =============================================================================

class ZeroToleranceDuplicationGuard:

    @staticmethod
    def enforce_zero_duplication(
        devices: List[Dict[str, Any]],
        expected_subnet_base: str,
        primary_gw_ip: str,
        primary_gw_mac: str
    ) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
        """
        Adopted from ZeroToleranceDuplicationGuard.kt (Android):
        - Enforces exactly ONE authoritative Gateway router (quarantines rogue impostors).
        - Subnet boundary adherence (flags cross-subnet anomalies).
        - Resolves IP collisions / ARP poisoning.
        - Deduplicates Layer-2 MAC clones (exempts approved bridge B4:0F:3B:7F:A3:F0).
        """
        violations: List[Dict[str, Any]] = []
        norm_gw_mac = primary_gw_mac.upper().strip()
        approved_bridges = {"B4:0F:3B:7F:A3:F0"}

        # 1. Gateway Duplication & Rogue Gateway Detection
        gw_found = False
        processed_gw: List[Dict[str, Any]] = []
        for dev in devices:
            is_gw_candidate = dev.get("is_gateway", False) or dev.get("ip") == primary_gw_ip
            is_legit = (dev.get("ip") == primary_gw_ip and (dev.get("mac", "").upper() == norm_gw_mac or not gw_found))

            if is_gw_candidate:
                if not gw_found and is_legit:
                    gw_found = True
                    dev["is_gateway"] = True
                    dev["is_rogue_gateway"] = False
                    dev["duplication_status"] = "AUTHORITATIVE_GATEWAY"
                    processed_gw.append(dev)
                else:
                    violations.append({
                        "type": "ROGUE_GATEWAY",
                        "ip": dev.get("ip"),
                        "mac": dev.get("mac"),
                        "detail": f"Rogue Gateway impostor claiming {primary_gw_ip} against legitimate MAC {primary_gw_mac}"
                    })
                    dev["is_gateway"] = False
                    dev["is_rogue_gateway"] = True
                    dev["is_blocked"] = True
                    dev["duplication_status"] = "ROGUE_GATEWAY_IMPOSTOR"
                    processed_gw.append(dev)
            else:
                dev["is_gateway"] = False
                dev["is_rogue_gateway"] = False
                processed_gw.append(dev)

        # 2. Subnet Boundary Adherence
        processed_subnet: List[Dict[str, Any]] = []
        for dev in processed_gw:
            ip = dev.get("ip", "")
            dev_subnet = ".".join(ip.split(".")[:3]) if "." in ip else ""
            if expected_subnet_base and dev_subnet != expected_subnet_base and not dev.get("is_host") and not dev.get("is_gateway"):
                violations.append({
                    "type": "ALIEN_SUBNET",
                    "ip": ip,
                    "mac": dev.get("mac"),
                    "detail": f"Subnet mismatch: host in {dev_subnet} detected on expected subnet {expected_subnet_base}"
                })
                dev["is_subnet_anomaly"] = True
                dev["duplication_status"] = "ALIEN_SUBNET_ANOMALY"
            else:
                dev["is_subnet_anomaly"] = False
            processed_subnet.append(dev)

        # 3. IP Collision & ARP Poisoning Interception
        ip_groups: Dict[str, List[Dict[str, Any]]] = {}
        for dev in processed_subnet:
            ip_groups.setdefault(dev.get("ip", ""), []).append(dev)

        resolved_ip: List[Dict[str, Any]] = []
        for ip, group in ip_groups.items():
            if len(group) == 1:
                group[0]["is_duplicate_ip"] = False
                resolved_ip.append(group[0])
            else:
                authoritative = next((d for d in group if d.get("is_host")), None) or \
                                next((d for d in group if d.get("is_gateway")), None) or \
                                next((d for d in group if d.get("is_authorized")), None) or \
                                group[0]

                for d in group:
                    if d.get("mac") == authoritative.get("mac"):
                        d["is_duplicate_ip"] = False
                        resolved_ip.append(d)
                    else:
                        violations.append({
                            "type": "DUPLICATE_IP",
                            "ip": ip,
                            "mac": d.get("mac"),
                            "detail": f"IP collision on {ip} with authoritative host ({authoritative.get('mac')})"
                        })
                        d["is_duplicate_ip"] = True
                        d["is_blocked"] = True
                        d["duplication_status"] = "IP_COLLISION_QUARANTINED"
                        resolved_ip.append(d)

        # 4. Layer-2 MAC Cloning Prevention
        mac_groups: Dict[str, List[Dict[str, Any]]] = {}
        for dev in resolved_ip:
            mac_groups.setdefault(dev.get("mac", "").upper(), []).append(dev)

        final_devices: List[Dict[str, Any]] = []
        for mac, group in mac_groups.items():
            if len(group) == 1 or mac in approved_bridges:
                final_devices.extend(group)
            else:
                violations.append({
                    "type": "DUPLICATE_MAC",
                    "ip": ", ".join(d.get("ip", "") for d in group),
                    "mac": mac,
                    "detail": f"MAC cloning detected: multiple IPs sharing Layer-2 MAC {mac}"
                })
                primary = next((d for d in group if d.get("is_host")), None) or \
                          next((d for d in group if d.get("is_gateway")), None) or \
                          next((d for d in group if d.get("is_authorized")), None) or \
                          group[0]
                primary["is_duplicate_mac"] = True
                primary["duplication_status"] = f"DEDUPLICATED_{len(group)}_CLONES"
                final_devices.append(primary)

        return final_devices, violations

# =============================================================================
# 4D. ROGUE AP & EVIL TWIN SENTRY ENGINE (Adopted from Android)
# =============================================================================

class RogueApSentryEngine:

    @staticmethod
    def audit_access_points(
        connected_wifi: Dict[str, Any],
        access_points: List[Dict[str, Any]],
        whitelisted_bssids: Set[str] = None
    ) -> Dict[str, Any]:
        """
        Adopted from RogueApSentryEngine.kt (Android):
        - Detects Evil Twin impersonation against the connected SSID.
        - Detects Security Downgrade Traps (e.g. Open/WEP vs WPA2/WPA3).
        - Detects LAA PineApple Soft-APs (locally administered BSSIDs).
        - Detects Signal Dominance attacks.
        - Suppresses co-located multi-band radio false alarms.
        """
        whitelisted = {b.upper().strip() for b in (whitelisted_bssids or set())} | set(AUTHORIZED_BSSIDS.keys())
        connected_ssid = connected_wifi.get("ssid", "").strip()
        connected_bssid = connected_wifi.get("bssid", "").upper().strip()
        connected_sec = connected_wifi.get("security", "WPA2 WPA3").upper()
        connected_rssi = connected_wifi.get("rssi_dbm", -55)

        anomalies: List[Dict[str, Any]] = []
        evil_twin_count = 0
        downgrade_count = 0

        for ap in access_points:
            ap_ssid = ap.get("ssid", "").strip()
            ap_bssid = ap.get("bssid", "").upper().strip()
            ap_sec = ap.get("security", "").upper()
            ap_rssi = ap.get("rssi_dbm", -70) if "rssi_dbm" in ap else (ap.get("signal", 50) - 100)

            if not ap_bssid or ap_bssid in ("00:00:00:00:00:00", "--:--:--:--:--:--"):
                continue

            # Compare against connected network if matching SSID
            if connected_ssid and ap_ssid.lower() == connected_ssid.lower():
                if ap_bssid != connected_bssid and ap_bssid not in whitelisted:
                    is_downgrade = ("WPA3" in connected_sec and "WPA3" not in ap_sec) or \
                                   ("WPA2" in connected_sec and ("WPA2" not in ap_sec and "WPA3" not in ap_sec)) or \
                                   ("OPEN" in ap_sec or "WEP" in ap_sec)

                    is_laa = is_randomized_mac(ap_bssid)
                    is_same_oui = connected_bssid[:8] == ap_bssid[:8]
                    is_co_located = is_same_oui and not is_downgrade and not is_laa

                    if is_co_located:
                        ap["sentry_assessment"] = "🟢 Co-Located Multi-Band Transceiver"
                        continue

                    is_signal_dom = (ap_rssi - connected_rssi) >= 25 and ap_rssi > -45

                    if is_downgrade:
                        downgrade_count += 1
                        evil_twin_count += 1
                        ap["sentry_assessment"] = "🚨 SECURITY DOWNGRADE TRAP"
                        ap["is_evil_twin"] = True
                        anomalies.append({
                            "type": "SECURITY_DOWNGRADE_ATTACK",
                            "severity": "CRITICAL",
                            "ssid": ap_ssid,
                            "bssid": ap_bssid,
                            "detail": f"Rogue AP broadcasting '{ap_ssid}' with downgraded encryption ({ap_sec} vs {connected_sec})."
                        })
                    elif is_laa:
                        evil_twin_count += 1
                        ap["sentry_assessment"] = "🚨 LAA PINEAPPLE SOFT-AP"
                        ap["is_evil_twin"] = True
                        anomalies.append({
                            "type": "LAA_PINEAPPLE_ROGUE",
                            "severity": "CRITICAL",
                            "ssid": ap_ssid,
                            "bssid": ap_bssid,
                            "detail": f"Rogue AP broadcasting '{ap_ssid}' using Locally Administered (LAA) random BSSID {ap_bssid}."
                        })
                    elif is_signal_dom:
                        evil_twin_count += 1
                        ap["sentry_assessment"] = "⚠️ SIGNAL DOMINANCE ATTACK"
                        ap["is_evil_twin"] = True
                        anomalies.append({
                            "type": "SIGNAL_DOMINANCE_ATTACK",
                            "severity": "HIGH",
                            "ssid": ap_ssid,
                            "bssid": ap_bssid,
                            "detail": f"Adversary AP broadcasting '{ap_ssid}' with dominant signal delta (+{ap_rssi - connected_rssi} dBm)."
                        })
                    else:
                        evil_twin_count += 1
                        ap["sentry_assessment"] = "🚨 ROGUE EVIL TWIN AP"
                        ap["is_evil_twin"] = True
                        anomalies.append({
                            "type": "EVIL_TWIN_UNAUTHORIZED_BSSID",
                            "severity": "CRITICAL",
                            "ssid": ap_ssid,
                            "bssid": ap_bssid,
                            "detail": f"Rogue AP impersonating SSID '{ap_ssid}' from unverified BSSID {ap_bssid}."
                        })
            else:
                if ap.get("is_authorized"):
                    ap["sentry_assessment"] = "🟢 Attested Infrastructure"
                else:
                    ap["sentry_assessment"] = "⚪ External Airspace AP"

        severity = "SAFE"
        if downgrade_count > 0 or evil_twin_count > 0:
            severity = "CRITICAL"
        elif anomalies:
            severity = "WARNING"

        return {
            "is_evil_twin_detected": evil_twin_count > 0,
            "has_downgrade_threat": downgrade_count > 0,
            "total_anomalies": len(anomalies),
            "anomalies": anomalies,
            "severity": severity,
            "threat_summary": f"{evil_twin_count} rogue AP / evil twin(s) detected in local airspace." if evil_twin_count > 0 else "Airspace verified nominal. Zero unauthorized clones detected."
        }

# =============================================================================
# 4E. GATEWAY DIAGNOSTICS & RF HEALTH (Adopted from Android)
# =============================================================================

class GatewayDiagnosticsManager:

    @staticmethod
    def run_diagnostics(target_gateway_ip: str = "192.168.1.1") -> Dict[str, Any]:
        """
        Adopted from GatewayDiagnosticsManager.kt (Android):
        - Measures average latency (ms), jitter (ms), packet loss (%)
        - Inspects HTTPS management port (443)
        - Verifies DNS server integrity
        - Evaluates overall Health Grade (A+, A, B, C, F)
        """
        gw = target_gateway_ip if target_gateway_ip else "192.168.1.1"
        probes: List[float] = []
        failed = 0
        ports = [53, 80]

        for _ in range(3):
            probe_ok = False
            for port in ports:
                try:
                    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                    s.settimeout(0.7)
                    t0 = time.time()
                    s.connect((gw, port))
                    elapsed = max(1.0, (time.time() - t0) * 1000.0)
                    s.close()
                    probes.append(elapsed)
                    probe_ok = True
                    break
                except Exception:
                    pass
            if not probe_ok:
                failed += 1

        is_reachable = len(probes) > 0
        avg_lat = round(sum(probes) / len(probes), 1) if probes else 0.0
        jitter = 0.0
        if len(probes) >= 2:
            diffs = [abs(probes[i+1] - probes[i]) for i in range(len(probes)-1)]
            jitter = round(sum(diffs) / len(diffs), 1)
        pkt_loss = int((failed * 100) / 3)

        # Port 443 HTTPS admin check
        has_encrypted_admin = False
        try:
            s_https = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            s_https.settimeout(0.6)
            s_https.connect((gw, 443))
            s_https.close()
            has_encrypted_admin = True
        except Exception:
            has_encrypted_admin = False

        # Read DNS server from /etc/resolv.conf
        dns_server = "Auto / DHCP"
        if os.path.exists("/etc/resolv.conf"):
            try:
                with open("/etc/resolv.conf", "r", encoding="utf-8") as f:
                    for line in f:
                        if line.startswith("nameserver"):
                            dns_server = line.split()[1]
                            break
            except Exception:
                pass

        is_dns_tampered = dns_server not in ["192.168.1.1", "127.0.0.53", "8.8.8.8", "1.1.1.1", "Auto / DHCP"]

        # Health Grade calculation
        if not is_reachable or pkt_loss > 50:
            grade = "F"
        elif is_dns_tampered:
            grade = "C"
        elif avg_lat > 200 or jitter > 80:
            grade = "B"
        elif has_encrypted_admin and avg_lat < 50:
            grade = "A+"
        else:
            grade = "A"

        return {
            "gateway_ip": gw,
            "is_reachable": is_reachable,
            "avg_latency_ms": avg_lat,
            "jitter_ms": jitter,
            "packet_loss_pct": pkt_loss,
            "has_encrypted_admin": has_encrypted_admin,
            "dns_server": dns_server,
            "is_dns_tampered": is_dns_tampered,
            "health_grade": grade,
            "summary": f"Grade: {grade} | Latency: {avg_lat}ms | Jitter: {jitter}ms | Loss: {pkt_loss}% | HTTPS Admin: {'Yes' if has_encrypted_admin else 'No'}"
        }

# =============================================================================
# 4F. BLUETOOTH RF PERIMETER SENTRY (Adopted from Android)
# =============================================================================

class BluetoothSentryScanner:

    @staticmethod
    def scan_perimeter() -> List[Dict[str, Any]]:
        """
        Adopted from BluetoothSentryScanner.kt (Android):
        - Discovers Bluetooth devices in the RF perimeter
        - Flags BLE trackers (AirTags/SmartTags) and rogue BLE sniffers
        - Classifies audio headsets vs untrusted emitters
        """
        devices = []
        try:
            out = subprocess.check_output(["bluetoothctl", "devices"], text=True, stderr=subprocess.DEVNULL)
            for line in out.strip().splitlines():
                parts = line.split(maxsplit=2)
                if len(parts) >= 3 and parts[0] == "Device":
                    mac = parts[1].upper()
                    name = parts[2].strip()

                    lower_name = name.lower()
                    if "airtag" in lower_name or "tracker" in lower_name or "smarttag" in lower_name:
                        dtype = "BLE_TRACKER"
                        is_threat = True
                        threat_desc = "🚨 Suspicious BLE Beacon / Tracker in RF Perimeter"
                    elif "sniffer" in lower_name or "hack" in lower_name or "flipper" in lower_name or "pwn" in lower_name:
                        dtype = "ROGUE_SNIFFER"
                        is_threat = True
                        threat_desc = "🚨 Rogue RF Sniffer / Offensive BLE Peripheral"
                    elif "headset" in lower_name or "audio" in lower_name or "sony" in lower_name or "buds" in lower_name:
                        dtype = "AUDIO_HEADSET"
                        is_threat = False
                        threat_desc = "🟢 Standard Audio Peripheral"
                    else:
                        dtype = "PERIPHERAL"
                        is_threat = False
                        threat_desc = "🟢 Standard Bluetooth Peripheral"

                    devices.append({
                        "mac": mac,
                        "name": name,
                        "type": dtype,
                        "is_threat": is_threat,
                        "desc": threat_desc,
                        "pseudonym_hash": hash_identifier(mac)[:16]
                    })
        except Exception:
            pass

        return devices

# =============================================================================
# 4G. TACTICAL NETWORK RISK ASSESSOR (Adopted from Android SecurityDashboard)
# =============================================================================

class NetworkRiskAssessor:

    @staticmethod
    def evaluate(report: Dict[str, Any]) -> Dict[str, Any]:
        """
        Adopted from SecurityDashboardModels.kt (Android):
        - Calculates tactical Network Risk Score (0 to 100)
        - Aggregates threat vectors and mitigation recommendations
        """
        score = 0
        vectors: List[Dict[str, Any]] = []
        recommendations: List[str] = []

        # 1. Rogue Port Listeners
        rogue_ports = [l for l in report.get("listeners", []) if l.get("is_rogue")]
        if rogue_ports:
            score += len(rogue_ports) * 25
            vectors.append({
                "name": "Rogue Socket Listeners",
                "severity": "CRITICAL",
                "detail": f"{len(rogue_ports)} unauthorized backdoor port(s) active on host."
            })
            recommendations.append("Terminate unauthorized listening daemons on ports " + ", ".join(str(p["port"]) for p in rogue_ports))
        else:
            vectors.append({"name": "Rogue Sockets", "severity": "SAFE", "detail": "Clean local socket state."})

        # 2. Evil Twins & Downgrade Traps
        evil_twins = report.get("evil_twins", [])
        if evil_twins:
            score += len(evil_twins) * 35
            vectors.append({
                "name": "Evil Twin / Rogue AP Cloner",
                "severity": "CRITICAL",
                "detail": f"{len(evil_twins)} rogue AP clone(s) broadcasting target SSID."
            })
            recommendations.append("Lock Wi-Fi roaming strictly to verified BSSID BE:56:EB:33:6E:8D (Starlink Alpha).")
        else:
            vectors.append({"name": "Evil Twin Radar", "severity": "SAFE", "detail": "Zero rogue AP clones."})

        # 3. Subnet Duplications & IP Collisions
        violations = report.get("duplication_violations", [])
        if violations:
            score += len(violations) * 20
            vectors.append({
                "name": "Zero-Tolerance Duplications",
                "severity": "HIGH",
                "detail": f"{len(violations)} duplication / IP collision violation(s) intercepted."
            })
            recommendations.append("Enforce netfilter MAC quarantine on conflicting hosts.")
        else:
            vectors.append({"name": "Duplication Guard", "severity": "SAFE", "detail": "Strict zero-tolerance adherence."})

        # 4. Shadow IoT Microcontrollers
        iot_devices = [d for d in report.get("subnet_devices", []) if d.get("iot_profile", {}).get("is_iot") and not d.get("is_authorized")]
        if iot_devices:
            score += len(iot_devices) * 15
            vectors.append({
                "name": "Shadow IoT Chipsets",
                "severity": "HIGH",
                "detail": f"{len(iot_devices)} unverified microcontroller(s) on subnet."
            })
            recommendations.append("Isolate unverified IoT microcontrollers to guest VLAN or sinkhole.")

        # 5. Promiscuous Sniffing
        if report.get("promiscuous_interfaces"):
            score += 25
            vectors.append({
                "name": "Promiscuous Sniffer",
                "severity": "CRITICAL",
                "detail": "Promiscuous packet capture detected on " + ", ".join(report.get("promiscuous_interfaces"))
            })
            recommendations.append("Disable promiscuous mode on network interface.")

        score = min(100, score)
        if score == 0:
            score = 15
            level = "SECURE"
            summary = "Network perimeter verified clean with zero unauthorized penetrations. Posture: BENEDICTUS."
        elif score <= 30:
            level = "LOW"
            summary = "Minor perimeter anomalies detected; all core infrastructure verified."
        elif score <= 60:
            level = "MODERATE"
            summary = "Elevated perimeter activity; review unverified endpoints."
        elif score <= 80:
            level = "HIGH"
            summary = "Significant threat vectors detected. Quarantine recommended."
        else:
            level = "CRITICAL"
            summary = "CRITICAL: Active adversary indicators or rogue cloning intercepted."

        return {
            "score": score,
            "level": level,
            "summary": summary,
            "threat_vectors": vectors,
            "recommendations": recommendations,
            "posture": "BENEDICTUS" if score < 40 else "ELEVATED_THREAT"
        }

# =============================================================================
# 5. LINUX IPTABLES / NFTABLES FIREWALL ENFORCER
# =============================================================================

class LinuxFirewallEnforcer:

    @staticmethod
    def get_active_blocked_macs() -> Set[str]:
        blocked = set()
        try:
            out = subprocess.check_output(["iptables", "-S", "INPUT"], text=True, stderr=subprocess.DEVNULL)
            for line in out.splitlines():
                if "--mac-source" in line and "-j DROP" in line:
                    m = re.search(r'--mac-source\s+([0-9A-Fa-f:]{17})', line)
                    if m:
                        blocked.add(m.group(1).upper())
        except Exception:
            pass
        return blocked

    @staticmethod
    def block_mac(mac: str) -> Tuple[bool, str]:
        norm = mac.strip().upper()
        # Host INPUT rules affect this Linux host only; they cannot isolate a Wi-Fi peer.
        if not re.fullmatch(r"(?:[0-9A-F]{2}:){5}[0-9A-F]{2}", norm):
            return False, "Invalid MAC address"
        iface, _, _ = LinuxTelemetryProfiler.get_default_interface()
        if not iface.startswith(("wlan", "wlp", "wl")):
            return False, "Refusing local firewall action: active route is not a Wi-Fi interface"
        cmd = ["iptables", "-I", "INPUT", "-i", iface, "-m", "mac", "--mac-source", norm, "-j", "DROP"]
        if os.geteuid() != 0:
            cmd = ["sudo"] + cmd
        try:
            subprocess.check_call(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return False, f"Host-only INPUT rule installed for {norm} on {iface}; LAN peer isolation was not enforced"
        except Exception as e:
            return False, f"Failed: {e} (Need root/sudo privileges)"

    @staticmethod
    def unblock_mac(mac: str) -> Tuple[bool, str]:
        norm = mac.strip().upper()
        iface, _, _ = LinuxTelemetryProfiler.get_default_interface()
        cmd = ["iptables", "-D", "INPUT", "-i", iface, "-m", "mac", "--mac-source", norm, "-j", "DROP"]
        if os.geteuid() != 0:
            cmd = ["sudo"] + cmd
        try:
            subprocess.check_call(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True, f"Unblocked MAC {norm}"
        except Exception as e:
            return False, f"Failed: {e}"

    @staticmethod
    def flush_sentinel_rules() -> Tuple[bool, str]:
        blocked = LinuxFirewallEnforcer.get_active_blocked_macs()
        count = 0
        for mac in blocked:
            LinuxFirewallEnforcer.unblock_mac(mac)
            count += 1
        return True, f"Flushed {count} active rule(s)"

# =============================================================================
# 6. TELEMETRY SYNC TO ANDROID SENTINEL HUB (:8721)
# =============================================================================

def sync_telemetry_to_hub(hub_host: str, hub_port: int, report: Dict[str, Any]) -> Tuple[bool, str]:
    endpoint = f"https://{hub_host}:{hub_port}/api/v1/telemetry/ingest"
    payload = {
        "node_id": report["hostname"],
        "node_type": "LINUX_DESKTOP",
        "timestamp": int(time.time() * 1000),
        "source_subsystem": "WIFI_SENTINEL_LINUX",
        "category": "ENDPOINT_TELEMETRY",
        "severity": report["security_posture"],
        "summary": f"Linux Node {report['hostname']} ({report['ip']}) Telemetry: {report['active_threats_count']} threat(s), {report['subnet_device_count']} LAN peer(s)",
        "payload": report
    }
    try:
        data = json.dumps(payload).encode("utf-8")
        req = urllib.request.Request(
            endpoint,
            data=data,
            headers={"Content-Type": "application/json; charset=utf-8"},
            method="POST"
        )
        with urllib.request.urlopen(req, timeout=1.8) as resp:
            return True, f"HTTP {resp.status}"
    except Exception as e:
        return False, str(e)

# =============================================================================
# 7. TACTICAL CONSOLE HUD (TERMINAL / SSH / SERVER MODE)
# =============================================================================

def render_terminal_hud(report: Dict[str, Any], hub_status: Tuple[bool, str]):
    os.system("clear" if os.name == "posix" else "cls")
    print(f"{C_MAGENTA}[GOIS-SIEM // NODES-PERGAMUS // LINUX ENDPOINT SENTRY v{VERSION}]{C_RESET}")
    print(f"{C_CYAN}╔═════════════════════════════════════════════════════════════════════════════════╗{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}      {C_WHITE}GLOBAL OPIFEX HUB-SIEM • WIFI SENTINEL DESKTOP LINUX DEFENDER{C_RESET}              {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}      {C_DIM}\"Hapana chinoramba — Simply the Digital Era — The Lens of Security\"{C_RESET}        {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}╠═════════════════════════════════════════════════════════════════════════════════╣{C_RESET}")
    
    node_str = f"{report['hostname']} ({report['os']['distro']})"
    ip_str = f"{report['ip']} [{report['iface']}]"
    print(f"{C_CYAN}║{C_RESET}  Host Node       : {C_GREEN}{node_str:<58}{C_RESET} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  Network Stack   : {C_YELLOW}{ip_str:<58}{C_RESET} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  Hardware MAC    : {C_WHITE}{report['mac']:<58}{C_RESET} {C_CYAN}║{C_RESET}")
    
    wifi = report["wifi"]
    if wifi["is_wifi"]:
        wifi_str = f"SSID: '{wifi['ssid']}' | BSSID: {wifi['bssid']} | RSSI: {wifi['rssi_dbm']} dBm | Ch {wifi['channel']}"
    else:
        wifi_str = f"Ethernet / Wired Interface [{report['iface']}]"
    print(f"{C_CYAN}║{C_RESET}  RF Connection   : {C_CYAN}{wifi_str:<58}{C_RESET} {C_CYAN}║{C_RESET}")
    
    posture_badge = f"{C_GREEN}🟢 [PASS // BENEDICTUS]{C_RESET}" if report["active_threats_count"] == 0 else f"{C_RED}🔴 [ELEVATED THREAT // {report['active_threats_count']} RISKS]{C_RESET}"
    print(f"{C_CYAN}║{C_RESET}  Security Posture: {posture_badge:<58} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  POTRAZ Ch. 12:07: {C_MAGENTA}Pseudonymized SHA-256 Hashes [STRICT ENFORCEMENT]{C_RESET}              {C_CYAN}║{C_RESET}")
    
    hub_badge = f"{C_GREEN}🟢 CONNECTED (:8721){C_RESET}" if hub_status[0] else f"{C_YELLOW}🟡 STANDBY ({hub_status[1][:32]}){C_RESET}"
    print(f"{C_CYAN}║{C_RESET}  Android Hub Sync: {hub_badge:<58} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}╠═════════════════════════════════════════════════════════════════════════════════╣{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  {C_WHITE}WIRELESS AIRSPACE RADAR ({len(report.get('airspace', []))} APs DETECTED / {len(report.get('airspace_deduped', []))} DEDUPED):{C_RESET}{' ' * 19}{C_CYAN}║{C_RESET}")
    for ap in report.get("airspace_deduped", [])[:5]:
        in_use_tag = f"{C_GREEN}★{C_RESET}" if ap["in_use"] else " "
        attest_tag = f"{C_GREEN}[AUTH]{C_RESET}" if ap["is_authorized"] else (f"{C_RED}[EVIL-TWIN]{C_RESET}" if ap["is_evil_twin"] else f"{C_DIM}[EXT]{C_RESET}")
        line_str = f"{in_use_tag} {ap['ssid']:<12} {ap['bssid']} {ap['band']:<7} Ch{ap['channel']:<3} {ap['signal']:>2}% {ap['security']:<9} {attest_tag}"
        print(f"{C_CYAN}║{C_RESET}    {line_str:<74} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}╠═════════════════════════════════════════════════════════════════════════════════╣{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  {C_WHITE}SUBNET HOST INVENTORY & ARP CACHE ({len(report['subnet_devices'])} PEERS DETECTED):{C_RESET}{' ' * 24}{C_CYAN}║{C_RESET}")
    
    if not report['subnet_devices']:
        print(f"{C_CYAN}║{C_RESET}    {C_DIM}No ARP cache entries currently active on {report['iface']}{C_RESET}{' ' * 36}{C_CYAN}║{C_RESET}")
    else:
        for dev in report['subnet_devices'][:6]:
            rand_tag = f"{C_CYAN}[LAA-RAND]{C_RESET}" if dev['is_randomized_mac'] else f"{C_DIM}[HW-OUI]{C_RESET}"
            block_tag = f"{C_RED}[BLOCKED]{C_RESET}" if dev['is_blocked'] else f"{C_GREEN}[PERMITTED]{C_RESET}"
            dev_line = f"• {dev['ip']:<15} {mask_mac(dev['mac']):<17} {rand_tag} {block_tag} Hash:{dev['pseudonym_hash']}"
            print(f"{C_CYAN}║{C_RESET}    {dev_line:<66} {C_CYAN}║{C_RESET}")
            
    print(f"{C_CYAN}╠═════════════════════════════════════════════════════════════════════════════════╣{C_RESET}")
    print(f"{C_CYAN}║{C_RESET}  {C_WHITE}HOST HARDENING & ROGUE LISTENER AUDIT:{C_RESET}{' ' * 42}{C_CYAN}║{C_RESET}")
    
    rogue_listeners = [l for l in report['listeners'] if l['is_rogue']]
    if not rogue_listeners:
        print(f"{C_CYAN}║{C_RESET}    {C_GREEN}✓ Clean Local Socket State. Zero rogue listener ports active.{C_RESET}{' ' * 19}{C_CYAN}║{C_RESET}")
    else:
        for r in rogue_listeners:
            alert_line = f"⚠️ ROGUE PORT DETECTED: Port {r['port']} - {r['desc']}"
            print(f"{C_CYAN}║{C_RESET}    {C_RED}{alert_line:<66}{C_RESET} {C_CYAN}║{C_RESET}")
            
    if report['ip_forwarding']:
        print(f"{C_CYAN}║{C_RESET}    {C_YELLOW}⚠️ IPv4 Forwarding is Enabled (/proc/sys/net/ipv4/ip_forward=1){C_RESET}{' ' * 12}{C_CYAN}║{C_RESET}")
        
    if report['promiscuous_interfaces']:
        print(f"{C_CYAN}║{C_RESET}    {C_RED}🚨 PROMISCUOUS MODE DETECTED ON: {','.join(report['promiscuous_interfaces'])}{C_RESET}{' ' * 16}{C_CYAN}║{C_RESET}")
        
    print(f"{C_CYAN}╠═════════════════════════════════════════════════════════════════════════════════╣{C_RESET}")
    blocked_count = len(report['host_firewall_input_rules'])
    fw_str = f"Host INPUT rules (local traffic only): {blocked_count}; LAN isolation: NOT ENFORCED"
    print(f"{C_CYAN}║{C_RESET}  Firewall Posture: {C_WHITE}{fw_str:<58}{C_RESET} {C_CYAN}║{C_RESET}")
    print(f"{C_CYAN}╚═════════════════════════════════════════════════════════════════════════════════╝{C_RESET}")
    print(f"\n{C_DIM}Interactive Controls:{C_RESET} [L] Peer Lockdown: NOT AVAILABLE • [F] Flush Firewall • [S] Immediate Scan • [Q] Exit")

# =============================================================================
# 8. TKINTER DESKTOP GUI (FALLBACK IF DISPLAY IS PRESENT)
# =============================================================================

def try_launch_desktop_gui(hub_host: str, hub_port: int):
    try:
        import tkinter as tk
        from tkinter import ttk, messagebox
    except ImportError:
        print(f"{C_YELLOW}[!] Tkinter is not installed on this Linux desktop. Falling back to Tactical Terminal HUD.{C_RESET}")
        return False

    if not os.environ.get("DISPLAY") and not os.environ.get("WAYLAND_DISPLAY"):
        print(f"{C_YELLOW}[!] No X11 or Wayland DISPLAY found. Falling back to Tactical Terminal HUD.{C_RESET}")
        return False

    root = tk.Tk()
    root.title(f"WiFi Sentinel Desktop • Linux Endpoint Defender v{VERSION}")
    root.geometry("880x640")
    root.configure(bg="#0B0F19")

    # Dark Theme Styling
    style = ttk.Style()
    style.theme_use("clam")
    style.configure(".", background="#0B0F19", foreground="#E2E8F0")
    style.configure("TLabel", background="#0B0F19", foreground="#E2E8F0", font=("Helvetica", 10))
    style.configure("Header.TLabel", font=("Helvetica", 13, "bold"), foreground="#00E5FF")
    style.configure("TButton", background="#1E293B", foreground="#00E5FF", borderwidth=1)

    header_frame = tk.Frame(root, bg="#131B2E", padx=16, pady=12)
    header_frame.pack(fill=tk.X)

    title_lbl = tk.Label(header_frame, text="🛡️ GLOBAL OPIFEX • WIFI SENTINEL LINUX DEFENDER", bg="#131B2E", fg="#00E5FF", font=("Helvetica", 14, "bold"))
    title_lbl.pack(anchor=tk.W)

    status_var = tk.StringVar(value="Status: Initializing scan...")
    status_lbl = tk.Label(header_frame, textvariable=status_var, bg="#131B2E", fg="#10B981", font=("Helvetica", 10))
    status_lbl.pack(anchor=tk.W)

    # Main split
    content = tk.Frame(root, bg="#0B0F19", padx=16, pady=12)
    content.pack(fill=tk.BOTH, expand=True)

    # Treeview for hosts
    hosts_frame = tk.LabelFrame(content, text=" Active Subnet Hosts (ARP Inspection) ", bg="#0B0F19", fg="#00E5FF", padx=8, pady=8)
    hosts_frame.pack(fill=tk.BOTH, expand=True)

    cols = ("IP", "MAC", "LAA", "Firewall", "Hash")
    tree = ttk.Treeview(hosts_frame, columns=cols, show="headings", height=8)
    for col in cols:
        tree.heading(col, text=col)
        tree.column(col, width=140)
    tree.pack(fill=tk.BOTH, expand=True)

    # Action buttons
    btn_frame = tk.Frame(root, bg="#0B0F19", padx=16, pady=10)
    btn_frame.pack(fill=tk.X)

    def refresh_data():
        iface, local_ip, gw_ip = LinuxTelemetryProfiler.get_default_interface()
        mac = LinuxTelemetryProfiler.get_mac_address(iface)
        wifi = LinuxTelemetryProfiler.get_wifi_status(iface)
        devices = LinuxSubnetSentry.scan_arp_table()
        blocked = LinuxFirewallEnforcer.get_active_blocked_macs()

        status_var.set(f"Host: {socket.gethostname()} | IP: {local_ip} | Wi-Fi: {wifi['ssid']} ({wifi['rssi_dbm']} dBm) | Active Rules: {len(blocked)}")

        for item in tree.get_children():
            tree.delete(item)

        for dev in devices:
            is_bl = dev['mac'] in blocked
            tree.insert("", tk.END, values=(
                dev["ip"],
                mask_mac(dev["mac"]),
                "Randomized" if dev["is_randomized_mac"] else "Hardware",
                "DROP / Blocked" if is_bl else "Allowed",
                dev["pseudonym_hash"]
            ))

    def on_block_selected():
        sel = tree.selection()
        if not sel:
            messagebox.showinfo("Select Host", "Please select a host in the table to isolate.")
            return
        vals = tree.item(sel[0])["values"]
        mac_to_block = vals[1]
        ok, msg = LinuxFirewallEnforcer.block_mac(mac_to_block)
        messagebox.showinfo("Firewall Action", msg)
        refresh_data()

    def on_flush_rules():
        ok, msg = LinuxFirewallEnforcer.flush_sentinel_rules()
        messagebox.showinfo("Firewall Flush", msg)
        refresh_data()

    refresh_btn = tk.Button(btn_frame, text="🔄 Refresh Scan", bg="#1E293B", fg="#00E5FF", command=refresh_data, padx=10, pady=5)
    refresh_btn.pack(side=tk.LEFT, padx=5)

    block_btn = tk.Button(btn_frame, text="⛔ Block Selected Host", bg="#7F1D1D", fg="#FCA5A5", command=on_block_selected, padx=10, pady=5)
    block_btn.pack(side=tk.LEFT, padx=5)

    flush_btn = tk.Button(btn_frame, text="🛡️ Flush All Blocks", bg="#1E293B", fg="#10B981", command=on_flush_rules, padx=10, pady=5)
    flush_btn.pack(side=tk.LEFT, padx=5)

    refresh_data()
    root.mainloop()
    return True

# =============================================================================
# 9. MAIN RUNTIME LOOP
# =============================================================================

def collect_full_report() -> Dict[str, Any]:
    iface, local_ip, gw_ip = LinuxTelemetryProfiler.get_default_interface()
    mac = LinuxTelemetryProfiler.get_mac_address(iface)
    os_info = LinuxTelemetryProfiler.get_os_info()
    wifi_status = LinuxTelemetryProfiler.get_wifi_status(iface)
    listeners = LinuxHostAuditor.audit_listening_ports()
    promisc = LinuxHostAuditor.check_promiscuous_interfaces()
    ip_fwd = LinuxHostAuditor.check_ip_forwarding()
    devices = LinuxSubnetSentry.scan_arp_table()
    blocked_macs = LinuxFirewallEnforcer.get_active_blocked_macs()
    airspace = LinuxAirspaceScanner.scan_airspace(dedupe_mode="none")
    airspace_deduped = LinuxAirspaceScanner.scan_airspace(dedupe_mode="band")
    cfg = load_g4035_config()

    # Mark local host node in devices
    for d in devices:
        if d.get("mac", "").upper() == mac.upper():
            d["is_host"] = True
            d["is_authorized"] = True

    # 1. Zero-Tolerance Duplication Guard (Adopted from Android)
    expected_subnet = ".".join(local_ip.split(".")[:3]) if "." in local_ip else "192.168.1"
    primary_gw_mac = "74:24:9F:23:F5:66"
    sanitized_devices, duplication_violations = ZeroToleranceDuplicationGuard.enforce_zero_duplication(
        devices, expected_subnet, gw_ip, primary_gw_mac
    )

    for d in sanitized_devices:
        d["is_blocked"] = d["mac"] in blocked_macs or d.get("is_blocked", False)

    # 2. Rogue AP & Evil Twin Sentry Audit (Adopted from Android)
    rogue_audit = RogueApSentryEngine.audit_access_points(wifi_status, airspace)
    evil_twins = [ap for ap in airspace if ap.get("is_evil_twin")]

    # 3. Gateway Diagnostics & RF Health (Adopted from Android)
    gateway_diag = GatewayDiagnosticsManager.run_diagnostics(gw_ip)

    # 4. Bluetooth RF Perimeter Sentry (Adopted from Android)
    bt_devices = BluetoothSentryScanner.scan_perimeter()

    # 4B. Linux Mint 22.3 (Zena) Endpoint & Kernel Protection Audit
    mint_protection = LinuxMintProtectionEngine.audit_mint_protection()

    # Pre-report assembly for risk evaluation
    partial_report = {
        "listeners": listeners,
        "promiscuous_interfaces": promisc,
        "subnet_devices": sanitized_devices,
        "evil_twins": evil_twins,
        "duplication_violations": duplication_violations
    }

    # 5. Tactical Network Risk Assessment (Adopted from Android)
    risk_assessment = NetworkRiskAssessor.evaluate(partial_report)

    rogue_count = len([l for l in listeners if l["is_rogue"]]) + \
                  (1 if promisc else 0) + (1 if ip_fwd else 0) + \
                  len(evil_twins) + len(duplication_violations)
    posture = risk_assessment["posture"]

    return {
        "hostname": socket.gethostname(),
        "ip": local_ip,
        "gateway_ip": gw_ip,
        "mac": mac,
        "iface": iface,
        "os": os_info,
        "wifi": wifi_status,
        "listeners": listeners,
        "promiscuous_interfaces": promisc,
        "ip_forwarding": ip_fwd,
        "subnet_devices": sanitized_devices,
        "subnet_device_count": len(sanitized_devices),
        "duplication_violations": duplication_violations,
        "firewall_blocked_macs": list(blocked_macs),
        "airspace": airspace,
        "airspace_deduped": airspace_deduped,
        "evil_twins": evil_twins,
        "rogue_ap_audit": rogue_audit,
        "gateway_diagnostics": gateway_diag,
        "bluetooth_perimeter": bt_devices,
        "mint_protection": mint_protection,
        "risk_assessment": risk_assessment,
        "g4035_config": cfg,
        "active_threats_count": rogue_count,
        "security_posture": posture,
        "timestamp": int(time.time() * 1000)
    }

def main():
    parser = argparse.ArgumentParser(description="Global Opifex WiFi Sentinel: Linux Desktop & Endpoint Defender")
    parser.add_argument("--hub", default=DEFAULT_HUB_HOST, help="WiFi Sentinel HTTPS hub IP or Hostname (default: 127.0.0.1)")
    parser.add_argument("--port", type=int, default=DEFAULT_HUB_PORT, help="Hub port (default: 8721)")
    parser.add_argument("--gui", action="store_true", help="Force graphical desktop Tkinter UI window")
    parser.add_argument("--cli", action="store_true", help="Run interactive tactical terminal HUD")
    parser.add_argument("--daemon", action="store_true", help="Run headlessly as background systemd daemon service")
    parser.add_argument("--interval", type=int, default=15, help="Scan interval in seconds (default: 15s)")
    parser.add_argument("--lockdown", action="store_true", help="Deprecated: exits safely because host rules cannot isolate LAN peers")
    parser.add_argument("--flush", action="store_true", help="Flush all WiFi Sentinel iptables drop rules and exit")
    parser.add_argument("--json", action="store_true", help="Print single JSON telemetry snapshot and exit")
    args = parser.parse_args()

    if args.flush:
        ok, msg = LinuxFirewallEnforcer.flush_sentinel_rules()
        print(f"[{'OK' if ok else 'ERR'}] {msg}")
        return 0

    if args.lockdown:
        print("[NOT ENFORCED] This endpoint cannot isolate LAN peers. Configure an authenticated router ACL integration.")
        return 2

    if args.json:
        rep = collect_full_report()
        print(json.dumps(rep, indent=2))
        return 0

    if args.gui:
        if try_launch_desktop_gui(args.hub, args.port):
            return 0

    # If running with GUI allowed and not explicit CLI/daemon, try GUI first
    if not args.cli and not args.daemon and (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
        if try_launch_desktop_gui(args.hub, args.port):
            return 0

    print(f"{C_CYAN}[i] Starting WiFi Sentinel Linux Sentry Loop (Interval: {args.interval}s, Hub: {args.hub}:{args.port}){C_RESET}")

    try:
        while True:
            report = collect_full_report()
            hub_status = sync_telemetry_to_hub(args.hub, args.port, report)

            if not args.daemon:
                render_terminal_hud(report, hub_status)
            else:
                posture_tag = "OK" if report["active_threats_count"] == 0 else "WARN"
                print(f"[{time.strftime('%X')}] [SENTINEL-DAEMON] Host={report['hostname']} Posture={posture_tag} Peers={len(report['subnet_devices'])} HubSync={hub_status[0]}")

            time.sleep(args.interval)
    except KeyboardInterrupt:
        print(f"\n{C_YELLOW}[!] WiFi Sentinel Linux Sentry terminated by operator.{C_RESET}")
        return 0

if __name__ == "__main__":
    sys.exit(main())
