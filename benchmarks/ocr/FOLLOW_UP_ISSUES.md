# OCR follow-up issue drafts

These four drafts refer to [PR #163](https://github.com/ExtractPDF4J/ExtractPDF4J/pull/163) and the [validation report](RESOURCE_AWARE_OCR.md). They have not been filed.

## 1. Improve English handwriting recognition on independently reviewed holdouts

**Evidence.** Greedy TrOCR made 43 edits in 139 characters (30.94% CER). Three beams made 48 (34.53%). Both recognized 11 of 26 words exactly. The earlier 25.43% figure covers 40 lines and is not a comparable word baseline.

**Blocker.** Beam search regressed. The small development sample is insufficient for selecting a replacement.

**Acceptance.** Freeze a separate licensed, non-personal corpus split by source family before tuning. Report CER, exact matches, abstentions, latency and peak RSS by image quality. Count omitted text as deletions. Demonstrate repeatable improvement without a printed regression and preserve original evidence.

## 2. Validate experimental PaddleOCR and multi-engine consensus

**Evidence.** On the same 26 handwriting crops Tesseract PSM 7 made 117 edits (84.17% CER), TrOCR made 43 (30.94%) and only one nonblank result agreed. This is a diagnostic for a printed engine. No three-engine score exists.

**Blocker.** PaddleOCR, its runtime and local detector and recognizer weights were unavailable. Injected-provider tests establish control flow only.

**Acceptance.** Pin licensed weights and dependencies with hashes. Run each provider and consensus on identical eligible printed, handwritten and mixed regions. Publish coverage, disagreement counts, false accepts, crop latency, memory and failure behavior. Keep both features off by default unless measured quality warrants the cost.

## 3. Investigate lower-memory TrOCR inference without accuracy loss

**Evidence.** Dynamic INT8 reduced serialized state from 1,335,873,279 to 1,079,359,835 bytes. Peak RSS rose from 1,843,908 to 1,945,600 KiB and inference from 77.36 to 89.43 seconds. CER rose from 30.94% to 307.91%.

**Blocker.** The candidate failed accuracy, memory and latency requirements. Even the baseline exceeded the intended one-GiB host budget.

**Acceptance.** Keep experiments offline. Compare isolated cold and warm processes with fixed licensed weights and identical inputs. Measure actual deployment package size, full process-tree memory, load time, inference and accuracy. Require lower memory, no accuracy loss, bounded failure handling and documented licence terms before runtime integration.

## 4. Fit and independently verify field confidence estimates

**Evidence.** Synthetic domain checks matched 39/39 fields across six cases. This measures extraction correctness only. No independently evaluated calibration error or reliability curve is available.

**Blocker.** No reviewed field-correctness corpus with independent fit and evaluation partitions exists here. Raw provider scores have different meanings.

**Acceptance.** Split by source family and engine version. Report sample counts, reliability diagrams, expected calibration error, Brier score, coverage and false accepts by field. Abstain for sparse or unmatched bins. Test that corrected values cannot inherit a raw score and that missing profiles preserve review flags.
