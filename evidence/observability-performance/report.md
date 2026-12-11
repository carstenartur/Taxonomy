# OpenTelemetry performance evidence

Generated: `2026-12-11T21:14:38.300858934Z`  
Java: `25.0.5.1`  
Common benchmark JVM options: `-Xms1024m -Xmx1024m -XX:+AlwaysPreTouch`  
Application image built and runtime-prewarmed before timing: `true`  
Workload: 80 requests to `/api/relations` after 12 warm-up requests.

| Mode | Startup ms | Steady-state median MiB | Lifetime peak MiB | Memory source | CPU µs/request | p50 ms | p95 ms | Spans/request |
|---|---:|---:|---:|---|---:|---:|---:|---:|
| baseline | 29113 | 1537.1 | 1547.0 | `cgroup-v2-anon` | 137176.8 | 88 | 99 | 0.00 |
| agent-always-on | 37254 | 1602.8 | 1617.5 | `cgroup-v2-anon` | 149657.3 | 91 | 102 | 57.16 |
| agent-sampled-10-percent | 37306 | 1593.3 | 1603.6 | `cgroup-v2-anon` | 144680.3 | 88 | 103 | 5.00 |

### Raw steady-state memory samples

- `baseline` (`cgroup-v2-anon`): [1537.1 MiB, 1537.1 MiB, 1537.1 MiB, 1537.1 MiB, 1537.1 MiB, 1537.1 MiB, 1537.1 MiB]
- `agent-always-on` (`cgroup-v2-anon`): [1602.8 MiB, 1602.8 MiB, 1602.8 MiB, 1602.8 MiB, 1602.8 MiB, 1602.8 MiB, 1602.8 MiB]
- `agent-sampled-10-percent` (`cgroup-v2-anon`): [1593.3 MiB, 1593.3 MiB, 1593.3 MiB, 1593.3 MiB, 1593.3 MiB, 1593.3 MiB, 1593.3 MiB]

## Budget evaluation

- Always-on p95 overhead: **3.0%**.
- Sampled p95 overhead: **4.0%**.
- Always-on startup overhead: **28.0%**.
- Always-on steady-state median memory delta (hard gate): **66 MiB**.
- Always-on lifetime peak memory delta (diagnostic): **70 MiB**.
- Lifetime peak requires investigation: **false**.
- More than 10.0% p95 overhead requires investigation: **false**.
- Hard regression budget exceeded: **false**.
