# Universal OCR / ABBYY competitiveness register

Agreed scope: one user-facing intelligent OCR mode, retaining legacy OCRSTREAM
as a table-only compatibility path. All entries remain mandatory scope. A
baseline is not a production-ready implementation. Completion requires code,
tests, representative independent ground truth, measured quality and performance,
documentation and clear limitations; no parity claim until comparative evidence.

| Requirement | Current status / remaining acceptance work |
|---|---|
| Shared OCR pipeline and backward compatibility | Baseline: unified OCR mode, legacy OCRSTREAM shares pipeline, old contracts unchanged. Verify old consumer integration and release migration. |
| Adaptive preprocessing, denoising, security patterns, shadows | Partial: illumination normalization, binarisation, quality diagnostics, deskew, opt-in photographic preparation, bounded automatic low-contrast/weak/small-text alternate recovery (local contrast, impulse-noise/detail enhancement and bicubic upscale). Robust per-region restoration, security background/photograph suppression and non-generative deblur evaluation remain. |
| Automatic orientation and perspective correction | Partial: small-angle deskew, explicit quarter-turn/corners, opt-in bounded OSD probe and prominent bright quadrilateral detection. Opt-in common horizontal curved-page dewarp with inverse mapping and synthetic paired testing added; arbitrary page curl, robust boundary/orientation detection and representative validation remain. |
| Printed neural OCR, handwriting and cursive | Optional local PaddleOCR provider; earlier limited handwriting smoke test is documented in VALIDATION.md. Evaluate multiple unseen scripts, medical handwriting and mixed print/cursive; content-declared provider routing and opt-in weak-page local neural recovery with provisioned weights added. Bounded weak-token and uncovered-ink mixed-content crop proposals added as review candidates. Provisioned-model name validation, bounded optional higher-resolution detection, safe line alignment fallback and cell/gutter-specific recovery added; see HANDWRITING_COMPLEX_VALIDATION.md. Optional local English TrOCR line recognizer, orientation/fragment grouping, original-page geometry, and disjoint oracle-line evaluation now implemented; see TROCR_VALIDATION.md. True automatic handwriting classification, full-page recognition accuracy, calibrated confidence and representative cursive/medical handwriting evaluation remain. |
| Multilingual and mixed-language | Explicit model options, opt-in OSD script routing against installed models, and predominantly RTL line ordering implemented. Linguistic language identification within shared scripts, mixed-script model validation and complex bidi layout evaluation remain. |
| Low confidence retries, contextual correction | Shared bounded crop retry and alternate page segmentation/recovery; raw evidence retained, tightly gated two-pass promotion/correction with review flags; common visual glyph confusions in longer explicit labels, local review example and optional empirical confidence fitting/holdout tool. Domain-aware correction beyond observed evidence, representative calibration data and error analysis remain. |
| Page regions, reading order, document photos | Column-aware geometric ordering and grid proposals with review flags; spanning headers/footers, unrelated note ordering and fixed six-case order regression added (TROCR_VALIDATION.md); label-adjacent checkbox, signature and stamp candidates plus repeated header/footer line candidates and conservative RTL reconstruction added. Colored picture and axis drawing review-region proposals added. Trained segmentation, general visual/decorative/chart recognition, robust seal/signature/checkbox recognition and page-zone validation remain. |
| Complex tables | Ruled and borderless baseline, merged cells and source geometry. Matching-header and typed data-only continuation candidates retain original tables and row sources, never removing a non-header first row; explicit conflicting document fields prevent linkage. Faint local-contrast ruling and safe unassigned line handling with independent ruled-cell retries added. Nested tables, irregular spans, rotated tables, broad cross-page reconciliation and validation remain. |
| False table prevention | Unified mode has no forced table fallback; rejects some form-like two-column borderless grids. Benchmark both form false positives and real-table recall. |
| Universal classification and unknown documents | Lexical baseline, UNKNOWN/MIXED and raw text. Locally trainable TF-IDF class centroids, open-set rejection and review-only classification of unknown/form documents added and tested on synthetic held-out text. Hierarchical/multilingual training, calibrated confidence and unseen real document evaluation remain. |
| Template-independent semantic extraction / NER | Baseline colon-labelled fields, configurable aliases, spatial links, repeated values and source token provenance. Additional multilingual labels, typed table-row relationships, schema checks, conflicts across pages and source-linked unlabelled email/URL/phone/date/currency/IBAN candidates. Locally trainable single-token context extraction added, review-only with exact source evidence. Multi-token associations, broad unlabelled entity discovery and deeper cross-page context remain. |
| Identity documents | TD1/TD2/TD3 checksums, visible identity number/name/date comparisons and optional dedicated crop retry with independent evidence. Validate noisy MRZ, more licences/IDs and representative photos; no inferred values or authenticity claims. |
| Medical receipts and insurance | Baseline label classification and extraction; reconcile observed totals. Claim line records and actual synthetic GP/claim OCR smoke tests added. Additional provider/claim/patient contribution/eligible amount aliases and same-currency allocation validation added. Representative GP receipts, hospital bills, insurer formats, provider/patient roles, tax/currencies and varied countries remain. |
| Medical records, prescriptions, clinical notes and laboratory reports | Typed lab result/unit/reference-range and prescription medication/dose/frequency/route/duration candidates implemented for supported table headers, plus labelled prescription groups. Medical terminology, real handwriting, complex clinical layouts and representative validation remain. No invented clinical facts/diagnoses. |
| Financial statements/invoices/receipts/bills | Baseline invoice fields, straightforward same-currency sum and configurable ledger validator. Exact observed discounts/shipping reconciliation and supported invoice/bank line records added. IBAN checksum and additional identity, tax and contract aliases/chronology implemented. Complex tax jurisdictions, multi-currency, extensive date/identifier/units validation and representative multi-page statements remain. |
| Legal, tax, utility and custom forms | Baseline category/field heuristics; Local label-adjacent signature, checkbox and stamp candidates added; unknown form smoke run. Legal/tax identifiers, party, governing-law and date labels/chronology added. Domain-specific legal/tax clause extraction, robust recognition and comprehensive unknown-form tests remain. |
| Barcodes and QR | Local ZXing multi-format decoding with source landmarks, tested on QR and Code 128. Representative degraded codes and format coverage/accuracy remain. |
| Validation, provenance, human review | Baseline token coordinates/polygons, raw observations, review flags and simple validators. Configurable required/unique keys and cross-page conflict checks added. Additional identifier/chronology checks, optional provider/domain-specific empirical confidence profiles and local browser human-review example with separate decisions added. Representative calibration/profile validation, broader address/identifier checks, conflict reconciliation and production review workflow remain. |
| Privacy and local execution | Local recognition, private temporary adapter directory, bounded stdout/timeout, default single-thread Tesseract subprocess, no-store service responses, generic service errors/logs and separate provisioned neural recovery model configuration. Audit hostile subprocesses, retention, permissions, model provenance, threat model and deployment. |
| Enterprise throughput and resiliency | Baseline bounded pixels/pages/token/retry limits and service concurrency. Document pixel/time admission budgets, cooperative cancellation and page streaming, plus bounded parallel batch processing with completion callbacks and per-document failure isolation; subprocess deadline/stream output bounds. Hard process-tree isolation, memory/CPU profiles, sustained loads/metrics and fault tests remain. |
| Developer interfaces and outputs | Java API, CLI JSON/table formats, source REST endpoint. Semantic Excel/CSV, spreadsheet-safe CSV, searchable PDF exports in Java/CLI, local standalone reviewer, source service PDF/PNG/JPEG, request/schema options and JSON/CSV. Service XLSX/PDF exports implemented and exercised on local live endpoint; server-gated content/neural options and OCR-capable Dockerfile added. Public demo integration and 2.4.0 deployment health are verified; see the follow-up below. Provisioned neural service inference, representative live accuracy, sustained enterprise workload and independent review remain. |
| Regression and benchmarks | Synthetic fixtures and metric tooling, expanded actual OCR smoke tests (see ADVANCED_VALIDATION.md) and paired generated degradation/recovery smoke harness; add independently reviewed representative documents for every domain, OCR CER/WER, region/reading order, table cell/structure/merge, field exact match/precision/recall, MRZ, handwriting, confidence and performance. Pair inputs, engine settings, ground truth and compare against legally available ABBYY outputs. Broader public handwriting development subset and fictional degraded AU/NZ cases added; no direct ABBYY run yet. |
| Additional enterprise gaps | Add newly discovered capabilities with a testable acceptance criterion rather than hiding omissions. Full product parity is not established. |

## Initial real OCR smoke test

Generated a synthetic printed GP receipt in a 1050×750 raster at 150 DPI
with Tesseract CLI and the unified OCR Java CLI. All eight expected fields
were extracted exactly, including a custom reference, with no detected
tables; the observed $50.00 subtotal plus $7.50 tax matched $57.50 total.
This is one easy synthetic scan, not a representative benchmark. It does
not establish recognition quality on degraded scans, clinical handwriting
or passports. No private passport was used or committed.

Reproduce: `python benchmarks/ocr/smoke_unified_document.py -- java -jar path/to/cli.jar`.


## Enterprise release gate update

See ../enterprise/README.md for observed local security/load results and
the restricted-container acceptance workflow. The source now contains the
strict paired release comparison, input/export integrity checks and a unified
CLI benchmark runner. All independent corpus and actual ABBYY comparison
gates remain open. A successful text comparison would not establish semantic,
layout, handwriting or enterprise product parity.

## Intelligent models follow-up

See [INTELLIGENT_MODELS_VALIDATION.md](INTELLIGENT_MODELS_VALIDATION.md) for
measured development evidence and outstanding acceptance gates. Region
routing, persistent TrOCR, optional trained layout/table and multimodal
token-classification adapters are integrated but not independently accuracy
validated. FP32 ONNX is experimental and dynamic INT8 failed the paired
diagnostic. Neural layout matched rather than improved the six synthetic
AU/NZ cases; TATR missed a merged footer in a separate crop diagnostic.
OmniDocBench research-only import and direct baseline were exercised; no
ABBYY export or independently reviewed ANZ corpus was available.

## Learned model follow-up (29 December 2026)

See [LEARNED_MODELS_VALIDATION.md](LEARNED_MODELS_VALIDATION.md) for actual
held-out region/handwriting and real-OCR fictional-form semantic diagnostics,
hierarchical candidates, private review-based training and inference controls.
All seven engineering areas advanced; all seven release-level accuracy,
independent evaluation or workload gates stay open. Model candidates are
opt-in, not production defaults; absent paired ABBYY results remain not-run.


## Live demo follow-up (29 December 2026)

The separate [web API](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/pull/4)
and [React demo](https://github.com/ExtractPDF4J/ExtractPDF4J-WebReact/pull/22)
changes were merged. [API build and extraction tests](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452645098)
and [restricted 700 MiB runtime acceptance](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452307230)
passed for the 2.4.0 source candidate (printed synthetic OCR). The Oracle direct
JVM deployment HTTPS health response returned libraryVersion 2.4.0,
unifiedOcrEnabled true and core revision
0e6d2495b09a8e647174dc2ad7263c3579410fc3. The UI supports document JSON/text,
image uploads in OCR mode, detected tables and explicit empty-page messages.
This closes integration and deployment-health checks only. Independent accuracy,
actual ABBYY exports, provisioned production neural inference, target-host
endurance and independent security review remain open. Maven Central publication
of 2.4.0 is pending. See the [live demo guide](../../docs/live-demo.md).

## Distorted, fictional GP receipt follow-up (29 December 2026)

The reported shadowed phone-scan failure is addressed by robust edge-supported
quadrilateral refinement, upright semantic geometry with original-page token
provenance, explicit label/value row pairing, and bounded description/amount
table reconstruction. The library's photographic correction remains opt-in
(`IntelligentOcrParser.adaptivePreparation(true, false)`); the separate
bounded web API enables it for OCR uploads. Weak or inconsistent edges are
rejected rather than forcing a crop. Source boxes/polygons remain in the
original page coordinate frame; inferred form associations and borderless
receipt records remain eligible for review.

The exact fictional receipt is a test-only regression fixture in the web API
repository: seven labels and values, two correctly paired line items, receipt
classification and observed NZD 57.50 paid / NZD 0.00 balance. This is a
specific synthetic acceptance case, not representative evidence of general
photographic, medical, multilingual or ABBYY-level accuracy. Broader real
photos, obscured edges, multiple documents in a photograph and independent
head-to-head evaluation remain open.

## Phase 7 paired comparison engineering

See [Phase 7 comparative benchmark protocol](document_intelligence/PHASE7_COMPARATIVE_BENCHMARK.md).
It supplements existing text/layout and locked acceptance tools with exact
grounded whole-record/cell metrics, matched-document intervals and a
digest-bound native export ledger. Real ABBYY output, independently curated
validation, frozen acceptance, and independent review remain outstanding.
