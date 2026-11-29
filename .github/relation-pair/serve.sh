#!/usr/bin/env bash
set -euo pipefail
umask 077
mkdir -p "$QA_RUNTIME" "$QA_EVIDENCE/model"
model=Qwen/Qwen2.5-1.5B-Instruct
revision=989aa7980e4cf806f80c7fef2b1adb7bc71aa306
wheel=vllm-0.34.0+cpu-cp38-abi3-manylinux_2_39_x86_64.whl
url="https://github.com/vllm-project/vllm/releases/download/v0.34.0/$wheel"
wheelhash=47fc0adfbbb00168d5a755b08a4b5fbde7e180c91c0a065221e7a253b8bbb5ff
export HF_HOME="$QA_RUNTIME/huggingface" HF_HUB_DISABLE_TELEMETRY=1 VLLM_NO_USAGE_STATS=1
export UV_CACHE_DIR="$QA_RUNTIME/uv-cache" TOKENIZERS_PARALLELISM=false
export OMP_NUM_THREADS=$(( $(nproc) > 4 ? 4 : $(nproc) ))
git rev-parse HEAD >"$QA_EVIDENCE/qa-commit.txt"
lscpu >"$QA_EVIDENCE/model/cpu.txt"
head -3 /proc/meminfo >"$QA_EVIDENCE/model/memory.txt"
grep -Eq 'avx512_bf16|amx_bf16' /proc/cpuinfo
awk '/MemTotal:/ {exit ($2 < 15000000)}' /proc/meminfo
python3 -m venv "$QA_RUNTIME/venv"
"$QA_RUNTIME/venv/bin/python" -m pip install --disable-pip-version-check 'uv==0.9.26'
curl -fLsS --retry 3 --max-time 360 -o "$QA_RUNTIME/$wheel" "$url"
echo "$wheelhash  $QA_RUNTIME/$wheel" | sha256sum -c -
timeout 600 "$QA_RUNTIME/venv/bin/uv" pip install --python "$QA_RUNTIME/venv/bin/python" \
  --torch-backend cpu "$QA_RUNTIME/$wheel"
thread_runtime=$(find "$QA_RUNTIME/venv" -name libiomp5.so -print -quit)
preload=()
if [[ -n "$thread_runtime" ]]; then preload=("LD_PRELOAD=$thread_runtime"); fi
setsid env "${preload[@]}" VLLM_CPU_KVCACHE_SPACE=1 \
  "$QA_RUNTIME/venv/bin/vllm" serve "$model" --revision "$revision" \
  --served-model-name qa-model --host 127.0.0.1 --port 18544 --dtype bfloat16 \
  --max-model-len 16384 --max-num-seqs 1 --enforce-eager \
  >"$QA_EVIDENCE/model/native-server.log" 2>&1 </dev/null &
model_pid=$!
for ((attempt=0; attempt<240; attempt++)); do
  if ! kill -0 "$model_pid" 2>/dev/null; then tail -70 "$QA_EVIDENCE/model/native-server.log"; exit 1; fi
  if curl --noproxy '*' -fs --max-time 2 http://127.0.0.1:18544/v1/models -o "$QA_EVIDENCE/model/models.json" &&
    jq -e 'any(.data[]; .id == "qa-model" and .root == "Qwen/Qwen2.5-1.5B-Instruct" and .max_model_len == 16384)' "$QA_EVIDENCE/model/models.json" >/dev/null; then
      jq -n --arg model "$model" --arg revision "$revision" --arg sha "$wheelhash" --arg url "$url" \
        '{backend:"native vLLM",version:"0.34.0",device:"CPU",dtype:"bfloat16",model:$model,revision:$revision,wheelSha256:$sha,wheelUrl:$url,context:16384,slots:1,healthCheck:"GET /v1/models"}' >"$QA_EVIDENCE/model/backend.json"
      exit 0
  fi
  sleep 2
done
tail -60 "$QA_EVIDENCE/model/native-server.log"
exit 1
