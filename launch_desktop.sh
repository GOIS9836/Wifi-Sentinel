#!/usr/bin/env bash
# ==============================================================================
# GLOBAL OPIFEX : WIFI SENTINEL DESKTOP LAUNCHER
# Host Node: Pergamus / Beitbridge Core Autonomous Node
# ==============================================================================

# Resolve true script directory through symlinks
SOURCE="${BASH_SOURCE[0]}"
while [ -h "$SOURCE" ]; do
    DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
    SOURCE="$(readlink "$SOURCE")"
    [[ $SOURCE != /* ]] && SOURCE="$DIR/$SOURCE"
done
SCRIPT_DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
export DISPLAY="${DISPLAY:-:0}"

if [ -n "$DISPLAY" ] || [ -n "${WAYLAND_DISPLAY:-}" ]; then
    exec /usr/bin/python3 "${SCRIPT_DIR}/wifi_sentinel_gtk.py" "$@"
else
    exec /usr/bin/python3 "${SCRIPT_DIR}/wifi_sentinel_desktop.py" --cli "$@"
fi
