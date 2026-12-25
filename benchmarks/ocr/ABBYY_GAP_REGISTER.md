# Universal OCR / ABBYY competitiveness register

Agreed scope: one user-facing intelligent OCR mode, retaining legacy OCRSTREAM
as a table-only compatibility path. All entries remain mandatory scope. A
baseline is not a production-ready implementation. Completion requires code,
tests, representative independent ground truth, measured quality and performance,
documentation and clear limitations; no parity claim until comparative evidence.

| Requirement | Current status / remaining acceptance work |
|---|---|
| Shared OCR pipeline and backward compatibility | Baseline: unified OCR mode, legacy OCRSTREAM shares pipeline, old contracts unchanged. Verify old consumer integration and release migration. |
| Adaptive preprocessing, denoising, security patterns, shadows | Partial: illumination normalization, binarisation, quality diagnostics, deskew. Add automatic per-region selection, denoise, security background/photograph suppression, deblur and low-resolution restoration. |
| Automatic orientation and perspective correction | Partial: small-angle deskew and explicit quarter-turn/corners. Add automatic orientation, quadrilateral detection, curved-page dewarping, quality gating and validation. |
| Printed neural OCR, handwriting and cursive | Optional local PaddleOCR provider; earlier limited handwriting smoke test is documented in VALIDATION.md. Evaluate multiple unseen scripts, medical handwriting and mixed print/cursive; add automatic provider routing, eager availability checks, calibrated confidence and region-specific recognition. |
| Multilingual and mixed-language | Provider language option available; test installed models across mixed scripts and right-to-left reading order. Automatic language/script routing outstanding. |
| Low confidence retries, contextual correction | Shared bounded crop retry and evidence; disagreements retain raw value. Improve confidence calibration, alternative segmentation, domain-aware correction, review UX and safe candidate selection. |
| Page regions, reading order, document photos | Geometric XY-cut and grid proposals with review flags; add trained segmentation, pictures, decorations, charts, signatures, stamps, seals, checkboxes, headers/footers and page zones. |
| Complex tables | Ruled and borderless baseline, merged cells and source geometry. Validate nested tables, irregular spans, multi-page continuations, repeated headers, rotated tables and cross-page table reconciliation. |
| False table prevention | Unified mode has no forced table fallback; rejects some form-like two-column borderless grids. Benchmark both form false positives and real-table recall. |
| Universal classification and unknown documents | Lexical baseline, UNKNOWN/MIXED and raw text. Add trained hierarchical and multilingual document classification, open-set confidence and unseen document evaluation. |
| Template-independent semantic extraction / NER | Baseline colon-labelled fields, configurable aliases, spatial links, repeated values and source token provenance. Add multilingual learned key-value associations, semantic relationships, unlabelled entity discovery and cross-page context. |
| Identity documents | Baseline passport fields, TD3 MRZ checksum and visual-number comparison. Add dedicated MRZ detection/crop retries, TD1/TD2 and noisy MRZ, cross-field dates/name comparison, other licences/IDs, no inferred values. |
| Medical receipts and insurance | Baseline label classification and extraction; reconcile observed totals. Validate GP receipts, hospital bills, insurance claims, provider/patient roles, claim line items, tax/currencies and varied countries. |
| Medical records, prescriptions, clinical notes and laboratory reports | Baseline lexical signals/raw transcription only; add tested medical terminology, medication/dose/frequency linkage, handwritten scripts, lab result/unit/reference-range associations. No invented clinical facts/diagnoses. |
| Financial statements/invoices/receipts/bills | Baseline invoice fields, straightforward same-currency sum and configurable ledger validator. Add date/amount/identifier/units validation, multi-currency, tax jurisdictions, complex discounts, line items and multi-page statements. |
| Legal, tax, utility and custom forms | Baseline category/field heuristics; add domain-specific extraction, contextual clauses, signatures, checkbox and stamp recognition, comprehensive unknown-form tests. |
| Barcodes and QR | Outstanding: local detection, decoding, bounds, evidence and validation. |
| Validation, provenance, human review | Baseline token coordinates/polygons, raw observations, review flags and simple validators. Add calibrated confidence, date/address/identifier checks, cross-page consistency, conflict reconciliation, configurable schemas and review UI. |
| Privacy and local execution | Built-in local recognition, temporary file cleanup, no-store service response. Audit subprocess/resource safety, retention, logging, permissions, secure model provenance, threat model and deployment. |
| Enterprise throughput and resiliency | Baseline bounded pixels/pages/token/retry limits and service concurrency. Add robust resource/time budgets, cancellation, memory/CPU profiles, batch/parallel processing, streaming, crash isolation, faults, metrics and deployment load tests. |
| Developer interfaces and outputs | Java API, CLI JSON/table formats, source REST endpoint. Complete semantic Excel/CSV exports, searchable text/PDF, service/API parity, separate web demo UX, Docker/dependency delivery, API docs and examples. |
| Regression and benchmarks | Synthetic fixtures and metric tooling, limited smoke tests; add independently reviewed representative documents for every domain, OCR CER/WER, region/reading order, table cell/structure/merge, field exact match/precision/recall, MRZ, handwriting, confidence and performance. Pair inputs, engine settings, ground truth and compare against legally available ABBYY outputs. No direct ABBYY run yet. |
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
