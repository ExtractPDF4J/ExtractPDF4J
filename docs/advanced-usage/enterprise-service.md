# Isolated enterprise service

The 2.4.0 candidate includes an opt-in Spring profile for the standalone
service module. Default in-process operation and legacy endpoints remain
compatible. The separate hosted browser demo is not this service.

## Start locally

Use an operator-generated random key (at least 16 characters). Never store
keys in URLs, source control or demo recordings.

```bash
export EXTRACTPDF4J_SERVICE_API_KEY="$(openssl rand -hex 32)"
docker compose -f docker-compose.yml -f docker-compose.enterprise.yml up --build -d
curl -fsS http://localhost:8080/healthz
curl -fsS http://localhost:8080/readyz
curl -fsS -H "X-API-Key: $EXTRACTPDF4J_SERVICE_API_KEY" \
  -F file=@fictional-claim.pdf -F format=business -F dpi=150 \
  http://localhost:8080/api/extract/document
```

For direct JVM operation activate `SPRING_PROFILES_ACTIVE=enterprise` and
supply the key. Use a private, bounded workspace with an authenticated TLS
reverse proxy and upload/time/rate limits. The supplied Compose override
sets a restricted runtime including a bounded native-only executable cache
separate from nonexecutable upload scratch.

## Behavior and capacity

| Setting | Enterprise default / range |
|---|---|
| `extractpdf4j.service.require-api-key` | true; missing/weak key fails startup |
| `extractpdf4j.service.isolated-worker` | true; one JVM per admitted document |
| `extractpdf4j.service.max-concurrent-uploads` | 1; capacity must be tested before increasing |
| `extractpdf4j.service.hard-timeout-seconds` | 120 (1–300) |
| `extractpdf4j.service.worker-heap-mib` | 384 (128–1024) |
| `extractpdf4j.service.metrics-enabled` | true; authenticated `/internal/metrics` |

Both the legacy CSV endpoint and document OCR/export endpoint use isolation
in this profile. Excess concurrency returns 429; timeout returns 504;
unprocessable input returns 422; unauthorized requests are rejected before
multipart allocation. The key protects enabled metrics and upload routes.
Readiness reflects the service lifecycle, not instantaneous capacity.
Metrics are approximate, fixed-cardinality and process-lifetime with no
document names, contents, or caller identifiers. Keep metrics private.

On timeout, the parent terminates observed worker processes, waits for
cleanup and only returns the slot after cleanup. Windows cleanup uses bounded
retries for transient filesystem locks and fails closed on persistent errors.
The worker supports printed OCR; unsupported neural/handwritten options are
rejected rather than silently downgraded. Configure shutdown grace beyond
the deadline; admission is fail-closed. JVM heap is not total native memory.
The supplied 1 GiB, two-CPU restricted container is a first-party measured
configuration, not a deployment guarantee.

## Security boundaries

**A separate JVM is not an operating-system sandbox.** Keep each trust
domain in an appropriate container/namespace, use non-root/read-only
execution, limit resource use and deny unnecessary network egress. Observed
process-tree tracking cannot guarantee cleanup of immediately orphaned
processes; OS creation, input copying and cleanup are not necessarily
interruptible. Use private ephemeral storage and a tested restart cleanup
procedure. The release scanner and automated load tests do not constitute
independent penetration testing, an operational SLA or compliance certification.

Follow the [enterprise engineering report](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/enterprise/PHASE6_ENTERPRISE.md)
for reproducible security probes, load testing, exact CI artifacts and reviewer
handover. See [benchmarks](../benchmarks.md) for remaining independent gates.
