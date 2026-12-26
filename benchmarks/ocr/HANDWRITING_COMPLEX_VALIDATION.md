# Handwriting and complex document validation — 26 December 2026

**Development evidence, not release certification.** This work improves the OCR
implementation and deliberately expands its failure-sensitive evaluation. Neither
the handwriting accuracy target nor competitive parity with ABBYY is established.
All metrics below were measured locally on Linux x86-64, CPU, English. No ABBYY
product was run, no customer/medical records were used, and no independent reviewer
signed off on the labels. CER/WER are edit distances divided by reference length;
they can exceed 100% (e.g. insertions). Lower is better. A missing output is a
coverage failure and is not silently excluded.

## Printed complex layout: AU/NZ development fixtures

Generate six synthetic pages with `generate_anz_complex_cases.py`: Australian
itemised GP receipt, NZ GP receipt, Australian insurance claim, NZ lab report,
Australian tax invoice, NZ bank statement. Five contain tables, with 65 labelled
cells, faint lines, shaded/blurred regions, blank cells, and merged spans. Their
answers are generator-produced, not independently reviewed. All six went through
the unified Java OCR CLI with local Tesseract, manifest DPI and adaptive processing.

The first measurement is the intermediate implementation **before** adaptive
ruling recovery, not an untouched main-branch baseline. The same inputs, settings
and reference answers were used for the second measurement.

| Metric | Before adaptive ruling | After adaptive ruling |
| --- | ---: | ---: |
| Page coverage | 6/6 | 6/6 |
| Character error rate | 10.32% | 0.57% |
| Word error rate | 17.82% | 5.45% |
| Whole document exact text | 1/6 | 3/6 |
| Exact annotated fields | 26/26 | 26/26 |
| Table precision | 100% | 100% |
| Table recall | 60% (3/5) | 100% (5/5) |
| Cell text recall | 49.23% (32/65) | 89.23% (58/65) |
| Cell span recall | 60% | 100% |
| Exact table accuracy | 0% (0/5) | 40% (2/5) |
| Mean matched-cell box IoU | 0.9911 | 0.9911 |

The remaining seven cell text errors and three inexact tables preclude claiming
complete table reconstruction. This is a development/tuning set, not held-out
proof. The final semantic patch additionally verified the actual lab and claim
CLI output classified as LAB_REPORT and INSURANCE_CLAIM respectively; those two
reruns were after the measurement above. Domain-specific abbreviated headings
are interpreted only with supporting document evidence, not guessed globally.

## Handwriting: public real-world inputs

The [GNHK dataset](https://github.com/GoodNotes/GNHK-dataset) (Alex W. C. Lee,
Jonathan Chung, Marco Lee; ICDAR 2021) is distributed under CC BY 4.0.
The [page-level mirror](https://huggingface.co/datasets/radhakrishnadeshpande/gnhk-pagelevel)
is pinned to revision `0189a76ad06a7df77f21b1fb6fb1fd12414b00f3`. The preparation
script freezes twelve test-split handwritten pages without illegible/special
labels and checks the exact source image SHA-256s. Publisher transcriptions are
not independently reviewed here; overlap with pretrained model training data
is unknown. Source images and transcriptions are fetched locally, not committed.

| Engine (whole-page; identical 12 source images) | Outputs | CER | WER |
| --- | ---: | ---: | ---: |
| Tesseract 5.5.0, PSM 6, printed baseline | 12/12 | 85.42% | 149.08% |
| PaddleOCR 3.8.0, PP-OCRv5 mobile detector & English mobile recognizer, 960px | 11/12 | 142.92% | 188.80% |
| ABBYY FineReader | Not run | — | — |

Paddle output timed out on gnhk-029; the aggregate report includes missing
reference text as errors. Some pages improved substantially; others had severe
insertion and recognition errors. This test **does not show aggregate
handwriting improvement**. It exposes the need for a stronger handwriting
recognizer and reliable reading order; a provider being operational is not
equivalent to accuracy. A separate end-to-end Java CLI smoke check on gnhk-003
with 1536px mobile detection returned CER 4.76%, WER 27.27%, 11 tokens marked
for review, with finite in-page boxes. This is a single-page observation with
different preprocessing and ordering, not a paired benchmark. A direct
same-image gnhk-002 test at 960 vs 1536px gave CER 84.78% vs 81.16%, both WER
100%. Larger server detection at 1536px was killed (exit 137) in this CPU
environment; a higher resolution therefore remains opt-in, not a default
accuracy claim.

Reproduction: see the commands in [README](README.md). Neural runtime:
PaddlePaddle 3.3.1, PaddleOCR 3.8.0, PaddleX 3.8.0, 1 CPU thread, MKLDNN
disabled, no external preprocessing. Pinned model weight SHA-256:
- PP-OCRv5_mobile_det, revision `0d63e78e2b680928f6b1747d76a08db6e645efb7`:
  `afa1820cb16c1fd0dad589d0f8b389139061c1ef6d68019685fd07be997dda5b`.
- en_PP-OCRv5_mobile_rec, revision `267c36e24c331595590fe7bd72bde2436fd286f2`:
  `3ec8a97ed6cefe8568d3e2ee90bb193299b566a7661aa4fd52d224b96b59f66b`.

## Implementation and tests

- Adaptive, bounded local-contrast ruling detection in the layout engine,
  with measured synthetic improvements above. Existing geometric guards
  remain in force. Preserve ambiguous line text in evidence; never distribute
  line text into arbitrary cells or invent missing cells.
- Bounded, cell-aware region re-observation, split wide gutters and clamp crops
  to cells. Distinct cell observations may be recovered; doubtful source
  observations are retained for review.
- Paddle model configuration is applied consistently to explicit selection;
  provisioned inference config identifies the model family correctly so
  installed newer packages do not silently request an incompatible default.
  Partial word alignment must not discard punctuation or digits. Support
  bounded opt-in higher resolution and optional local orientation model;
  orientation model quality is **not** verified.
- Added GNHK preparation/hash checking, named model/settings benchmark arms,
  manifest content routing, synthetic ANZ generator, and CI synthetic gate.
- Local automated checks: 24 Python tests passed; 20 focused layout/recovery
  tests passed, 91 OCR-package tests passed before the final semantic change,
  then 19 focused advanced-document semantic tests passed against the final
  semantic change. Counts overlap and must not be summed.
- Full Maven reactor is **not certified passing**: an earlier run failed
  `OcrTest.testOcrHeuristicallyOnAnzStatement` (no words extracted); reactor
  completion and the final revision's full CI run remain pending. The CLI
  was compiled and exercised locally for the measurements above.

## Acceptance gates still open

| Work | Required evidence / gate |
| --- | --- |
| Handwriting | Real, rights-cleared held-out handwritten/mixed scans with independent labels; diverse cursive, print, low contrast, photo angles and medical handwriting; compare a suitable specialized recognizer to baselines. Improve CER/WER on paired inputs, report failures and per-stratum uncertainty; no unreviewed automatic acceptance of prescriptions, names, medication or values. |
| Complex layout | Held-out receipts/claims/labs/statements, multi-page/nested tables, mixed orientation, stamps and handwriting; measure table detection, exact cell text/spans, reading order and field correctness. Include explicit no-invented-cell evidence and review coverage; resolve remaining synthetic errors. |
| Medical/insurance/financial | Rights-cleared realistic AU/NZ GP, Medicare/item codes, GST, NZ receipt and claim fields, clinical units/ranges, debit/credit sign and totals; independently verify critical fields and false acceptances, not only successful extractions. |
| Enterprise | Full suite and supported-platform CI; sustained load/resource limits, timeout and isolation checks, privacy and independent security review. |
| ABBYY | Authorized FineReader evaluation on exact hashed inputs; actual product/version, equivalent settings, raw exports, structure and fields; independent annotations and paired confidence intervals as described in README. |

These are release gates, not claims of completion. No independent evaluator,
licensed ABBYY results, or production clinical/claims validation is yet available.
