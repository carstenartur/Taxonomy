#!/usr/bin/env bash
# Disposable GitHub-hosted Linux runner. Run the same Maven profile against both source trees.
set -euo pipefail
export SAR_ROOT="$PWD" SAR_BASE="$RUNNER_TEMP/sar-base" SAR_EVIDENCE="$RUNNER_TEMP/sar-evidence"
export SAR_WEIGHTS="$RUNNER_TEMP/sar-weights"
export SAR_IMAGE=docker.io/vllm/vllm-openai-cpu@sha256:97d27275d0d55d6f626605e1886faf4aa55585d4a4895c43e18f75541dc8bca1
revision=7ae557604adf67be50417f59c2c2f167def9a775
g=tools/architecture-guidance
harness=taxonomy-app/src/test/java/com/taxonomy/SearchAndRescueBenchmarkIT.java
catalogue=taxonomy-knowledge/src/main/resources/data/bilingual/C3_Taxonomy_Catalogue_25AUG2025.xlsx
test "$(docker info --format '{{.CgroupDriver}}:{{.CgroupVersion}}')" = systemd:2
test -r /sys/fs/cgroup/cpu.stat
grep -qw avx2 /proc/cpuinfo
mkdir "$SAR_EVIDENCE" "$SAR_WEIGHTS"
git worktree add --detach "$SAR_BASE" "$BASE_REVISION"
# The Maven profile, Tomcat patch level and test source must be identical.
cp pom.xml "$SAR_BASE/pom.xml"
cp "$harness" "$SAR_BASE/$harness"
cmp "$catalogue" "$SAR_BASE/$catalogue"
hardware="$(lscpu | awk -F: '/^Model name:/{gsub(/^ +/,"",$2);print $2;exit}') / $(nproc) logical CPUs / CPU only"
jq -n --arg base "$BASE_REVISION" --arg digest "$(sha256sum "$catalogue" | cut -d' ' -f1)" \
  --arg machine "$hardware" --arg image "$SAR_IMAGE" --arg revision "$revision" --arg head "$(git rev-parse HEAD)" \
  '{baseRevision:$base,enhancedRevision:$head,catalogueSha256:$digest,hardware:$machine,
    cpuLimitMs:2400000,memoryLimitMiB:12288,timeoutMs:600000,acceleratorLimitMs:0,
    model:"qa-qwen",modelRevision:$revision,image:$image,callLimit:1,tokenLimit:8192}' > "$SAR_EVIDENCE/settings.json"
cat "$SAR_EVIDENCE/settings.json"
# Resolve and compile both revisions outside the measured runs. No model or source is available here.
for dir in "$SAR_BASE" "$SAR_ROOT"; do
  (cd "$dir" && ./mvnw -B -ntp -pl taxonomy-app -am test -Psar-reference)
done
docker pull "$SAR_IMAGE"
for asset in config.json generation_config.json merges.txt tokenizer.json tokenizer_config.json vocab.json model.safetensors; do
  curl -fsSL --retry 3 --max-time 300 --proto '=https' --proto-redir '=https' \
    "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct/resolve/$revision/$asset" -o "$SAR_WEIGHTS/$asset"
done
echo "fdf756fa7fcbe7404d5c60e26bff1a0c8b8aa1f72ced49e7dd0210fe288fb7fe  $SAR_WEIGHTS/model.safetensors" | sha256sum --check
chmod +x "$g/cpu-adapter.sh"
node "$g/measure.mjs" "$g/cpu-adapter.sh" "$SAR_EVIDENCE/settings.json" "$SAR_EVIDENCE/runs"
node "$g/evaluate.mjs" "$SAR_EVIDENCE/runs" | tee "$SAR_EVIDENCE/comparison.json"
for arm in A B C D; do
  jq 'del(.graph,.exportGraph)' "$SAR_EVIDENCE/$arm/result.json"
done
