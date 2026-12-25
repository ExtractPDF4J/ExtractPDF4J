# Universal OCR / ABBYY competitiveness register

Agreed scope: one user-facing intelligent OCR mode, retaining legacy OCRSTREAM
as a table-only compatibility path. All entries remain mandatory scope. A
baseline is not a production-ready implementation. Completion requires code,
tests, representative independent ground truth, measured quality and performance,
documentation and clear limitations; no parity claim until comparative evidence.

| Requirement | Current status / remaining acceptance work |
|---|---|
| Shared OCR pipeline and backward compatibility | Baseline: unified OCR mode, legacy OCRSTREAM shares pipeline, old contracts unchanged. Verify old consumer integration and release migration. |
| Adaptive preprocessing, denoising, security patterns, shadows | Partial: illumination normalization, binarisation, quality diagnostics, deskew, opt-in photographic preparation. Add automatic per-region selection, denoise, security background/photograph suppression, deblur and low-resolution restoration. |
| Automatic orientation and perspective correction | Partial: small-angle deskew, explicit quarter-turn/corners, opt-in bounded OSD probe and prominent bright quadrilateral detection. Add curved-page dewarping, robust boundary/orientation detection, quality gating and representative validation. |
| Printed neural OCR, handwriting and cursive | Optional local PaddleOCR provider; earlier limited handwriting smoke test is documented in VALIDATION.md. Evaluate multiple unseen scripts, medical handwriting and mixed print/cursive; content-declared provider routing added; automatic handwriting discovery, eager availability checks, calibrated confidence and region-specific recognition remain. |
| Multilingual and mixed-language | Provider language option available; test installed models across mixed scripts and right-to-left reading order. Automatic language/script routing outstanding. |
| Low confidence retries, contextual correction | Shared bounded crop retry and evidence; disagreements retain raw value. Improve confidence calibration, alternative segmentation, domain-aware correction, review UX and safe candidate selection. |
| Page regions, reading order, document photos | Geometric XY-cut and grid proposals with review flags; label-adjacent checkbox, signature and stamp candidates added. Trained segmentation, pictures, decorations, charts, robust seal/signature/checkbox recognition, headers/footers and page zones remain. |
| Complex tables | Ruled and borderless baseline, merged cells and source geometry. Matching-header continuation candidates retain original tables and row sources across pages. Validate nested tables, irregular spans, repeated headers, rotated tables and cross-page reconciliation. |
| False table prevention | Unified mode has no forced table fallback; rejects some form-like two-column borderless grids. Benchmark both form false positives and real-table recall. |
| Universal classification and unknown documents | Lexical baseline, UNKNOWN/MIXED and raw text. Add trained hierarchical and multilingual document classification, open-set confidence and unseen document evaluation. |
| Template-independent semantic extraction / NER | Baseline colon-labelled fields, configurable aliases, spatial links, repeated values and source token provenance. Additional multilingual labels, typed table-row relationships, schema checks and conflicts across pages. Learned key-value associations, broad unlabelled entity discovery and deeper cross-page context remain. |
| Identity documents | TD1/TD2/TD3 checksums, visible identity number/name/date comparisons and optional dedicated crop retry with independent evidence. Validate noisy MRZ, more licences/IDs and representative photos; no inferred values or authenticity claims. |
| Medical receipts and insurance | Baseline label classification and extraction; reconcile observed totals. Claim line records and actual synthetic GP/claim OCR smoke tests added. Representative GP receipts, hospital bills, insurer formats, provider/patient roles, tax/currencies and varied countries remain. |
| Medical records, prescriptions, clinical notes and laboratory reports | Typed lab result/unit/reference-range and prescription medication/dose/frequency/route/duration candidates implemented for supported table headers, plus labelled prescription groups. Medical terminology, real handwriting, complex clinical layouts and representative validation remain. No invented clinical facts/diagnoses. |
| Financial statements/invoices/receipts/bills | Baseline invoice fields, straightforward same-currency sum and configurable ledger validator. Exact observed discounts/shipping reconciliation and supported invoice/bank line records added. Complex tax jurisdictions, multi-currency, extensive date/identifier/units validation and representative multi-page statements remain. |
| Legal, tax, utility and custom forms | Baseline category/field heuristics; Local label-adjacent signature, checkbox and stamp candidates added; unknown form smoke run. Domain-specific legal/tax clauses, robust recognition and comprehensive unknown-form tests remain. |
| Barcodes and QR | Local ZXing multi-format decoding with source landmarks, tested on QR and Code 128. Representative degraded codes and format coverage/accuracy remain. |
| Validation, provenance, human review | Baseline token coordinates/polygons, raw observations, review flags and simple validators. Configurable required/unique keys and cross-page conflict checks added. Calibrated confidence, broader date/address/identifier checks, conflict reconciliation and review UI remain. |
| Privacy and local execution | Built-in local recognition, temporary file cleanup, no-store service response. Audit subprocess/resource safety, retention, logging, permissions, secure model provenance, threat model and deployment. |
| Enterprise throughput and resiliency | Baseline bounded pixels/pages/token/retry limits and service concurrency. Document pixel/time admission budgets, cooperative cancellation and page streaming added. Hard timeouts/crash isolation, memory/CPU profiles, batch/parallel processing, faults, metrics and load tests remain. |
| Developer interfaces and outputs | Java API, CLI JSON/table formats, source REST endpoint. Semantic Excel/CSV and searchable PDF exports added to Java/CLI. Service/API option parity, separate web demo UX, Docker/dependency delivery, and end-to-end deployment validation remain. |
| Regression and benchmarks | Synthetic fixtures and metric tooling, expanded actual OCR smoke tests (see ADVANCED_VALIDATION.md); add independently reviewed representative documents for every domain, OCR CER/WER, region/reading order, table cell/structure/merge, field exact match/precision/recall, MRZ, handwriting, confidence and performance. Pair inputs, engine settings, ground truth and compare against legally available ABBYY outputs. No direct ABBYY run yet. |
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
