# Phase 4 follow-up: guarded semantic reconstruction

This is an additive follow-up to the initial Phase 4 revision
`9309807e35b762ff2c53fbffe33264f45b19522b`. It does not alter the
frozen acceptance evaluator, existing strict metrics, OCR modes, or legacy
public outputs.

## Delivered

* Label association in verified common rotation analysis coordinates; original
  evidence spans and source coordinates are preserved. Provisional orientations,
  competing labels and values crossing a control corridor remain unresolved.
  The original strict claim is only promoted to a verified semantic association
  when its evidence and literal exactly agree with the semantic candidate.
* Header-based financial record interpretation and boundary-stroke handling.
  A thin grid-boundary stroke contaminating a cell prevents the whole cell
  from becoming an observed assertion. It is never silently removed. An
  independently verified date token can still support the record's date
  literal, but ambiguous calendar ordering is not inferred.
* Cross-page record continuation: explicitly identified complementary boundary
  rows of adjacent pages with matching unique document and record identifiers,
  repeated compatible schema and observed continuation cue can link existing
  original role claim IDs. Conflicts, duplicates, missing cues, and unknown
  identities do not create an assembled record. Page-local claims remain
  unchanged. The strict record metric remains unchanged; a separate diagnostic
  measures the source-supported continuation link, not a fabricated record.
* Separate OCR recognition, spatial reconstruction, entity classification,
  label-association, record completeness, cross-page relationship, and semantic
  interpretation confidence dimensions: `SemanticDocumentResult.confidenceAssessments()`
  and `semantic.confidenceAssessments` in opt-in JSON. Raw recognition confidence
  and heuristic association support are limited to their own dimensions;
  other dimensions expose discrete support states and explicit bases. These
  are not calibrated probabilities.
* `SemanticDocumentResult.recordContinuations()` and
  `semantic.recordContinuations` expose the original claim references and
  unresolved roles; graph relations distinguish verified and possible links.
* Developer evaluator audits confidence scope, exact source claims and complete
  role coverage, independently recomputes derived amounts, preserves the primary
  record/cell denominator, and adds an explicitly annotated continuation metric.
  Added independently drawn fictional digital PDFs, a mixed digital/scanned
  packet, and explicit split financial records to development coverage.

## Measured development results

Compared with initial Phase 4 on 33 development documents, including the 30
unchanged existing cases and three newly generated cases. Baseline and candidate
were evaluated on the same immutable manifests. No frozen data was accessed.

| Dev corpus | Documents | Grounded records (previous → candidate) | Strict exact cells (previous → candidate) |
|---|---:|---:|---:|
| Original | 12 | 23/24 → 23/24 | 112/114 → 112/114 |
| Spatial | 8 | 10/14 → 10/14 | 52/76 → 52/76 |
| Completion | 6 | 10/10 → 10/10 | 61/62 → 61/62 |
| Semantic | 4 | 6/6 → 6/6 | 30/30 → 30/30 |
| Digital/mixed | 3 | 5/9 → 8/9 | 62/63 → 62/63 |
| Combined | 33 | 54/63 → 57/63 | 317/345 → 317/345 |

| Metric | Previous | Candidate |
|---|---:|---:|
| Grounded record precision | 54/56 = 96.43% | 57/57 = 100% |
| Grounded record recall | 54/63 = 85.71% | 57/63 = 90.48% |
| Exact cell precision | 317/319 = 99.37% | 317/318 = 99.69% |
| Exact cell recall | 317/345 = 91.88% | 317/345 = 91.88% |
| Unsupported observed assertions | 1/555 | 0/563 |
| Verified association precision | 17/17 | 20/20 |
| Verified association recall | 17/20 | 20/20 |
| Grounded bank transactions | 3/4 | 4/4 |
| Explicit record continuation | 0/1 | 1/1 |
| Annotated reconciliation | 8/8 | 8/8 |
| Invalid derived checks | 0/22 | 0/22 |
| Invalid confidence assessments | Not present | 0/1608 |

Item-level descriptive 95% Wilson intervals: candidate record precision
93.69–100%, recall 80.74–95.56%; cell precision 98.24–99.94%, recall
88.52–94.33%. These are descriptive results on synthetic development documents,
not an independent estimate of real-world accuracy. Candidate confidence scopes
passed structural audit; independent calibration remains outstanding.

See the [combined report](phase4-followup-reports/combined-dev.json), with
per-document-type and rotation sample counts, confidence intervals and worst cases,
and complete individual reports: [original](phase4-followup-reports/original-dev.json),
[spatial](phase4-followup-reports/spatial-dev.json),
[completion](phase4-followup-reports/completion-dev.json),
[semantic](phase4-followup-reports/semantic-dev.json),
[digital/mixed](phase4-followup-reports/hybrid-dev.json).
Timing is local under concurrent benchmark load, not a production throughput claim.

## Reproduction

Generate the original, spatial and completion dev sets using the existing
`--output` generator arguments. Generate semantic and hybrid sets with
`python generate_semantic_dev.py /tmp/semantic-dev` and
`python generate_semantic_hybrid_dev.py /tmp/hybrid-dev` (Pillow and ReportLab).
The report includes each exact manifest SHA-256 and the candidate source digest.
Use separate runtime classpaths and compile DocumentIntelligenceSemanticProbe.java
against each revision. Follow [the independent protocol](INDEPENDENT_SEMANTIC_VALIDATION.md),
using `--split dev --baseline-semantic` and the initial Phase 4 revision as baseline.
The exclusion catalog contains all 33 dev documents and 26 dev families.
Locally, 640 Java tests and 32 Python evaluator tests passed; all 200
public declarations and 1,364 signatures from initial Phase 4 are preserved.

## Outstanding limitations (not acceptance claims)

The worst misses remain provisional rotated supply-90 and supply-180
(two records and 12 cells each), one scientific-notation lab record/cell,
one complete split record in the unchanged primary record metric (a verified
link exists), and one strict bank cell and nested inspection cell. The new
safe link deliberately does not claim an assembled page-local record.
Field recall is 51/79: unknown vocabulary, ambiguous and provisional
recognition, and more complex layouts remain unresolved. General multi-page
records without explicit shared identifiers, unseen business schemas,
handwriting, other languages and arbitrary damaged scans require new
development evidence and broader independent measurement. Confidence
calibration, rights-cleared independent validation, and frozen acceptance
remain outstanding. Neither overall development recall reaches 95%; no
population-level zero-hallucination or ABBYY-superiority claim is made.

See [the gap-closure report](PHASE4_GAP_CLOSURE.md) for the subsequent five engineering-gap implementation and measured development results.
