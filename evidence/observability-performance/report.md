# OpenTelemetry performance evidence

Generated: `2026-12-05T21:30:29.233588533Z`  
Java: `25.0.5.1`  
Common benchmark JVM options: `-Xms1024m -Xmx1024m -XX:+AlwaysPreTouch`  
Application image built and runtime-prewarmed before timing: `true`  
Workload: 80 requests to `/api/relations` after 12 warm-up requests.

| Mode | Startup ms | Steady-state median MiB | Lifetime peak MiB | Memory source | CPU µs/request | p50 ms | p95 ms | Spans/request |
|---|---:|---:|---:|---|---:|---:|---:|---:|
| baseline | 18646 | 1523.1 | 1533.1 | `cgroup-v2-anon` | 87014.3 | 62 | 69 | 0.00 |
| agent-always-on | 24018 | 1615.8 | 1626.2 | `cgroup-v2-anon` | 112791.4 | 64 | 76 | 57.13 |
| agent-sampled-10-percent | 23113 | 1682.2 | 1692.7 | `cgroup-v2-anon` | 96706.4 | 60 | 68 | 2.88 |

### Raw steady-state memory samples

- `baseline` (`cgroup-v2-anon`): [1523.1 MiB, 1523.1 MiB, 1523.1 MiB, 1523.1 MiB, 1523.1 MiB, 1523.1 MiB, 1523.1 MiB]
- `agent-always-on` (`cgroup-v2-anon`): [1615.8 MiB, 1615.8 MiB, 1615.8 MiB, 1615.8 MiB, 1615.8 MiB, 1615.8 MiB, 1615.9 MiB]
- `agent-sampled-10-percent` (`cgroup-v2-anon`): [1682.2 MiB, 1682.2 MiB, 1682.2 MiB, 1682.2 MiB, 1682.2 MiB, 1682.2 MiB, 1682.3 MiB]

## Budget evaluation

- Always-on p95 overhead: **10.1%**.
- Sampled p95 overhead: **-1.4%**.
- Always-on startup overhead: **28.8%**.
- Always-on steady-state median memory delta (hard gate): **93 MiB**.
- Always-on lifetime peak memory delta (diagnostic): **93 MiB**.
- Lifetime peak requires investigation: **false**.
- More than 10.0% p95 overhead requires investigation: **true**.
- Hard regression budget exceeded: **false**.
