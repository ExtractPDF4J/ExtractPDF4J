# Paired OCR benchmark (unreleased)

This harness does **not** claim parity with, or superiority over, ABBYY. No ABBYY
engine or licence is bundled. Current checked-in scans are small synthetic printed
smoke fixtures, not a representative benchmark and not handwriting. Their generated
answers are deliberately **unreviewed**, not labelled as manually verified.

See [real-model integration validation](VALIDATION.md) for the limited handwriting
smoke check, CPU failures found, fixes and reproduction steps.

## Prepare independent ground truth

1. Inspect each scan visually, without looking at either engine's output. Correct
   the manifest's `text` and optional `rows`/field IDs against the image.
2. Have an independent reviewer check the labels. Record a reviewer identifier and
   set `verification.status` to `human-verified` only after this review.
3. Freeze image SHA-256 hashes and split train/tuning/evaluation by source/template.
   Include held-out blur, skew, low contrast, phone photos, handwriting and mixed
   content. Keep private customer statements outside Git; use documents only with
   permission. Handwriting needs real, consented or appropriately licensed samples.
4. Record each engine's actual product/version, settings, language, hardware and
   model. Use the exact same hashed image input and comparable modes. Do not compare
   field crops supplied to one engine against whole-page detection by another.

The evaluation command refuses unreviewed labels. `--allow-unverified` is for
harness development only and keeps `eligible_for_accuracy_claims` false.

## Run engines and import ABBYY output

```sh
OMP_THREAD_LIMIT=1 python3 benchmarks/ocr/run_tesseract.py benchmarks/ocr/manifest.json \
  --output /tmp/tesseract-results.json
```

For an installed local PaddleOCR environment, use `run_paddleocr.py` with the same
manifest and `--output /tmp/paddleocr-results.json` (optionally `--python`). This
records the installed package version and PP-OCRv5 model family. Keep exact model
weight hashes/settings with the experiment. Each case starts a fresh adapter process;
timing includes model initialization. No Paddle model is installed by this harness.

Run an **authorised ABBYY FineReader Engine evaluation or FineReader PDF trial**
on the exact manifest PNG files. Export each as UTF-8 text named `CASE_ID.txt`.
No account, registration, licence bypass or document upload is performed here.
Record the actual product/version; SDK and desktop exports are separate comparisons.

```sh
python3 benchmarks/ocr/import_abbyy_text.py benchmarks/ocr/manifest.json /private/abbyy-exports \
  --product-version 'ACTUAL PRODUCT AND VERSION' --output /tmp/abbyy-results.json
python3 benchmarks/ocr/benchmark.py benchmarks/ocr/manifest.json \
  --engine tesseract=/tmp/tesseract-results.json --engine abbyy=/tmp/abbyy-results.json \
  --output /tmp/comparison.json
```

An absent engine is reported as `not-run`, never given a made-up score. Plain-text
exports support CER/WER/document comparison; they do not provide field geometry,
confidence, speed or table structure. Add those actual measurements separately.
The text importer records hash association supplied by the operator; it cannot
prove which scan was opened in a desktop application. Keep original exports for audit.

## Result JSON contract

```json
{
  "engine": "provider-id",
  "version": "actual-version",
  "documents": {
    "case-id": {
      "input_sha256": "manifest-image-hash",
      "mode": "full-page",
      "text": "raw recognised text",
      "runtime_seconds": 1.2,
      "fields": {"amount-1": {"text": "12.50", "accepted": false}}
    }
  }
}
```

Optional manifest `rows` are objects of field IDs and exact string answers.
A missing document or field counts against coverage and correctness; no failed
cases are silently dropped. Report review/acceptance coverage beside accepted-field
accuracy. Confidence values are engine-specific scores, not correctness probabilities.
Reports separate printed, handwritten and mixed content when labelled in the manifest.
Missing timing is unknown, never zero-cost inference.
CER/WER normalize whitespace only; digits, signs, case and punctuation are preserved.
A paired comparison is complete only with at least two measured engines and full
case coverage. Report uncertainty intervals on a sufficiently large held-out set;
three synthetic scans cannot establish 99.9% accuracy.

## Local smoke run (not publishable accuracy evidence)

Add `--allow-unverified` to both commands above for the bundled smoke fixtures.
Use only the Tesseract result if no ABBYY exports exist. The report then says ABBYY
was not run and is ineligible for accuracy claims. No baseline report containing
private documents should be committed.

Regenerate fixtures only intentionally with Pillow installed:
`python3 benchmarks/ocr/generate_cases.py`. The PNGs are the frozen benchmark inputs;
the accompanying image-only PDFs are convenient for manual inspection. Never change
hashes or answers to make an engine pass. To test the harness:
`python3 -m unittest discover -s benchmarks/ocr -v`.


## Release comparison (independent inputs and actual ABBYY output)

```sh
python benchmarks/ocr/run_unified.py heldout/manifest.json --version <commit> --output extractpdf4j.json --command java -jar path/to/cli.jar
python benchmarks/ocr/import_abbyy_verified.py heldout/manifest.json abbyy-run.json exports --output abbyy.json
python benchmarks/ocr/release_compare.py heldout/manifest.json --extractpdf4j extractpdf4j.json --abbyy abbyy.json --output comparison.json
```

Use a frozen, rights-cleared manifest with independent human-verification,
a holdout split, domain, source_family, language, rights_basis, content and
quality metadata. Minimum coverage is 70 pages across seven document domains,
15 source families, 10 handwritten and 10 mixed pages, 15 degraded/photo
pages and three languages. This is an explicit minimum chosen for the release,
not a statistically established universal sampling standard.

The ABBYY runner is intentionally an importer: a person with authorized access
to the actual product must run the exact inputs, export UTF-8 text, and record
product/version/operator/settings/hardware/license_basis plus per-export id,
text_file, actual_input_sha256, export_sha256 and optional runtime_seconds.
Hashes prove file integrity, not independent authorship. Keep source documents
and exports local. Missing or mismatched inputs block comparison. The report
uses CER/WER, coverage and paired document bootstrap CER difference by domain;
text-only exports do not prove semantic or layout parity. No representative
independent corpus and licensed ABBYY outputs are currently bundled.

For labelled layouts the unified runner retains the actual evidence blocks,
table cell text and spans, scaling rendered-page points to source-image pixels
only when the manifest declares that coordinate system. A one-page layout is
evaluated per case (optional layout_page selects the evidence page). To
include genuine ABBYY semantic/layout output, an operator may map actual
exported geometry and fields into the common metric schema (fields/layout),
record structured_file and structured_sha256 alongside the original text export,
and retain the raw original exports. Never copy ground truth into predictions.
Missing predictions count against coverage; a text-only comparison remains
text-only, regardless of a product's advertised feature set.

### Observed development result (26 December 2026)

The unified CLI processed all three synthetic layout inputs with local
Tesseract at 150 DPI. Default processing and opt-in adaptive + dewarp gave
the same result: CER 18.29%, WER 33.98%, table detection recall 50% (one of
two), table precision 100%, 22/44 cell text and span recall, exact table
accuracy 50%, mean matched-cell box IoU 0.9922, and reading-order block and
pair recall 100% on the annotated fixture geometry. The perspective/shadow
table remained undetected. These synthetic results highlight a remaining
layout/recognition robustness gap, not a representative or independent
estimate. The separate three simple printed synthetic scans measured CER
0.165% and WER 1.75%. Do not combine or generalize these small datasets.

### Broader handwriting and complex AU/NZ validation

See [handwriting and complex layout validation](HANDWRITING_COMPLEX_VALIDATION.md).
The public GNHK test subset is prepared locally (12 pinned scans, source SHA-256
guard, publisher labels, no photos or transcriptions committed). This does not
satisfy the independent reviewer gate, and training-data overlap is unknown.

```sh
python benchmarks/ocr/prepare_gnhk_test.py --output /private/gnhk
python benchmarks/ocr/run_tesseract.py /private/gnhk/manifest.json --allow-unverified --output /private/tess.json
python benchmarks/ocr/run_paddleocr.py /private/gnhk/manifest.json --allow-unverified --python /local/neural/bin/python --det-model-dir /local/det --rec-model-dir /local/rec --id paddle960 --output /private/paddle960.json
python benchmarks/ocr/run_paddleocr.py /private/gnhk/manifest.json --allow-unverified --python /local/neural/bin/python --det-model-dir /local/det --rec-model-dir /local/rec --id paddle1536 --det-limit 1536 --output /private/paddle1536.json
python benchmarks/ocr/benchmark.py /private/gnhk/manifest.json --allow-unverified --engine tesseract=/private/tess.json --engine paddle960=/private/paddle960.json --engine paddle1536=/private/paddle1536.json --output /private/handwriting-comparison.json
python benchmarks/ocr/generate_anz_complex_cases.py --output /private/anz
python benchmarks/ocr/run_unified.py /private/anz/manifest.json --version COMMIT --allow-unverified --adaptive --output /private/anz-output.json --command java -jar path/to/cli.jar
python benchmarks/ocr/benchmark.py /private/anz/manifest.json --allow-unverified --engine extractpdf4j=/private/anz-output.json --output /private/anz-report.json
```

The unified runner selects HANDWRITTEN/MIXED/PRINTED from the manifest rather
than silently running PRINTED for handwritten content. Use `--engine paddleocr`
and a compatible local provisioned model for handwriting. For an intentionally
printed-only Tesseract comparison on the same scans, explicitly select
`--content PRINTED`. An unavailable provider or timeout counts against
coverage. Release comparisons still require separately verified labels,
representative handwriting and complex layouts, and actual authorized ABBYY
exports. No private medical/insurance records belong in the repository.

### Handwriting-specific recognizer and corrected line-crop diagnostics

[TrOCR validation](TROCR_VALIDATION.md) records the separate handwriting provider,
reading-order regression, model hashes and experimental results.

```sh
python benchmarks/ocr/prepare_gnhk_lines.py --output /private/gnhk-lines
OMP_THREAD_LIMIT=1 python benchmarks/ocr/run_tesseract.py /private/gnhk-lines/manifest.json --allow-unverified --psm 7 --output /private/tess-lines.json
/path/to/htr-python benchmarks/ocr/run_trocr.py /private/gnhk-lines/manifest.json --allow-unverified --single-line --model-dir /local/trocr-base --output /private/trocr-lines.json
python benchmarks/ocr/benchmark.py /private/gnhk-lines/manifest.json --allow-unverified --engine tesseract=/private/tess-lines.json --engine trocr=/private/trocr-lines.json --output /private/line-report.json
/path/to/htr-python benchmarks/ocr/run_trocr.py /private/gnhk/manifest.json --allow-unverified --model-dir /local/trocr-base --det-model-dir /local/mobile-det --output /private/trocr-pages.json
python benchmarks/ocr/benchmark.py /private/gnhk/manifest.json --allow-unverified --engine tesseract=/private/tess.json --engine trocr=/private/trocr-pages.json --output /private/page-report.json
```

The 12 disjoint line crops use publisher annotation geometry to isolate model
recognition; three source images require documented rotations to match the
annotation coordinates. Their source/image hashes are frozen. This is NOT a
full-page OCR result, independent review or a clinical handwriting benchmark.
Never compare oracle crops to full-page detection. The default runner starts
a bounded isolated process per case. `--warm` is a development-only arm that
loads the same models once and records warm per-case timing plus initialization;
it does not enforce a per-page timeout, so use an outer session time budget.
Report incomplete runs as missing outputs, not excluded cases.

To reproduce the synthetic reading-order regression, compile
`ReadingOrderBenchmark.java` against the core classes from each revision
and run it on the same six pre-labelled token layouts. No OCR model, text
recognition or independent document capture is involved in that regression.

### Intelligent OCR models

See [Intelligent model validation](INTELLIGENT_MODELS_VALIDATION.md) for
trained layout/table model integration, persistent TrOCR and ONNX experiment,
multimodal token-classification adapter, OmniDocBench research-only importer
and actual paired AU/NZ development diagnostics. These features are opt-in;
the reported tests do not certify real-world or ABBYY accuracy.

- [Learned region models, handwriting adaptation, native semantics,
  hierarchy and review pipeline](LEARNED_MODELS_VALIDATION.md): measured
  development results and explicit limitations. Candidate weights are
  opt-in under `models/ocr/`.
