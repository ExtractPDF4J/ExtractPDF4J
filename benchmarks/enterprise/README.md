# Enterprise OCR candidate acceptance

## Local evidence (26 December 2026)

Source compiled against cached Java 17 dependency APIs with ECJ; 88 focused JVM
tests passed. This is not a complete Maven reactor build: the workspace could
not resolve Maven Central. 17 OCR benchmark Python tests passed.

A local Spring Boot service used a single shared upload slot, 384 MiB max heap,
two active JVM processors, Tesseract, English and a private temp directory.
The fixtures were generated and contain no personal information.

| Check | Observed result |
|---|---|
| Security probe | 13/13 passed, including malformed/oversized raster, encrypted and over-page-limit PDFs, wrong/missing API key, invalid options, sanitized searchable PDF and recovery health |
| Sustained loopback workload | 120.23 seconds, three concurrent clients; PNG and PDF inputs |
| Completed valid OCR | 97; 0 incorrect successful responses; 0 unexpected HTTP/transport failures |
| Backpressure | 1,293 deliberate HTTP 429 responses with Retry-After |
| Successful throughput | 0.807 requests/second (one slot) |
| Successful latency | p50 0.951 s; p95 3.175 s; max 5.409 s |
| Sampled JVM + descendants RSS | peak 431.27 MiB; final 241.49 MiB |
| Temporary adapter artifacts | none found after completion |

RSS is sampled at roughly 0.5 seconds, not container cgroup memory; the CPU
sample represents only currently live processes, not cumulative workload CPU.
Two minutes on one synthetic invoice is a bounded sustained regression, **not**
an endurance test or proof of leak-free or representative production performance.

## GitHub Actions container evidence

[Run 51846057132](https://github.com/ExtractPDF4J/ExtractPDF4J/actions/runs/51846057132)
built and started the non-root read-only container with 1 GiB/2 CPU/128 pids,
passed 13/13 security probes, passed a sustained 120.12-second workload (306
correct OCR responses, 1,497 expected backpressure responses, 2.547 successful
requests/s, p50 0.381 s, p95 0.421 s, maximum 0.463 s), did not OOM and found
no residual OCR adapter temporary directories. It generated the vulnerability
report and SBOM, but the release gate failed with 17 fixable high/critical
findings (18 high/critical total, 182 total findings) in the original
dependency stack, including Jackson 2, Tomcat 10.1 and Spring Framework 6.2.
The subsequent candidate upgrades Spring Boot to 4.2.0, aligns tests with its
managed dependencies and sets the observed Jackson 2 fixed-version floor.
Re-scan and triage required; the previous image is not security-cleared.

## Reproduce

```sh
docker compose up --build -d
python -m pip install Pillow pypdf psutil
python benchmarks/enterprise/security_probe.py http://127.0.0.1:8080
python benchmarks/enterprise/load_profile.py http://127.0.0.1:8080 --seconds 120 --clients 3 --output load.json
docker compose down
```

For authentication testing start the service with an operator-selected
EXTRACTPDF4J_SERVICE_API_KEY and set EXTRACTPDF4J_TEST_API_KEY in the test
environment; pass --expect-api-key to the security probe. Do not commit secrets.
The GitHub Actions Enterprise OCR acceptance job actually builds the image,
checks non-root operation and Tesseract, runs security tests and a load profile
under 1 GiB/2 CPU, gathers cgroup/container statistics, checks cleanup, and
generates a vulnerability scan and CycloneDX SBOM. A manual dispatch supports
120–3600 seconds. Fixable high/critical findings fail the gate.

## Threat model and release decisions

- Reject unauthenticated requests when configured, and do admission before
  multipart allocation; concurrent excess returns 429. Both endpoints have a
  shared service semaphore. Bounded multipart size, page geometry, input kind,
  encryption, page count, token and output caps mitigate resource exhaustion.
- Restrict built-in OCR subprocess inherited environment, close stdin, track
  observed descendants and remove private temporary directories after the run.
  Process tracking is best-effort, not a native-code sandbox.
- Public service errors avoid filename, OCR text and stack traces; responses
  include no-store and nosniff. The REST searchable export is a new rasterized
  document, not a copy of untrusted active PDF content.
- Run behind a TLS reverse proxy with authentication/rate limits and explicit
  request timeouts. Never expose an unauthenticated production ingestion service.
  Keep a restricted non-root worker/container, deny egress where feasible,
  use patched parser/native packages and operator-provisioned models. Do not
  log, retain or upload real identity, banking or medical files to public CI.
- Remaining acceptance: successful actual container build/runtime, vulnerability
  triage and scanner evidence, realistic multi-page/multilingual endurance
  workloads, independent hostile-input/penetration review and production
  deployment controls. Local behavioral checks are not an independent audit,
  compliance certification or assurance against all malformed inputs.

Related: [OWASP File Upload Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html).

## Phase 6 enterprise profile

See [Phase 6 enterprise engineering and verification](PHASE6_ENTERPRISE.md) for the
new fail-closed, opt-in isolated worker profile, authenticated operational metrics,
strict business JSON, updated measured baseline, local fault injection and the
independent security/endurance handoff. The pre-existing in-process acceptance
workflow and historical results above remain separate.
