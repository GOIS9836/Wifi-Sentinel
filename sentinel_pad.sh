#!/usr/bin/env bash
# Wifi-Sentinel Terminal Script Pad (Node Pergamus-KK8)
set -u

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

run_tests() {
  python3 "$ROOT_DIR/run_mac_sanitizer_test.py"
}

run_status() {
  git -C "$ROOT_DIR" status -s
}

check_ports() {
  echo "Checking /proc/net/tcp for rogue listeners (5555, 4444, 1337, 31337)..."
  grep -E ":15B3 |:115C |:0539 |:7A69 " /proc/net/tcp /proc/net/tcp6 2>/dev/null || echo "Clean: no watched rogue ports listening."
}

run_guardrails() {
  if [ -f "$ROOT_DIR/sentinel_guardrails.py" ]; then
    python3 "$ROOT_DIR/sentinel_guardrails.py"
  else
    echo "sentinel_guardrails.py not found."
  fi
}

check_ioc() {
  local log_dir="$ROOT_DIR/logs"
  local log_file="$log_dir/sentinel_ioc.log"
  local ts
  ts="$(date -Iseconds)"
  local alerts=0

  mkdir -p "$log_dir"
  echo "=== Wifi-Sentinel IoC Scan ($ts) ===" | tee -a "$log_file"

  echo "[1/3] Rogue TCP Listeners (5555, 4444, 1337, 31337):" | tee -a "$log_file"
  local ports_hit
  ports_hit="$(grep -E ":15B3 |:115C |:0539 |:7A69 " /proc/net/tcp /proc/net/tcp6 2>/dev/null || true)"
  if [ -n "$ports_hit" ]; then
    echo "  ALERT: $ports_hit" | tee -a "$log_file"
    alerts=$((alerts + 1))
  else
    echo "  OK: No watched rogue ports listening." | tee -a "$log_file"
  fi

  echo "[2/3] Root / su Binaries:" | tee -a "$log_file"
  local found_su=0
  for p in /system/app/Superuser.apk /sbin/su /system/bin/su /system/xbin/su /data/local/xbin/su /data/local/bin/su /data/local/su; do
    if [ -e "$p" ]; then
      echo "  ALERT: Found $p" | tee -a "$log_file"
      found_su=1
      alerts=$((alerts + 1))
    fi
  done
  [ "$found_su" -eq 0 ] && echo "  OK: No standard su binaries found." | tee -a "$log_file"

  echo "[3/3] Virtual Containers & Modded Clones (pm):" | tee -a "$log_file"
  if command -v pm >/dev/null 2>&1; then
    local pkg_hit
    pkg_hit="$(pm list packages 2>/dev/null | grep -iE "parallel|virtualxposed|gbwhatsapp|fmwhatsapp" || true)"
    if [ -n "$pkg_hit" ]; then
      echo "  ALERT: $pkg_hit" | tee -a "$log_file"
      alerts=$((alerts + 1))
    else
      echo "  OK: No watched container/clone packages." | tee -a "$log_file"
    fi
  else
    echo "  SKIP: 'pm' not available in this shell." | tee -a "$log_file"
  fi

  if [ "$alerts" -gt 0 ]; then
    echo "STATUS: ALERT ($alerts finding(s)) -> exit 1" | tee -a "$log_file"
    return 1
  fi
  echo "STATUS: BENEDICTUS (0 findings) -> exit 0" | tee -a "$log_file"
  return 0
}

run_netmanage() {
  local cfg="$ROOT_DIR/g4035_sentinel_config.json"
  local log_dir="$ROOT_DIR/logs"
  local log_file="$log_dir/sentinel_netmanage.log"
  local ts
  ts="$(date -Iseconds)"

  mkdir -p "$log_dir"
  echo "=== Wifi-Sentinel NetManager ($ts) ===" | tee -a "$log_file"

  if [ ! -f "$cfg" ]; then
    echo "Config not found: $cfg" | tee -a "$log_file"
    return 1
  fi

  python3 -c '
import json, subprocess, sys
with open(sys.argv[1]) as f:
    data = json.load(f)
targets = [(g["gatewayIp"], g.get("label", "Gateway")) for g in data.get("trustedGateways", [])]
targets += [(e["ip"], e.get("role", "Endpoint")) for e in data.get("whitelistedEndpoints", [])]
for ip, role in targets:
    res = subprocess.run(["ping", "-c", "1", "-W", "1", ip], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    status = "ONLINE " if res.returncode == 0 else "OFFLINE"
    print(f"  [{status}] {ip:<15} — {role}")
' "$cfg" | tee -a "$log_file"
}

case "${1:-}" in
  test)      run_tests ;;
  status)    run_status ;;
  ports)     check_ports ;;
  guard)     run_guardrails ;;
  ioc)       check_ioc ;;
  netmanage) run_netmanage ;;
  "")
    echo "=== Wifi-Sentinel Script Pad ==="
    echo "1) Run Test Battery (run_mac_sanitizer_test.py)"
    echo "2) Git Status"
    echo "3) Check Rogue TCP Ports (5555/4444/1337/31337)"
    echo "4) Run Sentinel Guardrails"
    echo "5) Run IoC Scan (Ports, Root, Clones)"
    echo "6) Run NetManager (G_4035 Endpoint Check)"
    echo "q) Quit"
    read -rp "Select [1-6/q]: " choice
    case "$choice" in
      1) run_tests ;;
      2) run_status ;;
      3) check_ports ;;
      4) run_guardrails ;;
      5) check_ioc ;;
      6) run_netmanage ;;
      q|Q) exit 0 ;;
      *) echo "Invalid option." ;;
    esac
    ;;
  *)
    echo "Usage: bash sentinel_pad.sh [test|status|ports|guard|ioc|netmanage]"
    exit 1
    ;;
esac
