# OpenTelemetry performance evidence

Generated: `2026-12-23T19:11:32.858434847Z`  
Java: `25.0.5.1`  
Common benchmark JVM options: `-Xms1024m -Xmx1024m -XX:+AlwaysPreTouch`  
Application image built and runtime-prewarmed before timing: `true`  
Workload: 80 requests to `/api/relations` after 12 warm-up requests.

| Mode | Startup ms | Steady-state median MiB | Lifetime peak MiB | Memory source | CPU µs/request | p50 ms | p95 ms | Spans/request |
|---|---:|---:|---:|---|---:|---:|---:|---:|
| baseline | 24947 | 1547.7 | 1557.9 | `cgroup-v2-anon` | 125292.5 | 79 | 89 | 0.00 |
| agent-always-on | 31228 | 1612.1 | 1622.5 | `cgroup-v2-anon` | 119528.4 | 79 | 87 | 57.13 |
| agent-sampled-10-percent | 30229 | 1522.4 | 1532.9 | `cgroup-v2-anon` | 121673.6 | 79 | 86 | 4.99 |

### Raw steady-state memory samples

- `baseline` (`cgroup-v2-anon`): [1547.7 MiB, 1547.7 MiB, 1547.7 MiB, 1547.7 MiB, 1547.7 MiB, 1547.7 MiB, 1547.7 MiB]
- `agent-always-on` (`cgroup-v2-anon`): [1612.1 MiB, 1612.1 MiB, 1612.1 MiB, 1612.1 MiB, 1612.1 MiB, 1612.1 MiB, 1612.1 MiB]
- `agent-sampled-10-percent` (`cgroup-v2-anon`): [1522.4 MiB, 1522.4 MiB, 1522.4 MiB, 1522.4 MiB, 1522.4 MiB, 1522.4 MiB, 1522.4 MiB]

## Budget evaluation

- Always-on p95 overhead: **-2.2%**.
- Sampled p95 overhead: **-3.4%**.
- Always-on startup overhead: **25.2%**.
- Always-on steady-state median memory delta (hard gate): **64 MiB**.
- Always-on lifetime peak memory delta (diagnostic): **65 MiB**.
- Lifetime peak requires investigation: **false**.
- More than 10.0% p95 overhead requires investigation: **false**.
- Hard regression budget exceeded: **false**.
