# Phase 3 — advanced spatial and layout reconstruction

This is the next scoped increment of the [approved architecture](ARCHITECTURE_REVIEW.md).
It is stacked on the verified Phase 2 evidence API (PR #165, `b6b0da5`).
Phase 1 is merged. Phase 2 passed all three CI workflows but is still draft
pending review. Phase 3 does not merge either draft or authorize a release.

## Public API

Java 17+; one unified OCR parser, no new parser mode, provider or cloud
dependency. Advanced reconstruction is opt-in while quality/coverage
tradeoffs are evaluated. Existing defaults and public signatures remain.

```java
var parser = new com.extractpdf4j.parsers.IntelligentOcrParser("unfamiliar-document.pdf")
    .advancedLayoutReconstruction(true);

var result = parser.parseIntelligence();
System.out.println(com.extractpdf4j.intelligence.DocumentIntelligenceJson.export(result));
```

`parseDocument()` also exposes the advanced layout hypotheses when the
option is enabled. The existing extraction mode without this option is
unchanged. `layoutEngine(custom)` does not wrap/replace an injected
non-geometric layout engine; orientation remains separately gated.
Explicit `adaptivePreparation(false,false)` disables orientation recovery;
`pageRecovery(false)` disables the full-page alternate while leaving
the purely geometric analysis-frame correction available. Explicit
nonzero rotation is not overridden; nonlinear dewarp is not composed
with the geometry-only rotation. Explicit adaptive OSD is not repeated.

## 1. Spatial geometry and source integrity

* `OcrSpatialOrientation` votes on adjacent ordered OCR words using real
  engine block/paragraph/line/word metadata, strong word scores, common
  perpendicular overlap and a dominant direction. It respects horizontal
  LTR and RTL scripts, requires multiple supporting lines and a strong
  majority of directional pairs, and requires representation across the
  page before a nonzero rotation. Sideways proposals additionally require
  predominantly sideways word geometry. It abstains on sparse evidence,
  contradictory pairs, duplicate ordering metadata, low confidence,
  unsupported vertical-writing scripts and mixed orientations.
* `OcrPipeline` can rotate the **analysis** raster and all recognized
  word boxes by exact right angles, preserving raw text, token order,
  provider scores/scope, original source page and original source
  geometry. Existing inverse mapping is composed with the rotation.
  Original polygon vertices are preserved (their winding start can
  change with the analysis frame). No new OCR pass is needed in this
  path; original observations remain addressable, while upright
  analysis boxes support reading order and layout. This is not a new
  recognizer or document-specific correction.
* For poor printed Tesseract recognition with no accepted geometry
  proposal, `OcrPageOrientationRecovery` uses the existing bounded local
  OSD direction probe and at most one full alternate. A proposed
  orientation must materially improve reliable source coverage and
  retain strong matching observations **at their own physical
  locations**, not a document-wide text bag. It never infers a
  financial amount or performs arithmetic to choose an alternate.
* An OSD-supported alternate with a very large quality margin but
  conflicting primary evidence may be selected **for provisional
  layout review only**. Both full observation sets remain in recovery
  attempts; overlapping strong conflicts are marked review-required.
  The strict Phase 2 projection returns unresolved for every candidate
  on that provisional page, even if the candidate score looks reliable.
  Pages whose selected raw recognition remains predominantly weak are
  also withheld by strict advanced mode. This deliberately trades
  coverage for accuracy and is **not** an OCR correctness guarantee.
* Existing photo quadrilateral, illumination, skew and dewarp paths
  remain. Geometry-only mapping composes with supported perspective
  mapping; the full-page OSD retry refuses existing corners/dewarp
  rather than blindly rotating ambiguous photographs. This phase
  does not train a new photo/handwriting model.

## 2. Irregular borderless layout and reading order

`SpatialLayoutReconstruction` augments the existing geometric engine,
rather than replacing its supported ruled or borderless tables.
It looks only at tokens outside existing table regions; a second
hypothesis requires an observed textual header, a compatible full
anchor row, at least one sparse data row, repeated text/numeric
column support, unique run-to-column alignment, shared gutters
and nonoverlapping row bands. No filename, document vendor,
fixed page coordinates or specific semantic labels determine acceptance.

* An empty cell is a **structural hypothesis** with no asserted value,
  no source text and no token references. Nonempty cells preserve exact
  original token identity and observed geometry. No splitting, fabricating,
  deduplicating repeated business values or forcing missing amounts.
* Competing alignments, overlapping gutters, foreign tokens in the proposed
  region, and overlap with an existing table reject the extra hypothesis.
  The added grid is explicitly review-required. Existing tables and nested
  grids retain their cell contents/spans. New table blocks are indivisible
  during reading order reconstruction; remaining text blocks retain
  their original or rebuilt token ownership.
* In opt-in mode the additive `DocumentGraph.Kind.LINE` nodes under
  text blocks/cells project source-evidenced local line regions. Their
  boxes are the union of original source token boxes, their line bands
  are derived from the upright analysis frame when available. Mixed
  frames, ambiguous competing bands, disjoint same-band line segments
  and invalid references are reported rather than forcing a global
  reading order. No new semantic section/role or cross-page relationships
  are asserted.

This is intentionally conservative. Headerless, heavily wrapped,
semantically ambiguous tables and cross-page continuation are deferred
to semantic association/record assembly; the advanced option's irregular
grid claims remain unresolved in the strict API until reviewed or
validated by later semantic phases. An accurate-looking grid is a
structural hypothesis, not evidence of every factual role.

## 3. Resource and review bounds

* New geometry-only rotation: at most 12M prepared pixels, 20,000 OCR
  tokens, no extra primary recognition. No rotation if the original
  provider boxes exceed the physical source view.
* Poor printed-page recovery: at most 12M source pixels (respect the
  caller's pixel budget), existing bounded OSD previews (up to 8s
  per probe and at most one confirmation), one alternate full OCR
  pass with no nested region retries; once attempted it replaces,
  not multiplies, generic page recovery. Document time/deadline
  checkpoints are enforced around probes/recognition. The existing
  per-provider OCR timeout still applies inside a provider call.
* Additional irregular layout: 4,000 tokens, 200 bands, up to 12
  columns, 60 rows per candidate, eight added grids. Maximum line
  projection 4,000 tokens per parent. Conflicting alternate evidence
  checks are bounded to 2M potential comparisons. No speculative
  remote provider call or file-name-specific processing.
* The strict result retains selected source evidence and explicit
  unresolved candidates. The legacy API preserves its reviewable
  candidates and complete alternate attempts rather than silently
  replacing original text with normalized guesses.

## 4. Reproducible development verification (not frozen acceptance)

The original Phase 1/2 manifest, generator, scorer and ground truth are
unchanged. A separate `generate_spatial_dev.py` generates eight new rights-cleared
fictional synthetic dev fixtures: sparse stock and design tables, a
rotated invoice family (0/90/180/270), a contact form and multi-column
prose negative control. Variations share an explicit family ID; they
are not independent real-world documents or an acceptance corpus.

`evaluate_spatial.py` uses the **unchanged** Phase 1 exact-cell/grounded
record scorer and Phase 2 strict assertion audit. A new Java process per
case and mode alternates baseline/advanced order between cases. It
reports actual precision/recall, confidence intervals, counts, worst
cases, source support, rotation/document-type breakdown, elapsed wall
time, CPU and maximum child RSS (Linux KiB). Sample sizes are small;
these local timings are descriptive, not a concurrency/soak or
production capacity claim. Raw JSON uses no frozen inputs.

Java 17+ (run with Java 21.0.8 and release-17 classes), Tesseract 5.5.0,
English, Python, Pillow/DejaVu fonts, Linux/Unix resource reporting.
`CORE_CP` must point to exactly the tested compiled core plus dependencies,
without a previous ExtractPDF4J jar. Same command/heap/DPI per mode.

```bash
python -m unittest discover -s . -v
python generate_dev.py --output /tmp/di-dev
python generate_spatial_dev.py --output /tmp/di-spatial-dev
javac -cp "$CORE_CP" -d /tmp/di-probe DocumentIntelligenceAuditProbe.java DocumentIntelligenceSpatialProbe.java
OMP_THREAD_LIMIT=1 python evaluate_spatial.py /tmp/di-dev/manifest.json \
  --manifest-sha "$(sha256sum /tmp/di-dev/manifest.json | cut -d' ' -f1)" \
  --output /tmp/phase3-original.json \
  --command java -Xmx1024m -cp "/tmp/di-probe:$CORE_CP"
OMP_THREAD_LIMIT=1 python evaluate_spatial.py /tmp/di-spatial-dev/manifest.json \
  --manifest-sha "$(sha256sum /tmp/di-spatial-dev/manifest.json | cut -d' ' -f1)" \
  --output /tmp/phase3-spatial.json \
  --command java -Xmx1024m -cp "/tmp/di-probe:$CORE_CP"
```

No development corpus can satisfy frozen acceptance. The new opt-in
strict API still needs a full exact-cell acceptance adapter, independent
validation/coverage and later frozen stewardship. The reported legacy
metrics below use the unchanged acceptance-harness definitions; strict
grounded record and source-support metrics are separate. No comparison
against ABBYY, handwriting guarantees or 95%/zero unsupported general
claim.

The original and Phase 2 public API snapshots are both checked. The
new `api-pr165.json` was captured from source/POM blobs individually
matched to PR #165's exact Git tree (100 baseline blobs verified).
The CI additions allow draft stacked document-intelligence PRs to run
the existing checks and enforce both additive snapshots; main push
and deployment triggers remain unchanged.


## Measured development results (final paired run)

All 612 Java tests and 19 Python tests passed locally (0 failures). Both API snapshots passed (997 and 1230 signatures). Phase 2 CI passed all Java, documentation and enterprise workflows; stacked Phase 3 CI is pending. No frozen data was accessed. The legacy baseline mode reproduces Phase 2; unchanged exact scoring is applied to both modes. Legacy candidates are not strict assertions. Confidence intervals below are descriptive Wilson 95% item-level intervals, not independent-document acceptance guarantees; JSON also includes document-cluster bootstrap intervals for legacy metrics.

### Original development corpus (12 documents)

Manifest SHA-256: `59e4c25d66528fd78e2dea702ae84b0bd53db4577fc9fc6694922d696f017966`. [Raw paired report](phase3-original-dev-report.json).

| Metric | Phase 2 mode | Advanced mode |
|---|---|---|
| Legacy grounded record precision | 87.5% (14/16; CI 64.0–96.5%) | 90.9% (20/22; CI 72.2–97.5%) |
| Legacy grounded record recall | 58.3% (14/24; CI 38.8–75.5%) | 83.3% (20/24; CI 64.1–93.3%) |
| Legacy exact-cell precision | 91.1% (82/90; CI 83.4–95.4%) | 98.0% (100/102; CI 93.1–99.5%) |
| Legacy exact-cell recall | 71.9% (82/114; CI 63.1–79.4%) | 87.7% (100/114; CI 80.4–92.5%) |
| Strict grounded record precision | 100.0% (12/12; CI 75.8–100.0%) | 100.0% (14/14; CI 78.5–100.0%) |
| Strict grounded record recall | 50.0% (12/24; CI 31.4–68.6%) | 58.3% (14/24; CI 38.8–75.5%) |
| Strict source support | 100.0% (95/95; CI 96.1–100.0%) | 100.0% (105/105; CI 96.5–100.0%) |

| Mode | Legacy unsupported/values | Strict unsupported/asserted | Strict abstentions | Strict field unresolved | Total wall (s) | P50/P95 (s) | Child CPU (s) | Peak child RSS (KiB) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| baseline | 13/171 | 0/95 | 76 | 29 | 40.63 | 2.66/7.15 | 94.41 | 243904 |
| advanced | 5/202 | 0/105 | 97 | 36 | 36.90 | 2.65/4.88 | 83.99 | 208808 |

By document type (advanced mode; baseline and per-rotation intervals are in raw report):

| Type (documents) | Legacy record P | Legacy record R | Legacy cell P | Legacy cell R | Strict record P | Strict record R | Strict source support |
|---|---|---|---|---|---|---|---|
| RECEIPT (4) | 100.0% (8/8; CI 67.6–100.0%) | 100.0% (8/8; CI 67.6–100.0%) | 100.0% (24/24; CI 86.2–100.0%) | 100.0% (24/24; CI 86.2–100.0%) | 100.0% (4/4; CI 51.0–100.0%) | 50.0% (4/8; CI 21.5–78.5%) | 100.0% (20/20; CI 83.9–100.0%) |
| INVOICE (3) | 100.0% (6/6; CI 61.0–100.0%) | 75.0% (6/8; CI 40.9–92.9%) | 100.0% (36/36; CI 90.4–100.0%) | 75.0% (36/48; CI 61.2–85.1%) | 100.0% (6/6; CI 61.0–100.0%) | 75.0% (6/8; CI 40.9–92.9%) | 100.0% (60/60; CI 94.0–100.0%) |
| MEDICAL_RECEIPT (1) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (6/6; CI 61.0–100.0%) | 100.0% (6/6; CI 61.0–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (10/10; CI 72.2–100.0%) |
| BANK_STATEMENT (1) | 50.0% (1/2; CI 9.5–90.5%) | 50.0% (1/2; CI 9.5–90.5%) | 93.3% (14/15; CI 70.2–98.8%) | 93.3% (14/15; CI 70.2–98.8%) | N/A (0/0) | 0.0% (0/2; CI 0.0–65.8%) | N/A (0/0) |
| LAB_REPORT (1) | 50.0% (1/2; CI 9.5–90.5%) | 50.0% (1/2; CI 9.5–90.5%) | 91.7% (11/12; CI 64.6–98.5%) | 91.7% (11/12; CI 64.6–98.5%) | N/A (0/0) | 0.0% (0/2; CI 0.0–65.8%) | N/A (0/0) |
| INSURANCE_CLAIM (1) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (9/9; CI 70.1–100.0%) | 100.0% (9/9; CI 70.1–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (15/15; CI 79.6–100.0%) |
| MEDICAL_RECORD (1) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) |

Per-case exact counts (grounded matched / prediction / truth; strict grounded / truth):

| Case | Legacy record baseline → advanced | Exact cells baseline → advanced | Strict records baseline → advanced |
|---|---|---|---|
| repair-0 | 2/2/2 → 2/2/2 | 6/6/6 → 6/6/6 | 2/2 → 2/2 |
| repair-1 | 0/0/2 → 2/2/2 | 0/0/6 → 6/6/6 | 0/2 → 0/2 |
| repair-2 | 0/0/2 → 2/2/2 | 0/6/6 → 6/6/6 | 0/2 → 2/2 |
| repair-3 | 0/0/2 → 2/2/2 | 0/0/6 → 6/6/6 | 0/2 → 0/2 |
| invoice-0 | 2/2/2 → 2/2/2 | 12/12/12 → 12/12/12 | 2/2 → 2/2 |
| invoice-1 | 0/0/2 → 0/0/2 | 0/0/12 → 0/0/12 | 0/2 → 0/2 |
| medical | 2/2/2 → 2/2/2 | 6/6/6 → 6/6/6 | 2/2 → 2/2 |
| bank | 1/2/2 → 1/2/2 | 14/15/15 → 14/15/15 | 0/2 → 0/2 |
| lab | 1/2/2 → 1/2/2 | 11/12/12 → 11/12/12 | 0/2 → 0/2 |
| claim | 2/2/2 → 2/2/2 | 9/9/9 → 9/9/9 | 2/2 → 2/2 |
| negative | 0/0/0 → 0/0/0 | 0/0/0 → 0/0/0 | 0/0 → 0/0 |
| multipage | 4/4/4 → 4/4/4 | 24/24/24 → 24/24/24 | 4/4 → 4/4 |

### Spatial challenge development corpus (8 documents)

Manifest SHA-256: `2f92a8dda086a2f09fd5e6bbc521c1874c58b152eb205bec9970dc1b2bf1a664`. [Raw paired report](phase3-spatial-dev-report.json).

| Metric | Phase 2 mode | Advanced mode |
|---|---|---|
| Legacy grounded record precision | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (11/11; CI 74.1–100.0%) |
| Legacy grounded record recall | 14.3% (2/14; CI 4.0–39.9%) | 78.6% (11/14; CI 52.4–92.4%) |
| Legacy exact-cell precision | 27.1% (13/48; CI 16.6–41.0%) | 100.0% (76/76; CI 95.2–100.0%) |
| Legacy exact-cell recall | 17.1% (13/76; CI 10.3–27.1%) | 100.0% (76/76; CI 95.2–100.0%) |
| Strict grounded record precision | 100.0% (2/2; CI 34.2–100.0%) | 100.0% (4/4; CI 51.0–100.0%) |
| Strict grounded record recall | 14.3% (2/14; CI 4.0–39.9%) | 28.6% (4/14; CI 11.7–54.6%) |
| Strict source support | 88.9% (32/36; CI 74.7–95.6%) | 100.0% (40/40; CI 91.2–100.0%) |

| Mode | Legacy unsupported/values | Strict unsupported/asserted | Strict abstentions | Strict field unresolved | Total wall (s) | P50/P95 (s) | Child CPU (s) | Peak child RSS (KiB) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| baseline | 26/65 | 4/36 | 29 | 9 | 27.97 | 2.60/6.27 | 61.34 | 248276 |
| advanced | 2/135 | 0/40 | 95 | 18 | 24.48 | 2.67/4.94 | 53.68 | 174020 |

By document type (advanced mode; baseline and per-rotation intervals are in raw report):

| Type (documents) | Legacy record P | Legacy record R | Legacy cell P | Legacy cell R | Strict record P | Strict record R | Strict source support |
|---|---|---|---|---|---|---|---|
| RECEIPT (1) | N/A (0/0) | 0.0% (0/3; CI 0.0–56.1%) | 100.0% (12/12; CI 75.8–100.0%) | 100.0% (12/12; CI 75.8–100.0%) | N/A (0/0) | 0.0% (0/3; CI 0.0–56.1%) | N/A (0/0) |
| INVOICE (5) | 100.0% (11/11; CI 74.1–100.0%) | 100.0% (11/11; CI 74.1–100.0%) | 100.0% (64/64; CI 94.3–100.0%) | 100.0% (64/64; CI 94.3–100.0%) | 100.0% (4/4; CI 51.0–100.0%) | 36.4% (4/11; CI 15.2–64.6%) | 100.0% (40/40; CI 91.2–100.0%) |
| FORM (1) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) |
| UNKNOWN (1) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) | N/A (0/0) |

Per-case exact counts (grounded matched / prediction / truth; strict grounded / truth):

| Case | Legacy record baseline → advanced | Exact cells baseline → advanced | Strict records baseline → advanced |
|---|---|---|---|
| stock-sparse | 0/0/3 → 0/0/3 | 0/0/12 → 12/12/12 | 0/3 → 0/3 |
| design-sparse | 0/0/3 → 3/3/3 | 0/0/16 → 16/16/16 | 0/3 → 0/3 |
| supply-0 | 2/2/2 → 2/2/2 | 12/12/12 → 12/12/12 | 2/2 → 2/2 |
| supply-90 | 0/0/2 → 2/2/2 | 0/12/12 → 12/12/12 | 0/2 → 0/2 |
| supply-180 | 0/0/2 → 2/2/2 | 0/12/12 → 12/12/12 | 0/2 → 0/2 |
| supply-270 | 0/0/2 → 2/2/2 | 1/12/12 → 12/12/12 | 0/2 → 2/2 |
| contact-form | 0/0/0 → 0/0/0 | 0/0/0 → 0/0/0 | 0/0 → 0/0 |
| garden-columns | 0/0/0 → 0/0/0 | 0/0/0 → 0/0/0 | 0/0 → 0/0 |

### Ranked remaining failure modes

1. Strict semantic association and candidate verification: all 54 advanced document-field candidates remain unresolved. Strict records recover only 18/38 across both development corpora. The irregular design invoice and conflicting rotated pages require independent source/association validation; no strict assertion is made merely because candidate tables are correct.
2. Remaining spatial/table gaps: the original alternate invoice misses 12/12 cells and 2/2 records. The sparse stock receipt reconstructs 12/12 cells but recognizes 0/3 records (semantic role association missing). Bank and lab each return one incorrect legacy record and miss strict complete records.
3. OCR text/evidence uncertainty: legacy candidates still include 5/202 and 2/135 unsupported values, respectively. Phase 2 strict evidence had four unsupported assertions on the new distorted orientation fixtures; advanced provisional selection and abstention result in zero on these two runs (145 observed assertions, not proof of general zero).
4. External generalization/resource limits: only 20 synthetic development documents, small and correlated families; no unseen frozen validation, actual cross-vendor corpus, sustained load measurements, handwritten or complex mixed-orientation verification. Cross-page continuation and advanced nested/merged structures require further work.

Neither the 95% record target nor the strict acceptance targets have been achieved. Do not use these measurements for release certification. Preserve the frozen split, unchanged metrics and explicit unresolved outputs in subsequent phases.
