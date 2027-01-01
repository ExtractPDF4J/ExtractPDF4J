# Phase 6 — enterprise-ready processing: engineering and verification

## Starting point and threat model

Base: Phase 5 merge `535d1444945a86dbcd49fdcc5b717eb5932535c1`.
The underlying core library, public extraction APIs, existing benchmarks and frozen-corpus gates are unchanged. The official Spring service already limited upload size, page and pixel counts, request concurrency, OCR token and binary export budgets; it supported an optional API key, no-store, safe export and a restricted OCI image. The old service did **not** fail startup when an enterprise key was absent, expose readiness/operational counters, or enforce an external wall-clock deadline on PDF parsing/native OCR. A cooperative OCR budget is not a hard timeout. Phase 6 adds these protections without imposing per-document JVM startup on the default fast path.

A verified prior CI image run (53070431804, head `bdc8ee914d2fe2de9fd8b707918458274ea93061`) completed 900.25 seconds with 3,040 correct requests, 11,386 deliberate 429s, zero unexpected responses, 3.377 accepted requests/s, p50 0.275 s, p95 0.350 s, sampled Docker memory peak 263.6 MiB (1,800 samples), and peak 31 PIDs. All 13 security probes passed; the scanner reported 128 medium and 27 low findings, zero high/critical. Artifact 18373223550 SHA-256 `58cbd08b7d0bd0409c8705cedb9a872e0ecf3c0d131aa6c80617282ef8fd0d4a`. That was a first-party synthetic container regression, not independent security clearance.

## Production profile (opt-in, printed OCR only)

Use an operator-generated random API key (minimum 16 characters; longer is recommended), authenticated TLS reverse proxy, rate limiting and request body/read/write timeouts at the edge. Do not expose a public upload endpoint without authentication. The enterprise profile refuses to start without a key and protects every POST before multipart allocation, rejects multiple key headers, rejects oversize requests and rejects excess concurrency without a queue. `GET /healthz` remains the minimal liveness endpoint; `/readyz` reflects lifecycle (not instantaneous capacity). During shutdown new POSTs receive 503 with Retry-After when the server is still accepting connections; the existing server may also close new connections as it drains. Use a termination grace period longer than the configured deadline. `GET /internal/metrics` is disabled by default; when enabled, it requires the same key and emits only fixed-cardinality process-lifetime counters, active/capacity, duration sum/max and readiness. It contains no document text, filenames, keys, caller identity or request labels. Snapshots are approximate under concurrency, not billing/audit records; a restart resets counters. Never expose the metrics path publicly.

The new `enterprise` Spring profile starts a separate JVM per admitted document for **both** old table CSV and document OCR/exports, with a configurable worker heap and hard parent-side wait deadline. Untrusted filename and request text are not placed on the command line. A private job directory (0700 on POSIX) contains the bounded input, request configuration and bounded output; the parent strips inherited environment except a short operational allowlist, suppresses worker stdout/stderr, closes stdin, kills the root and observed descendants on timeout/failure/completion, and attempts recursive cleanup without following symlinks. Cleanup failure fails the request and logs a generic warning. Deadline returns 504 rather than an invented result; capacity is returned only after cleanup. Existing HTTP routes and normal formats are unchanged. `format=business` on `/api/extract/document` additionally returns the versioned Phase 5 strict evidence-first projection (`schemaVersion: 1`, evidence, scopes, records, links, checks, unresolved issues). It deliberately withholds ambiguous currency, never guesses a missing value. Existing `format=json` remains the legacy OCR document. This is the official core service, not the separately hosted web-demo API.

The isolated profile currently supports printed OCR only. Neural/handwriting modes are rejected rather than silently downgraded; model provisioning, multi-language packs and neural lifecycle limits require separate review. The one-slot profile uses a 192 MiB parent heap in the Docker Compose override and a 384 MiB worker heap. JVM heap is not total memory; native memory, PDFBox scratch files, OCR subprocesses, tmpfs and OS buffers also consume the cgroup budget. Use the supplied 1 GiB/2 CPU/128 PID restricted container as a minimum measured configuration, raise limits or keep one slot if additional workloads require it. Do not multiply worker slots without capacity testing. Configure `extractpdf4j.service.hard-timeout-seconds` (1–300) and `extractpdf4j.service.worker-heap-mib` (128–1024); set graceful shutdown time greater than the deadline. The normal profile retains in-process speed and its cooperative parser limits, not the hard deadline.

**Isolation is not a sandbox.** Same-user processes may access the same filesystem and other process state; observed-descendant tracking cannot guarantee capture of an immediately orphaned descendant. The deadline begins after multipart admission; OS process creation, stalled input copying and forced cleanup are not guaranteed interruptible. Use OS/cgroup/namespace isolation, separate trust domains, non-root/read-only runtime, bounded tmpfs, no privileged credentials in the worker trust domain and denied egress as appropriate. For hostile multi-tenant workloads, isolate at the container/job boundary and have an independent reviewer test it. A killed host/container may leave data until tmpfs/container teardown; a direct-JVM deployment must use private ephemeral storage and audited restart cleanup. Metrics are not a tamper-proof regulatory audit trail. Enterprise-ready engineering does not establish PCI, HIPAA, SOC 2 or any other compliance certification.

## Reproduce development and CI evidence

```sh
mvn -B verify
python3 -m unittest discover -s benchmarks/enterprise -p 'test_*.py'
# Bash; keep the generated key in your local environment, never in source or URLs.
export EXTRACTPDF4J_SERVICE_API_KEY="$(openssl rand -hex 32)"
export EXTRACTPDF4J_TEST_API_KEY="$EXTRACTPDF4J_SERVICE_API_KEY"
docker compose -f docker-compose.yml -f docker-compose.enterprise.yml up --build -d
python -m pip install Pillow pypdf psutil
python benchmarks/enterprise/security_probe.py http://127.0.0.1:8080 --expect-api-key
python benchmarks/enterprise/enterprise_probe.py http://127.0.0.1:8080
python benchmarks/enterprise/load_profile.py http://127.0.0.1:8080 --seconds 900 --clients 1 --extended --min-per-case 3 --output enterprise-load.json
# Optional separately preregistered --p95-limit <seconds>; never change a gate after observing results.
docker compose -f docker-compose.yml -f docker-compose.enterprise.yml down
```

All runners are loopback-only and use synthetic fixtures, including 2/3-page PDFs with distinct IDs/totals on each page; the page-specific evaluator rejects missing/reordered/duplicated fields. Existing 8-case fast-path gate, 900-second container regression, security checks, SBOM and zero-high/critical scan gate remain unchanged. The additional enterprise CI starts the exact same image under the restricted settings, runs the original security probes, strict-business ambiguity and explicit-currency checks, readiness/metrics, malformed-input and recovery tests, 120-second isolated multi-page load, and a separate one-shot sleeping OCR fixture (8-second deadline, real 504, subsequent valid request, no residual job directory or observed sleep process). It also verifies fail-closed startup. All workloads are fictional; this does not constitute representative real-world accuracy, throughput or hours/days of endurance.

Local results in `phase6-local-results.json` are against a hash-verified Phase 5 CI Linux service JAR and the same JAR with recompiled changed service classes/resources. The environment had JDK 21 and Tesseract 5.5.0, not Docker or a complete Maven toolchain; the published candidate must run the actual CI build. The new format was exercised against the later locally rebuilt service; the earlier 60-second and 80-second profiles were run before that opt-in addition. The 60-second comparison is descriptive (one run per configuration, background host noise), not a formal non-regression threshold. Isolation has intentional startup overhead and is not the fast/default path. The existing 12-document 14.54 s target requires its own same-machine repeated benchmark; this service load sample does not replace that metric.

## Independent reviewer and release handoff

- Verify exact commit, image digest, SBOM and current scanner database; triage all findings, no silent ignore or high/critical gate reduction. Independently test authenticated admission, malformed/recursive files, parser/native failure, cleanup after termination, process/egress isolation, tenant segregation, restart/rollback, reverse proxy slow uploads and rate limiting. Run only against a separately authorized disposable staging target. Record fixture provenance, configuration, sample counts and observed deviations without uploading real documents.
- Use independently curated rights-cleared, de-identified validation data for realistic multi-page/multilingual and natural handwriting endurance. Keep frozen acceptance corpus untouched; independent accuracy acceptance and ABBYY licensed comparison follow the Phase 5 closeout protocol. Document installed languages/model versions, client mix, resource ceilings, p50/p95/p99, peak and settled cgroup memory, orphan/temporary artifacts, unexpected errors, page-level accuracy and abstentions. Do not compare different hardware or claim results from unavailable data.
- Run sustained 15/60-minute profiles, then operator-supervised longer endurance on staging, including restart and recovery. Require no unexplained 5xx, OOM or retained source data, expected 429 with Retry-After, all intended cases exercised, and predeclared latency/resource ceilings. Obtain independent reviewer signoff. The Oracle free-tier direct deployment has not been tested or changed. Separate Phase 5 demo PRs are not merged by this change; production rollout requires operator approval and verification.

The cumulative mandatory validation exclusion catalogue is extended with the
enterprise synthetic source families and generated document digests. PDF encoders
can change timestamps/bytes on regeneration; reviewers must exclude **all**
variants of the listed enterprise-development families, not only exact hashes.
The existing frozen protocol and numerical gates are unchanged.

## Restricted-container native library follow-up

The Phase 6 CI run 53088107812 passed the 900-second fast-path workload
(2,438 successful requests, 11,267 expected throttles, zero unexpected
responses, p95 0.449 s) but failed the isolated legacy CSV route (HTTP 422).
The original child suppressed document-bearing errors and did not identify
the exact cause. On a separate synthetic local test the JavaCPP/OpenCV
fallback unpacked approximately 122 MiB of native libraries into scratch when
the home directory was unavailable. The candidate explicitly separates
noexec upload scratch (/tmp) from a bounded, service-owned executable
native-only tmpfs (/var/cache/extractpdf4j); isolated jobs get a fresh private
native cache and cleanup on success/failure. Only a numeric worker exit
category is logged. Both upload and native cache are checked for cleanup.
The same read-only root, non-root, memory/CPU/PID limits and original
15-minute workload remain; the short isolated verification now precedes
the long soak and also verifies expected CSV values. Custom read-only Docker
deployments must provision the second mount as in Compose. This is a
hypothesis-driven remediation, not claimed successful until the exact CI
image is tested. The cache permits native library execution solely in that
bounded mount; it is not an OS sandbox or an independent security audit.

Local follow-up on the hash-verified CI 18381002259 service JAR with only the
two worker classes recompiled (JDK 21, not Docker) confirmed the legacy CSV
route returns HTTP 200 and contains the synthetic ID and exact total. The
full enterprise probe then passed: eight admitted/completed, seven successes,
one expected malformed-input rejection, no retained job directories in either
scratch root. All 13 isolated security checks passed. An initial sequential
test encountered a genuine 429 when the next request arrived before the
previous Servlet filter's finally block released admission; the probe now
reads authenticated completion metrics and requires quiescence within five
seconds before each new request. It does not retry any unsuccessful POST,
accept different codes, or reduce the concurrent-load gate. Container
verification is still required on the new head.
