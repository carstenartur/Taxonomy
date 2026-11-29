#!/usr/bin/env bash
# Start real inference for the interactive and mail QA processes in this runner job.
set -euo pipefail

model_work=$(mktemp -d "${RUNNER_TEMP:-/tmp}/land-model.XXXXXXXX")
model_evidence=$(realpath -m "${QA_EVIDENCE:?Set QA_EVIDENCE}/model")
mkdir -p "$model_evidence"
model_url=http://127.0.0.1:18544/v1
model_family=Qwen/Qwen2.5-1.5B-Instruct
native_release=v0.34.0
llama_release=b12843
if [[ ${QA_REQUIRE_NATIVE_15B:-false} != true ]] && (( $(awk '/MemTotal:/ {print $2}' /proc/meminfo) < 10000000 )); then
    model_family=Qwen/Qwen2.5-0.5B-Instruct
fi
export HF_HOME="$model_work/huggingface" HF_HUB_DISABLE_TELEMETRY=1 VLLM_NO_USAGE_STATS=1
export UV_CACHE_DIR="$model_work/uv-cache"
export OMP_NUM_THREADS=$(( $(nproc) > 4 ? 4 : $(nproc) ))
export TOKENIZERS_PARALLELISM=false
model_pid=
native_stage=installation

fetch() {
    curl --fail --silent --show-error --location --connect-timeout 12 --max-time 480 --retry 2 "$1" --output "$2"
}

# Pin both the upstream model and the runtime. The public runner never needs an API token.
resolve_revision() {
    curl --fail --silent --show-error --location --max-time 45 --retry 2 \
        "https://huggingface.co/api/models/$1" | jq -er '.sha | select(test("^[0-9a-f]{40}$"))'
}

# Record a completion, not merely a health response. The answer is retained verbatim for inspection.
await_inference() {
    for ((attempt=0; attempt<180; attempt++)); do
        kill -0 "$model_pid" 2>/dev/null || return 1
        if curl --noproxy '*' -fs --max-time 2 "$model_url/models" -o "$model_work/models.json" &&
            jq -e 'any(.data[]; .id == "qa-model")' "$model_work/models.json" >/dev/null; then
            break
        fi
        sleep 2
    done
    jq -e 'any(.data[]; .id == "qa-model")' "$model_work/models.json" >/dev/null 2>&1 || return 1
    jq -n '{model:"qa-model",messages:[{role:"user",content:"Ausgangstext: Am Pegel Dresden wurden 610 cm gemessen. Nenne den im Ausgangstext genannten Ort und Messwert in einem kurzen deutschen Satz."}],max_tokens:80,temperature:0}' >"$model_evidence/smoke-request.json"
    curl --noproxy '*' --fail --silent --show-error --max-time 150 -H 'Content-Type: application/json' \
        --data-binary "@$model_evidence/smoke-request.json" "$model_url/chat/completions" -o "$model_work/smoke.json" || return 1
    jq -e '.model == "qa-model" and (.usage.completion_tokens > 0) and ((.choices[0].message.content | strings | length) > 0)' \
        "$model_work/smoke.json" >/dev/null || return 1
    cp "$model_work/models.json" "$model_evidence/models.json"
    cp "$model_work/smoke.json" "$model_evidence/smoke-completion.json"
}

start_native() {
    python3 -m venv "$model_work/venv" || return 1
    "$model_work/venv/bin/python" -m pip install --disable-pip-version-check 'uv==0.9.26' || return 1
    local wheel="vllm-0.34.0+cpu-cp38-abi3-manylinux_2_39_x86_64.whl"
    local wheel_url="https://github.com/vllm-project/vllm/releases/download/$native_release/$wheel"
    fetch "$wheel_url" "$model_work/$wheel" || return 1
    sha256sum "$model_work/$wheel" | awk '{print $1}' >"$model_evidence/native-wheel.sha256"
    timeout 600 "$model_work/venv/bin/uv" pip install --python "$model_work/venv/bin/python" \
        --torch-backend cpu "$model_work/$wheel" || return 1
    local openmp
    openmp=$(find "$model_work/venv" -name libiomp5.so -print -quit)
    local dtype=bfloat16
    if ! grep -q -E 'avx512_bf16|amx_bf16' /proc/cpuinfo; then
        # Generic FP32 supports older hosted CPUs. Use the smaller model for sustained CPU decoding.
        dtype=float32
        if [[ ${QA_REQUIRE_NATIVE_15B:-false} != true ]]; then model_family=Qwen/Qwen2.5-0.5B-Instruct; fi
    fi
    native_stage=model-download
    model_revision=$(resolve_revision "$model_family") || return 1
    native_stage=server-start-or-smoke
    local preload=()
    if [[ -n "$openmp" ]]; then preload=("LD_PRELOAD=$openmp"); fi
    setsid env "${preload[@]}" VLLM_CPU_KVCACHE_SPACE=1 \
        "$model_work/venv/bin/vllm" serve "$model_family" --revision "$model_revision" \
        --served-model-name qa-model --host 127.0.0.1 --port 18544 --dtype "$dtype" \
        --max-model-len 16384 --max-num-seqs "${QA_NATIVE_MAX_SEQS:-2}" --enforce-eager \
        >"$model_work/native-server.log" 2>&1 </dev/null &
    model_pid=$!
    await_inference || return 1
    jq -n --arg backend vLLM --arg version "$native_release" --arg repo "$model_family" \
        --arg revision "$model_revision" --arg dtype "$dtype" --arg url "$wheel_url" \
        '{backend:$backend,version:$version,model:$repo,revision:$revision,dtype:$dtype,runtimeSource:$url,
          nativeVllm:true,servedModel:"qa-model",device:"CPU",contextLength:16384}' >"$model_evidence/backend.json"
}

start_fallback() {
    local repo=bartowski/Qwen2.5-1.5B-Instruct-GGUF
    local filename=Qwen2.5-1.5B-Instruct-Q4_K_M.gguf
    local runtime_url="https://github.com/ggml-org/llama.cpp/releases/download/$llama_release/llama-$llama_release-bin-ubuntu-x64.tar.gz"
    local revision
    revision=$(resolve_revision "$repo") || return 1
    fetch "$runtime_url" "$model_work/llama.tar.gz" || return 1
    tar xzf "$model_work/llama.tar.gz" -C "$model_work" || return 1
    fetch "https://huggingface.co/$repo/resolve/$revision/$filename" "$model_work/$filename" || return 1
    setsid "$model_work/llama-$llama_release/llama-server" -m "$model_work/$filename" -a qa-model \
        --host 127.0.0.1 --port 18544 -t "$OMP_NUM_THREADS" -tb "$OMP_NUM_THREADS" -np 2 -c 32768 \
        --no-ui --offline >"$model_work/llama-server.log" 2>&1 </dev/null &
    model_pid=$!
    await_inference || return 1
    jq -n --arg version "$llama_release" --arg repo "$repo" --arg revision "$revision" --arg stage "$native_stage" \
        --arg sha "$(sha256sum "$model_work/$filename" | awk '{print $1}')" --arg url "$runtime_url" \
        '{backend:"llama.cpp",version:$version,model:$repo,revision:$revision,quantization:"Q4_K_M",
          sha256:$sha,runtimeSource:$url,nativeVllm:false,nativeFailureStage:$stage,
          servedModel:"qa-model",device:"CPU",contextLength:16384}' >"$model_evidence/backend.json"
}

stop_failed_server() {
    if [[ -n "$model_pid" ]]; then
        kill -TERM -- "-$model_pid" 2>/dev/null || true
        sleep 2
        kill -KILL -- "-$model_pid" 2>/dev/null || true
        wait "$model_pid" 2>/dev/null || true
        model_pid=
    fi
    rm -f "$model_work/models.json" "$model_work/smoke.json"
}

if ! start_native >"$model_work/native-install.log" 2>&1; then
    if [[ ${QA_REQUIRE_NATIVE_15B:-false} == true ]]; then
        stop_failed_server
        printf '%s\n' "$native_stage" > "$model_evidence/native-failure-stage.txt"
        tail -100 "$model_work/native-install.log" >"$model_evidence/native-install-tail.log"
        if [[ -f "$model_work/native-server.log" ]]; then tail -100 "$model_work/native-server.log" >"$model_evidence/native-server-tail.log"; fi
        exit 1
    fi
    printf 'Native vLLM did not pass %s; attempting llama.cpp with real weights.\n' "$native_stage"
    stop_failed_server
    if ! start_fallback; then
        stop_failed_server
        printf 'Both inference backends failed. Runner diagnostics: %s\n' "$model_work" >&2
        exit 1
    fi
fi
printf '%s\n' "$model_pid" >"$model_work/model.pid"
jq '{backend,version,model,nativeVllm}' "$model_evidence/backend.json"
