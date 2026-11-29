#!/usr/bin/env bash
# Run a single local 7B model slot throughout this supplemental acceptance job.
set -euo pipefail
umask 077
cache="$QA_RUNTIME/llama"
out="$QA_EVIDENCE/model"
mkdir -p "$cache" "$out"
repo=bartowski/Qwen2.5-7B-Instruct-GGUF
revision=8911e8a47f92bac19d6f5c64a2e2095bd2f7d031
weights=Qwen2.5-7B-Instruct-Q4_K_M.gguf
release=b12843
runtime_url="https://github.com/ggml-org/llama.cpp/releases/download/$release/llama-$release-bin-ubuntu-x64.tar.gz"
model_url="https://huggingface.co/$repo/resolve/$revision/$weights"
fetch() { curl --fail --silent --show-error --location --retry 3 --connect-timeout 20 --max-time 1500 "$1" --output "$2"; }
cd "$cache"
fetch "$runtime_url" llama.tar.gz
printf '%s  %s\n' 742c6c06c363a6f58812d3bef9862a98d3c204ee167cc22edfaa9b1b9e9d386f llama.tar.gz | sha256sum -c -
tar xzf llama.tar.gz
fetch "$model_url" "$weights"
sha=65b8fcd92af6b4fefa935c625d1ac27ea29dcb6ee14589c55a8f115ceaaa1423
printf '%s  %s\n' "$sha" "$weights" | sha256sum -c -
threads=$(( $(nproc) < 4 ? $(nproc) : 4 ))
setsid "./llama-$release/llama-server" --model "$weights" --alias qa-model --host 127.0.0.1 --port 18544 \
  --threads "$threads" --threads-batch "$threads" --parallel 1 --ctx-size 16384 -b 512 -ub 256 \
  --metrics --slots --offline --no-ui >"$cache/server.log" 2>&1 </dev/null &
pid=$!
echo "$pid" > "$cache/model.pid"
uri=http://127.0.0.1:18544
for ((i=0; i<180; i++)); do
  kill -0 "$pid" 2>/dev/null || { tail -30 server.log; exit 1; }
  if curl --noproxy '*' -fs --max-time 2 "$uri/v1/models" > "$out/models.json" && jq -e 'any(.data[]; .id == "qa-model")' "$out/models.json" >/dev/null; then break; fi
  sleep 2
done
jq -e 'any(.data[]; .id == "qa-model")' "$out/models.json" >/dev/null
jq -n '{model:"qa-model",messages:[{role:"user",content:"Nenne das deutsche Wort für green in einem Wort."}],max_tokens:30,temperature:0}' > "$out/smoke-request.json"
curl --noproxy '*' --fail --silent --show-error --max-time 180 -H 'Content-Type: application/json' --data-binary "@$out/smoke-request.json" "$uri/v1/chat/completions" > "$out/smoke-completion.json"
jq -e '.model == "qa-model" and (.usage.completion_tokens > 0) and (.choices[0].message.content|test("grün";"i"))' "$out/smoke-completion.json" >/dev/null
jq -n --arg repo "$repo" --arg revision "$revision" --arg sha "$sha" --arg url "$runtime_url" --arg release "$release" --argjson threads "$threads" \
  '{model:$repo,revision:$revision,weightsSha256:$sha,backend:"llama.cpp",nativeVllm:false,api:"OpenAI-compatible chat completions",servedModel:"qa-model",runtimeUrl:$url,release:$release,quantization:"Q4_K_M",threads:$threads,slots:1,contextTokens:16384,maxOutputTokens:4096}' > "$out/backend.json"
cat "$out/backend.json"
