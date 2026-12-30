#!/usr/bin/env bash
# Called by measure.mjs in a fresh directory on a disposable Linux benchmark host.
set -euo pipefail
root="$SAR_ROOT"
slice="sar$BASHPID.slice"
cat > request.json
# A fresh cgroup v2 slice includes the Maven process, test JVM and cold model service.
# Only systemd manages the slice. The test runs as the invoking, non-root user.
sudo -n systemd-run --quiet --wait --collect --pipe --uid="$(id -u)" --gid="$(id -g)" \
  --slice="$slice" --property=SupplementaryGroups=docker --property=RuntimeMaxSec=580 --working-directory="$PWD" \
  --setenv=HOME="$HOME" --setenv=PATH="$PATH" --setenv=JAVA_HOME="$JAVA_HOME" \
  --setenv=SAR_BASE="$SAR_BASE" --setenv=SAR_ROOT="$root" --setenv=SAR_WEIGHTS="$SAR_WEIGHTS" \
  --setenv=SAR_IMAGE="$SAR_IMAGE" --setenv=SAR_EVIDENCE="$SAR_EVIDENCE" \
  "$(command -v node)" "$root/tools/architecture-guidance/cpu-run.mjs" "$slice" >&2
cat response.json
