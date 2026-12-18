# OpenTelemetry performance evidence

Generated: `2026-12-18T18:04:51.268283901Z`  
Java: `25.0.5.1`  
Common benchmark JVM options: `-Xms1024m -Xmx1024m -XX:+AlwaysPreTouch`  
Application image built and runtime-prewarmed before timing: `true`  
Workload: 80 requests to `/api/relations` after 12 warm-up requests.

| Mode | Startup ms | Steady-state median MiB | Lifetime peak MiB | Memory source | CPU µs/request | p50 ms | p95 ms | Spans/request |
|---|---:|---:|---:|---|---:|---:|---:|---:|
| baseline | 25017 | 1575.3 | 1585.6 | `cgroup-v2-anon` | 121624.2 | 85 | 95 | 0.00 |
| agent-always-on | 32171 | 1695.1 | 1705.6 | `cgroup-v2-anon` | 136701.1 | 85 | 96 | 57.16 |
| agent-sampled-10-percent | 31236 | 1597.5 | 1613.1 | `cgroup-v2-anon` | 126747.1 | 84 | 90 | 7.13 |

### Raw steady-state memory samples

- `baseline` (`cgroup-v2-anon`): [1575.3 MiB, 1575.3 MiB, 1575.3 MiB, 1575.3 MiB, 1575.3 MiB, 1575.3 MiB, 1575.3 MiB]
- `agent-always-on` (`cgroup-v2-anon`): [1695.1 MiB, 1695.1 MiB, 1695.1 MiB, 1695.1 MiB, 1695.1 MiB, 1695.1 MiB, 1695.1 MiB]
- `agent-sampled-10-percent` (`cgroup-v2-anon`): [1597.5 MiB, 1597.5 MiB, 1597.5 MiB, 1597.5 MiB, 1597.5 MiB, 1597.5 MiB, 1597.5 MiB]

## Budget evaluation

- Always-on p95 overhead: **1.1%**.
- Sampled p95 overhead: **-5.3%**.
- Always-on startup overhead: **28.6%**.
- Always-on steady-state median memory delta (hard gate): **120 MiB**.
- Always-on lifetime peak memory delta (diagnostic): **120 MiB**.
- Lifetime peak requires investigation: **false**.
- More than 10.0% p95 overhead requires investigation: **false**.
- Hard regression budget exceeded: **false**.
