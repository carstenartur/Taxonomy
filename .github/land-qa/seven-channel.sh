#!/usr/bin/env bash
# Isolate channel databases and stop each application's workers before the next one starts.
set -euo pipefail
umask 077
channel=$1; action=$2; shift 2
case "$channel" in portfolio|mail|interactive) ;; *) exit 64 ;; esac
base_runtime=$QA_RUNTIME
export QA_RUNTIME="$base_runtime/$channel" QA_EVIDENCE="$QA_EVIDENCE/$channel"
mkdir -p "$QA_RUNTIME" "$QA_EVIDENCE"
case "$action" in
  start)
    sha=$(git rev-parse HEAD)
    jq -n --arg channel "$channel" --arg commit "$sha" --arg run "$GITHUB_RUN_ID" \
      --arg attempt "$GITHUB_RUN_ATTEMPT" --arg repo "$GITHUB_REPOSITORY" \
      '{channel:$channel,commit:$commit,actionsRun:$run,attempt:$attempt,repository:$repo}' > "$QA_EVIDENCE/source.json"
    for other in "$base_runtime"/*/app.pid; do
      if [[ -f "$other" ]] && kill -0 "$(cat "$other")" 2>/dev/null; then echo 'A previous channel application is still running.' >&2; exit 1; fi
    done
    curl --noproxy '*' -fs http://127.0.0.1:18544/slots | jq -e 'length == 1 and all(.[]; .is_processing == false)' >/dev/null
    cp "$base_runtime/localhost.p12" "$base_runtime/localhost.pem" "$QA_RUNTIME/"
    if [[ "$channel" == mail ]]; then export QA_APP_MAIL_ENABLED=true; else export QA_APP_MAIL_ENABLED=false; fi
    python .github/land-qa/start-app.py
    ;;
  stop)
    if [[ -f "$QA_RUNTIME/app.pid" ]]; then
      pid=$(cat "$QA_RUNTIME/app.pid")
      kill -TERM "$pid" 2>/dev/null || true
      for ((i=0; i<30; i++)); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
      kill -KILL "$pid" 2>/dev/null || true
      rm -f "$QA_RUNTIME/app.pid"
    fi
    for ((i=0; i<45; i++)); do
      if curl --noproxy '*' -fs --max-time 2 http://127.0.0.1:18544/slots | jq -e 'length == 1 and all(.[]; .is_processing == false)' >/dev/null; then break; fi
      sleep 2
    done
    curl --noproxy '*' -fs http://127.0.0.1:18544/slots | jq -e 'length == 1 and all(.[]; .is_processing == false)' >/dev/null
    curl --noproxy '*' -fs http://127.0.0.1:18544/metrics > "$QA_EVIDENCE/model-metrics.txt"
    ;;
  exec) exec "$@" ;;
  *) exit 64 ;;
esac
