#!/usr/bin/env bash
# Control the Kuter account manager (tools/kuter-manager.mjs). Usage: tools/manager.sh start|stop|status|log
set -euo pipefail
cd "$(dirname "$0")/.."
PIDF=.manager/manager.pid
mkdir -p .manager
running() { [ -f "$PIDF" ] && kill -0 "$(cat "$PIDF")" 2>/dev/null; }
case "${1:-status}" in
  start) if running; then echo "already running (pid $(cat $PIDF))"; exit 0; fi
         PATH=/opt/node/bin:$PATH setsid nohup node tools/kuter-manager.mjs >> .manager/stdout.log 2>&1 < /dev/null &
         echo $! > "$PIDF"; sleep 1; echo "started (pid $(cat $PIDF))";;
  stop)  if running; then kill "$(cat $PIDF)"; rm -f "$PIDF"; echo stopped; else echo "not running"; fi;;
  status) if running; then echo "running (pid $(cat $PIDF))"; else echo "not running"; fi
          [ -f .manager/status.json ] && python3 -c "import json; d=json.load(open('.manager/status.json')); print(d['at'], '|', d.get('state'), '| running', d.get('running'), '| lvl', d.get('level'), '| gold', d.get('gold'), '|', d.get('spot'))" || true;;
  log)   tail -n "${2:-30}" .manager/manager.log;;
esac
