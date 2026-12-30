# Development baseline — Phase 1 review (2026-12-30)

**Not held-out performance. Do not interpret these measurements as release
acceptance, ABBYY parity, or independent real-world accuracy. No frozen corpus
has been supplied, inspected, run, or used for tuning.**

Main baseline: `9fd0ab89a48f1a99e97d3a11c94c1830d5ecde9b`.
Current pre-review implementation: PR #164 `95990d9bcbe0d59c5df73e1c6ea3fa106caff728`.
Both exact core production source trees were checked against GitHub blob
hashes and compiled locally; existing source behavior was not changed.
Generated dev manifest SHA-256:
`59e4c25d66528fd78e2dea702ae84b0bd53db4577fc9fc6694922d696f017966`.
Repeated generator run produced the same manifest hash in this environment.
Twelve original documents / 13 pages, 24 exhaustive business records,
114 cells, 35 explicit field roles, 7 domain groups, all printed.
The corpus contains three rotated receipts, upright controls, ruled and
borderless financial tables, one two-page invoice, claims, lab, statement
and nonfinancial negative control. It does not yet test representative
real-world handwriting, degradation, jurisdictions or source families.

Run command and contract: [README.md](README.md).
Actual aggregate reports with per-domain, content/rotation, sample counts,
confidence intervals and worst-case numeric counts:
[main](baseline-main-dev.json), [PR #164](baseline-pr164-dev.json).
Use the checked-in reports for exact counts, not rounded percentages.

## Measured overall

| Metric | Main | PR #164 |
|---|---:|---:|
| Document outputs | 12/12 | 12/12 |
| Whole record, content precision | 12/14 = 85.71% | 14/16 = 87.50% |
| Whole record, content recall | 12/24 = 50.00% | 14/24 = 58.33% |
| Whole record, **grounded precision** | 0/14 (legacy missing additive provenance fields) | 14/16 = 87.50% |
| Whole record, **grounded recall** | 0/24 (legacy missing additive provenance fields) | 14/24 = 58.33% |
| Exact cell precision | 82/90 = 91.11% | 82/90 = 91.11% |
| Exact cell recall | 82/114 = 71.93% | 82/114 = 71.93% |
| Grounded explicit-field precision | 0/20 | 25/29 = 86.21% |
| Grounded explicit-field recall | 0/35 | 25/35 = 71.43% |
| Unsupported asserted values | 78/158 (70 evidence contract failures, 8 source mismatch) | 13/171 (13 source mismatch) |
| Explicit unresolved values | 0 | 0 |

Main's missing newer JSON source fields are genuine failures of the new
evidence contract, not proof that it recognized zero text or invented all
values. Content-only measurements separate this schema gap from text/role
accuracy. Unsupported assertion counts are conservative and include
ordinary OCR/source errors, not solely generative hallucination. Under the
user's hard rule neither revision passes zero unsupported assertions.

PR #164 Wilson descriptive 95% intervals and document-cluster bootstrap:
record precision 63.98–96.50% / 68.75–100%; recall 38.83–75.53% /
29.17–83.33%; cell precision 83.43–95.43% / 71.11–100%; cell recall
63.07–79.36% / 40.28–93.20%. Small, related synthetic documents limit
inference; bootstrap intervals do not cover unrepresented failure types.

## PR #164 per ground-truth document type

Entries show matches/denominator, percentage and Wilson descriptive 95%
interval. Exact document-cluster intervals are in the JSON reports. N/A =
zero denominator, not perfect performance.

| Domain | Documents | Record P | Record R | Cell P | Cell R | Unsupported |
|---|---:|---|---|---|---|---:|
| Receipt | 4 | 2/2 (100%; 34.2–100%) | 2/8 (25%; 7.1–59.1%) | 6/12 (50%; 25.4–74.6%) | 6/24 (25%; 12.0–44.9%) | 8 |
| Invoice | 3 | 6/6 (100%; 61.0–100%) | 6/8 (75%; 40.9–92.9%) | 36/36 (100%; 90.4–100%) | 36/48 (75%; 61.2–85.1%) | 1 |
| Medical receipt | 1 | 2/2 (100%; 34.2–100%) | 2/2 (100%; 34.2–100%) | 6/6 (100%; 61.0–100%) | 6/6 (100%; 61.0–100%) | 0 |
| Bank statement | 1 | 1/2 (50%; 9.5–90.5%) | 1/2 (50%; 9.5–90.5%) | 14/15 (93.3%; 70.2–98.8%) | 14/15 (93.3%; 70.2–98.8%) | 2 |
| Lab report | 1 | 1/2 (50%; 9.5–90.5%) | 1/2 (50%; 9.5–90.5%) | 11/12 (91.7%; 64.6–98.5%) | 11/12 (91.7%; 64.6–98.5%) | 2 |
| Insurance claim | 1 | 2/2 (100%; 34.2–100%) | 2/2 (100%; 34.2–100%) | 9/9 (100%; 70.1–100%) | 9/9 (100%; 70.1–100%) | 0 |
| Medical record (negative) | 1 | N/A | N/A | N/A | N/A | 0 |

Rotation stratification: upright 9 docs yielded 14/18 grounded records,
82/96 exact cells; each 90, 180 and 270 degree rotated receipt (one doc each)
returned 0/2 records and 0/6 exact cells. No handwriting accuracy estimate:
no handwritten case in this dev corpus.

## Ranked failure analysis

Ranking combines record FP+FN, cell FP+FN, unsupported assertions and
failed-document count; it is an investigation queue, not an independent
estimate of prevalence.

1. **Orientation and unreliable geometry** — 90/180/270 cases collectively
   lost 6 records and 18 exact cells. Worst `repair-2` (180°) emitted six
   false cells, zero exact cells and six unsupported claims (20 error
   points). `repair-1` and `repair-3` each scored 9 error points. Risk:
   confidence alone can be high while reading order and geometry are wrong.
2. **Borderless multi-column invoice structure** — `invoice-1` lost both
   records and all 12 annotated cells (15 points). Existing two-column
   fallback is not sufficient for independent quantity, rate and amount
   roles; need typed layout hypotheses and constrained assignment.
3. **Correct table but wrong/incomplete record** — statement and lab each
   recovered almost all cells (14/15 and 11/12) but only 1/2 complete
   records, each with two unsupported value observations (6 points each).
   Improve semantic-role and typed source grounding, not just cell count.
4. **Other field/provenance gaps** — 25/35 grounded explicit fields; 13/171
   emitted assertions failed independent source checking despite valid
   transport metadata. A cautious review flag does not make a wrong
   assertion correct. Introduce explicit unresolved state.
5. **Cross-page, handwriting and real-world representativeness** — the
   simple two-page invoice development case does not establish arbitrary
   continuations, sections, mixed currencies, complex claims or handwriting
   capability. A larger independent validation and steward-held frozen
   corpus are required.

An earlier run before strengthening linked-token containment returned the same aggregate counts.
No claim that a failure cause is fully established by an aggregate count;
diagnose on new dev examples, not frozen cases. See
[architecture proposal](ARCHITECTURE_REVIEW.md).

## Runtime and tests

Local JDK 21, Tesseract 5.5.0, 150 DPI, one fresh JVM per input,
`OMP_THREAD_LIMIT=1`, 384 MiB Java heap. One sequential run per revision;
wall totals 46.40s vs 36.28s for this dev suite. Not a paired latency or
Oracle production benchmark; no RSS/CPU/endurance conclusion. The prior
PR #164 timing and resource observations remain separate.

- Both exact core production builds passed.
- Existing main 154 public declarations / 996 signatures all retained in PR
  #164. PR snapshot covers 154 declarations / 997 signatures.
- Added 12 evaluator/API-diff regression tests, all passed locally.
- Added 3 Java consumer compatibility tests, all passed locally; complete core suite **592 tests, 0 failures/errors/skips** with exact previous test sources and the new compatibility test.
- CI will retain the existing tests, add these evaluator unit and signature
  checks, and run the established Java suites.
- The held-out acceptance targets remain **unmet/unverified**. No production
  behavior change, merge, deployment, Maven publication or independent
  ABBYY/security certification is part of this review phase.

**Stop at review:** obtain approval on metric definitions, architecture and
phase plan; then implement against dev/validation only. The steward must
supply the locked unseen corpus independently of development.
