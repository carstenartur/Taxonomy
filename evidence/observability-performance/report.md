# OpenTelemetry performance evidence

Generated: `2027-01-01T21:57:24.128156527Z`  
Java: `25.0.5.1`  
Common benchmark JVM options: `-Xms1024m -Xmx1024m -XX:+AlwaysPreTouch`  
Application image built and runtime-prewarmed before timing: `true`  
Workload: 80 requests to `/api/relations` after 12 warm-up requests.

| Mode | Startup ms | Steady-state median MiB | Lifetime peak MiB | Memory source | CPU µs/request | p50 ms | p95 ms | Spans/request |
|---|---:|---:|---:|---|---:|---:|---:|---:|
| baseline | 23791 | 1549.5 | 1559.6 | `cgroup-v2-anon` | 110610.1 | 78 | 85 | 0.00 |
| agent-always-on | 30016 | 1625.8 | 1636.3 | `cgroup-v2-anon` | 126175.8 | 80 | 92 | 57.13 |
| agent-sampled-10-percent | 30970 | 1619.4 | 1629.7 | `cgroup-v2-anon` | 117704.7 | 80 | 90 | 5.01 |

### Raw steady-state memory samples

- `baseline` (`cgroup-v2-anon`): [1549.5 MiB, 1549.5 MiB, 1549.5 MiB, 1549.5 MiB, 1549.5 MiB, 1549.5 MiB, 1549.5 MiB]
- `agent-always-on` (`cgroup-v2-anon`): [1625.8 MiB, 1625.8 MiB, 1625.8 MiB, 1625.8 MiB, 1625.8 MiB, 1625.8 MiB, 1625.8 MiB]
- `agent-sampled-10-percent` (`cgroup-v2-anon`): [1619.4 MiB, 1619.4 MiB, 1619.4 MiB, 1619.4 MiB, 1619.4 MiB, 1619.4 MiB, 1619.4 MiB]

## Budget evaluation

- Always-on p95 overhead: **8.2%**.
- Sampled p95 overhead: **5.9%**.
- Always-on startup overhead: **26.2%**.
- Always-on steady-state median memory delta (hard gate): **76 MiB**.
- Always-on lifetime peak memory delta (diagnostic): **77 MiB**.
- Lifetime peak requires investigation: **false**.
- More than 10.0% p95 overhead requires investigation: **false**.
- Hard regression budget exceeded: **false**.
