#!/usr/bin/env bash
# Print NIX's recent log from the phone's game page (needs: adb connected, app "Debugging access" on).
# Usage: tools/nix-log.sh [lines=60]
set -euo pipefail
. /root/projects/.toolchain/env.sh
N="${1:-60}"
PID="$(adb shell pidof com.opensro.mobile | tr -d '\r')"
[ -n "$PID" ] || { echo "OpenSRO is not running" >&2; exit 1; }
adb forward tcp:9222 "localabstract:webview_devtools_remote_$PID" >/dev/null
cd "$(dirname "$0")/.."
PATH=/opt/node/bin:$PATH node tools/cdp-eval.mjs "(window.SROLean ? SROLean.log.lines.slice(-$N).map(l => new Date(l.at).toTimeString().slice(0,8)+' '+(l.level==='info'?'':l.level.toUpperCase()+' ')+l.text).join('\n') : 'NIX not loaded')" 0 \
  | sed -e 's/^\[page 0\] [0-9A-F]*: //' | python3 -c 'import json,sys; print(json.loads(sys.stdin.read()))'
