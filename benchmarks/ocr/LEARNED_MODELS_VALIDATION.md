# Learned models, review training and hierarchy: development evidence

29 December 2026. First-party development testing only. None of these results
establish release-level accuracy, independent security assurance or ABBYY parity.
No ABBYY executable/export was available.

## Native region routing

A bounded class-balanced, regularized softmax classifier learns 40 image features
and produces an explicit class/score/margin; low-score/margin predictions abstain.
It supplements the existing routing policy without automatically replacing it.
The optional five-class model can be used with the single OCR API.

GNHK source revision `0189a76ad06a7df77f21b1fb6fb1fd12414b00f3`;
publisher train and test source pages disjoint. 317 crops from 49 source pages
(208 fit, 109 held out); plus 960 original artificial crops (600 fit, 360 held
out). Fixed thresholds .65/.15. On held-out crops:

| Subset | Correct / all | Accepted | Accepted precision |
| --- | ---: | ---: | ---: |
| GNHK | 104/109 (95.41%) | 108 | 104/108 (96.30%) |
| Artificial | 360/360 | 360 | 360/360 |
| Combined | 464/469 (98.93%) | 468 | 464/468 |

Real handwriting: 100/103 correct; printed: 4/6 correct. This distribution is
heavily imbalanced; one abstention and four errors. Oracle annotation crops, no
independent visual orientation/label review and no claim that a classifier's
correct type necessarily yields best OCR. Real table/degraded/mixed performance
and cross-engine winner-label optimization remain open.

## Real neural handwriting adaptation

Pinned MIT Microsoft TrOCR base handwritten model revision
`eaacaf452b06415df8f10bb6fad3a4c11e609406`, model safetensors SHA-256
`25a40cddc7e6120140a3d5b9e3dd3878a92ada7b4f312953ab22edc19c2a5acc`.
CPU Torch 2.8 / Transformers 4.57.3; 24 publisher training crops, one epoch,
12 steps, batch 2; only last decoder layer updated (encoder frozen).
12 preselected test crops from disjoint source pages, 205 reference characters.

| Arm | Edits | CER | Recognition time (warm test, CPU) |
| --- | ---: | ---: | ---: |
| Base | 73 | 35.61% | 27.60 s |
| Adapted | 70 | 34.15% | 25.55 s |

This is a 1.46 percentage-point change, not proof of a generalizable gain.
One sample worsened; one still produced 42 edits over 9 reference characters.
No representative clinical cursive, names, or numeric-field accuracy claim.
Model weights remain private and unpromoted; the reproducible trainer is provided.
Beam count is optional (1–4); beam scoring now uses beam indices. No new
validated beam/quantization speed or accuracy claim.

## Native multimodal semantics

Native token classifier combines observed text and neighbours, 2D geometry,
and local visual ink/contrast/color/edges. No noncommercial pretrained model
is required. It emits only source-addressed review suggestions; raw OCR is
never rewritten. Original synthetic forms: 300 fit and 100 distinct holdout
documents (2,400 oracle tokens; 2,399 correct, one abstention). Real pipeline
validation is more meaningful: Tesseract observations, six gold fields per
page, fictional documents. A second model additionally trained on 60 other
OCR-rendered pages, 979/1,175 observed tokens exactly matched source text and
geometry; 8,937 total fit samples after repeat weighting.

| Actual Java OCR arm | Diagnostic 12 pages (72 fields) | Fresh 12 pages (72 fields) | Fresh false field suggestions |
| --- | ---: | ---: | ---: |
| Existing semantics | 6/72 | 10/72 | Not measured |
| Oracle-trained candidate | 34/72 | 37/72 | 4 |
| Observed-OCR-trained candidate | 48/72 | 48/72 | 14 |

The observed variant is 66.67% exact-field recall on these fictional cases,
but increases erroneous suggestions (16 vs 7 on the diagnostic split).
No automatic promotion; no production precision or clinical correctness
claim. No LayoutLMv3 weights used by this native path. The native model is a
compact feature-based classifier, not a deep transformer.

## Hierarchy and continuous improvement

Optional hierarchical layout preserves nested ruled-table candidates separately
from canonical parent grids with original token indexes. Graph exports unique
footnote reference candidates, table/figure-caption proximity and existing
table-continuation links; every link is review-only, not inferred chart data.
A focused test exercises a rendered nested 2x2 grid inside an injected parent,
and explicit marker/caption candidates; arbitrary hierarchy and charts remain
unverified. Reading order and neural layout/table adapters from the preceding
PR changes remain available.

Review UI exports exact source OCR hash and decisions. The importer requires
explicit rights, reviewer, engine/version/domain and source-family-disjoint
fit/holdout; rejects hash or token mismatch. Correction targets stay separate
from observed text; only explicitly accepted matching source spans and explicit
reviewed negatives become labels. Calibration uses the existing separate held-out
gate. Optional `--emit-semantic-inputs` requires hash-bound, operator-verified
aligned original-page rasters, and generates a private training manifest for
`ReviewedSemanticTrainer`. Candidate training is manual, offline and never
promotes a model. No actual human-reviewed production corpus or accuracy claim.

## Expanded external full-page diagnostic

39 original English OmniDocBench pages, source revision
`aa1ee96d106dbe53d0ae59474d75c6e6d9b53fec`; deterministic selection by
source type/table presence, publisher reference annotations, hashes checked
and no redistribution. Research-only, not the official leaderboard metrics.
39/39 ran on both arms (Tesseract 5.5.0 PSM 3, one thread; actual Java
geometric parser with same engine, page recovery and artifacts disabled).

| Metric | Direct Tesseract | ExtractPDF4J geometric |
| --- | ---: | ---: |
| Aggregate whitespace-normalized CER | 26.41% | 45.40% |
| WER | 39.93% | 64.02% |
| Exact pages | 1/39 | 1/39 |
| Aggregate runtime | 73.09 s | 180.83 s |
| Table recall | Not extracted | 37.04% |
| Table precision | Not extracted | 13.89% |
| Cell text recall | Not extracted | 7.75% |
| Reading order pair accuracy | Not extracted | 26.95% |
| Exact tables | Not extracted | 0% |

This is a **failed accuracy gate**, not a competitiveness claim. Geometric
layout overdetected 38,266 cells against 2,982 publisher cells, and worsened
page text order. Raw Tesseract does not extract structured tables and is
not a fair structural comparator. These numbers include document reading
order and whitespace normalization, not isolated recognition accuracy.
There is no manually re-adjudicated ground truth, no paired ABBYY run and
no new neural-layout arm on these pages. Prioritize false-table suppression
and source-text preservation before promoting these geometric/neural changes.

## Production inference and acceptance

Persistent TrOCR uses bounded workers, queue admission, aggregate pixel budget,
end-to-end deadlines, idle worker reaping and operational metrics. A fake
protocol exercised 120 concurrent-submission requests, completion, admission
limits and idle restart. This does not establish neural memory/latency or
long-duration load under deployment hardware. Existing ONNX trial results
remain experimental (INT8 failed earlier paired check).

Local tests: 12 focused Java tests (new and prior model integration; compiled
with ECJ 17), 40 Python tests, including the aligned-raster manifest fixture.
Full Maven reactor/enterprise workflow required on the pushed commit.
Next gates: rights-cleared, independently adjudicated AU/NZ GP receipts,
insurance claims, financial statements, medical and enterprise cases; hundreds
to thousands of writer/template-disjoint documents; full page character/word
error, field precision/recall, reading-order, table structure and confidence
calibration; licensed paired ABBYY output; sustained real-model CPU/RSS/latency
and security review. See gap register. No green claim for overall accuracy.

## Reproduce

Run `prepare_gnhk_regions.py` into a new local directory, then
`prepare_gnhk_recognition.py`; compile `LearnedModelBenchmark.java`,
`TrainNativeSemanticObserved.java`, and `NativeSemanticOcrBenchmark.java`
against the core module and run on the locally prepared input. See each
entry point for arguments. `train_trocr_domain.py` uses local model files
and a recognition manifest; `--train-count 24 --test-count 12 --batch 2
--threads 2 --save-candidate` reproduces the diagnostic configuration.
The candidate files in `models/ocr/` are optional native TSV weights only.
