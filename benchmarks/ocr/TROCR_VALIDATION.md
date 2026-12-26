# Handwriting-specific TrOCR and reading-order development validation

26 December 2026 — follow-up to [HANDWRITING_COMPLEX_VALIDATION.md](HANDWRITING_COMPLEX_VALIDATION.md).
This is measured development evidence only. No authorized ABBYY FineReader run,
independent human label review or real AU/NZ medical handwriting was available.

## Implementation

- Optional local English HANDWRITTEN provider: PP-OCRv5 mobile text detector,
  geometry-based quarter-turn orientation candidate, nearby baseline fragment
  grouping, perspective line crops, TrOCR model inference, source-box remapping,
  and conservative column/band reading order. Printed/MIXED defaults unchanged.
- Models provisioned explicitly by an operator; only local safetensors are
  loaded, tokenizer/config are local, no hosted inference. Java subprocess
  environment strips application credentials and proxy variables; bounded image,
  detector, generation, CPU/batch and process budgets. No bundled weights.
- Every TrOCR observation is line geometry with unknown confidence; no
  invented word boxes, uncalibrated confidence promotion or handwritten table
  cells. Handwriting inline fields are review-required, cross-line spatial
  associations withheld, and automatic repeated pages are skipped when nonempty.
  Orientation and recognition can be wrong; human review is mandatory.
- Core geometric reading order now uses sustained overlapping columns rather
  than a greedy global vertical cut, separates spanning regions, anchors
  fallback rows, preserves physical table geometry and supports RTL text.
  Candidate evaluation is linear after interval sorting and depth is bounded.

## Reproducible reading-order development regression

The six pre-labelled synthetic geometry scenarios in `ReadingOrderBenchmark.java`
were run against the previous PR #151 core layout and the revised implementation.
No OCR inference or labelled real document is involved.

| Metric | PR #151 prior layout | Revised layout |
| --- | ---: | ---: |
| Exact layout order | 4/6 (66.7%) | 6/6 (100%) |
| Correct ordered token pairs | 25/27 (92.6%) | 27/27 (100%) |

Previously a top-right note was incorrectly read after an unrelated bottom-left
note; spanning header/footer with staggered columns interleaved body lines.
Both are corrected in this benchmark. The test also covers two independent
columns, one-column reading, and a single label/value row. This does not
certify arbitrary real multi-column documents or full-page handwriting.

## Recognition-only diagnostic

Twelve new test-split source pages (different from the earlier 12 full-page
GNHK scans) each supply one publisher-annotated line. Original source revision:
`0189a76ad06a7df77f21b1fb6fb1fd12414b00f3`. Source JPEG and PNG crop hashes are
frozen in `gnhk_line_hashes.json`. Three source JPEGs (rows 8, 9 and 37) lacked
orientation metadata; raw crops visibly disagreed with the upright published
annotation coordinates. They were rotated 270°, 90°, and 90° counterclockwise
respectively before extracting the crop. Invalid initial crops were excluded
from the corrected measurement, not counted as model failures. These are
oracle (annotation-guided) crops; no ground-truth string is supplied to OCR.
Publisher transcriptions may still contain errors or adjacent ink, and training
data overlap is unknown. This sample is neither a full-page benchmark nor a
representative clinical/claims corpus.

| Engine (same 12 corrected oracle line images) | Nonempty outputs | Aggregate CER | Aggregate WER | Exact lines |
| --- | ---: | ---: | ---: | ---: |
| Tesseract 5.5.0 (PSM 7) | 7/12 | 68.77% | 91.80% | 0/12 |
| TrOCR base handwritten (warm CPU, KV cache) | 11/12 | 29.24% | 57.38% | 0/12 |
| ABBYY FineReader | Not run | — | — | — |

Missing outputs count as deletions: Tesseract returned no text for five
crops; the bounded outer development session ended before TrOCR completed the
twelfth line. The completed-only CERs (not equal coverage and not directly
comparable) were 53.92% and 23.38%, respectively. Aggregate CER fell by
39.53 percentage points (~57.5% relative), but not one complete line matched
exactly; this is a narrowly scoped, incomplete diagnostic, **not** proof of
full-page or production parity. TrOCR warm model initialization took 82.9s and
the eleven completed lines took 185.0s cumulatively; Tesseract's seven
successful processes took 51.4s. Timings are not production throughput or a
fair paired speed comparison (different coverage, warm vs isolated execution,
concurrent development workloads).

## Full-page development attempts

On the original frozen 12 GNHK pages, Tesseract PSM 6 returned 12/12
(CER 85.42%, WER 149.08%). The final TrOCR base warm session was stopped by
the outer 240s budget after one nonempty result (gnhk-002, sideways
handwriting, single-page CER 53.62%). Aggregate CER over all twelve with
missing outputs was 97.75%; WER 97.35%. Earlier exploratory small-checkpoint
inference (different model, uncached decode) produced 2/12 within its
session budget, aggregate CER 98.31%. These runs are incomplete; comparing
completed-only subsets would be misleading. There is **no verified whole-page
handwriting improvement**. Do not default to this provider in a production
system without full-page accuracy and latency gates.

## Runtime and integration

Microsoft [TrOCR base handwritten](https://huggingface.co/microsoft/trocr-base-handwritten),
revision `eaacaf452b06415df8f10bb6fad3a4c11e609406`, publisher lists MIT;
local safetensors SHA-256
`25a40cddc7e6120140a3d5b9e3dd3878a92ada7b4f312953ab22edc19c2a5acc`.
Model is approximately 1.3 GB. CPU torch 2.8.0+cpu, transformers 4.57.3,
greedy decoding, KV cache enabled, max 128 new tokens, threads 2, batch limit 2.
Adapter SHA-256
`6d155c669cb43926d5ca608c07502b137c6bfb08755dd72c0832fda95a8c8700`.
For full pages the locally provisioned PP-OCRv5 mobile detection revision
`0d63e78e2b680928f6b1747d76a08db6e645efb7`, weights SHA-256
`afa1820cb16c1fd0dad589d0f8b389139061c1ef6d68019685fd07be997dda5b`,
PaddleOCR 3.8.0, PaddlePaddle 3.3.1, PaddleX 3.8.0, 1536px detection limit.
No model weights, primary scans or transcriptions are committed.

A Java `TrocrOcrEngine` → `OcrPipeline` → `OcrDocumentAnalyzer` real-model
single-line smoke test completed on gnhk-line-064: one token, one layout block,
unknown confidence, review-required, actual transcription not exact (an extra
punctuation mark). This verifies integration, not page or word accuracy.
23 targeted Java layout/reading-order tests passed against freshly compiled
changed classes, and 34 Python benchmark tests passed. Full Maven reactor
completion was not obtained; dependency acquisition and the prior legacy ANZ
statement regression remain release gates. Service/CLI full-build and remote CI
not yet confirmed.

## Remaining release gates

- Resolve detection/reading order for sideways, densely written, crossed-out
  and multicolumn pages and complex handwritten tables; validate on independently
  reviewed held-out real pages. No complete full-page handwriting accuracy claim.
- Evaluate further languages and medical handwriting with authorized,
  privacy-protected AU/NZ source documents; critical fields must be manually
  reviewed and measured for false acceptance. No drug/dose or financial
  correction from uncertain model text.
- Resource profiling: CPU startup and page latency, throughput, memory,
  timeout and cancellation on supported platforms. Use capacity-appropriate
  hosts; no 1 GB VM deployment. Full CI and independent security validation.
- Authorized ABBYY FineReader paired evaluation on exact frozen inputs and
  independent verification as defined in [README](README.md).
