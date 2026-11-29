#!/usr/bin/env bash
# Each entry point uses a fresh application database and the same pinned fixture.
set -euo pipefail
umask 077
channel=${1:?channel}
action=${2:?action}
case "$channel" in project|mail) ;; *) exit 64 ;; esac
base=$QA_RUNTIME
export QA_CHANNEL=$channel QA_RUNTIME="$base/$channel" QA_EVIDENCE="$QA_EVIDENCE/$channel"
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$QA_RUNTIME" "$QA_EVIDENCE"
case "$action" in
  start)
    for pidfile in "$base"/*/app.pid; do
        if [[ -f "$pidfile" ]] && kill -0 "$(cat "$pidfile")" 2>/dev/null; then
            echo 'Previous application still running.' >&2
            exit 1
        fi
    done
    cp "$base"/localhost.{pem,p12} "$QA_RUNTIME/"
    python "$here/prepare.py"
    python "$here/start.py"
    ;;
  exercise)
    case "$channel" in
      project) python "$here/analyse.py" ;;
      mail) python "$here/mail.py" ;;
    esac
    ;;
  review) python "$here/review.py" ;;
  stop)
    if [[ -s "$QA_RUNTIME/app.pid" ]]; then
        pid=$(cat "$QA_RUNTIME/app.pid")
        kill -TERM "$pid" 2>/dev/null || true
        for ((a=0; a<25; a++)); do
            [[ -r /proc/$pid/stat ]] && [[ $(awk '{print $3}' "/proc/$pid/stat") != Z ]] || break
            sleep 1
        done
        kill -KILL "$pid" 2>/dev/null || true
        rm -f "$QA_RUNTIME/app.pid"
    fi
    ;;
  *) exit 64 ;;
esac
