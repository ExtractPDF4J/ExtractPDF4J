# Pluggable OCR engines and review evidence (2.4.0 candidate)

These APIs are included in the 2.4.0 source candidate, not yet published to
Maven Central. See [release status](../release-status.md). Tesseract remains the default for compatibility. Providers can be injected
without installing a Tesseract executable. Java core gains no Python/ML dependency.

## Experimental features and defaults

Printed OCR uses Tesseract by default. PaddleOCR and region consensus are experimental
and off by default. Installing weights alone does not turn on region routing.
Explicit PaddleOCR selection, mixed-content requests, provisioned handwriting
fallback, neural recovery or configured region routing can invoke PaddleOCR.
Full-page TrOCR also needs a separately provisioned Paddle text detector.

To test consensus, enable region routing with `--ocr-region-routing` or
`.regionRouting(OcrRegionRouter.configured())` and set the JVM property
`-Dextractpdf4j.ocr.ensemble=true`. Without both routing and the property,
there is no vote. Two distinct providers must agree on the full crop after
whitespace normalization. Disagreements retain primary evidence. New tokens
require review. No production cost or accuracy benefit has been established.

Handwriting accuracy remains unverified for production. Raw scores are not
calibrated probabilities. No fitted confidence profile ships with this change.

## Select a provider

```java
OcrStreamParser parser = new OcrStreamParser("scan.pdf")
    .dpi(300)
    .ocrEngine(new PaddleOcrEngine())
    .ocrOptions(OcrOptions.quality().withContent(OcrEngine.Content.MIXED));
List<Table> tables = parser.pages("all").parse();
List<OcrEvidence> evidence = parser.ocrEvidence();
```

Import `com.extractpdf4j.ocr.*`, the parser and `Table`. Configure the local PaddleOCR
adapter path with `-Dextractpdf4j.paddle.adapter=/absolute/path/paddleocr_tsv.py`
and, if needed, its Python executable with `-Dextractpdf4j.paddle.python=...`.
Install the optional CPU environment separately with
`python -m pip install -r tools/ocr_adapters/requirements-paddle.txt`. The adapter
uses one CPU thread and disables MKL-DNN: the tested Paddle 3.3.1/PaddleOCR 3.8.0
combination otherwise raised a oneDNN/PIR runtime error during real inference. The
detector also caps its working image at a 960-pixel longest side; this trades some
small-text recall for bounded CPU work and does not make the model fit a 1 GB VM. First
use may download model weights; prepare these in advance for offline operation.
The adapter uses PP-OCRv5 and disables internal geometric transforms so returned
boxes stay aligned with the supplied image. Its model scores are not calibrated.
Paddle currently returns line-level boxes, not individual word boxes. These are
useful for recognition/review but can merge adjacent table cells; precise table
reconstruction needs an engine/layout adapter with finer geometry.

PaddleOCR's model family supports handwriting. A limited real-model handwriting
smoke check and Java CLI integration are recorded in
[the validation notes](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/VALIDATION.md).
**This is not a representative handwriting benchmark.** Connected cursive, unusual scripts, photos,
and mixed annotations remain difficult. Do not treat a capability declaration as
an accuracy guarantee. Tesseract does not declare handwriting support; requesting
HANDWRITTEN/MIXED with that provider fails rather than silently using printed OCR.

Other engines, including a licensed ABBYY adapter, implement `OcrEngine` and can
register in `META-INF/services/com.extractpdf4j.ocr.OcrEngine`. IDs must be unique.
Use `-Dextractpdf4j.ocr.engine=provider-id` or direct injection. No ABBYY SDK/licence
is included. A local `TsvCommandEngine` can wrap another engine using an explicit
argument list, timeout and supported content set. It executes no implicit shell,
merges no diagnostic text into OCR and has bounded output and temporary cleanup.

## Quality pipeline and evidence

- Default construction retains legacy cleanup and normalization. Selecting a new
  engine/options uses grayscale rendering and preserves raw table text by default.
  `.normalizeText(true)` explicitly restores legacy numeric/date normalization.
- `OcrOptions.quality()` opts into conservative small-angle deskew, financial-header
  table-region proposals and at most eight low-confidence word/line-region retries
  per page. It is not a general page-orientation, dewarping or table-layout model.
- Pixel budgets are checked before rendering and preprocessing. Multiple passes and
  ML inference need more resources than the 1 GB demonstration VM; enable them only
  after profiling, with sequential jobs and worker timeouts.
- Retries use a crop and alternate segmentation or explicitly supplied retry engines.
  They are recognition-region retries, not a fully trained semantic-field extractor.
  `.retryEngines(List.of(otherEngine))` selects an alternate local provider.
- Disagreement never replaces the original token. Evidence retains alternatives,
  raw text and source boxes, and marks `REVIEW_REQUIRED`. `CONFIRMED` means an agreeing
  retry with a qualifying engine score, not independently proven correctness.
- Coordinates are top-left **rendered-page points** (72/inch), after PDF rotation/crop
  interpretation. They are not raw PDF user-space coordinates. Deskew transforms
  are inverted before evidence export. Table reconstruction still uses image pixels.
- Empty recognition, unknown confidence, failed retries and exhausted retry budgets
  remain visible for review. OCR scores must not be interpreted as 99.9% probabilities.

```java
String reviewJson = OcrEvidenceJson.export(parser.ocrEvidence());
```

`HybridParser` also accepts `.ocrEngine(...)`, `.ocrOptions(...)` and
`.retryEngines(...)`, and exposes `.ocrEvidence()`. Hybrid's existing table-density
selection is unchanged; it is not a calibrated accuracy estimator. OCR evidence can
be present even when a different strategy wins. LATTICE/STREAM do not themselves
recognize handwriting. A missing low-confidence token cannot be retried unless a
region/layout provider detects that region; empty-page warnings are not full recall.

## CLI

```sh
java -Dextractpdf4j.paddle.adapter=/absolute/path/paddleocr_tsv.py \
  -jar extractpdf4j-cli-<version>.jar scan.pdf --mode OCRSTREAM \
  --ocr-engine paddleocr --ocr-content MIXED --ocr-quality \
  --ocr-evidence review.json --out tables.csv
```

Legacy `--ocr` options are retained. The new provider contract uses TSV for the
built-in Tesseract provider. For a non-default provider, use `--ocr-engine`.
Review JSON includes sensitive source text; store it privately. Nothing is sent to
an external OCR service automatically. Sidecar evidence is opt-in, not logged.

## Benchmarking

See [the benchmark harness](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/benchmarks/ocr).
Human-verified held-out labels and actual authorised ABBYY output are required for
a real comparison. The bundled synthetic scans are development fixtures only.

### Local handwriting: provisioned model selection and detector resolution

When both `-Dextractpdf4j.paddle.detModel=/local/det` and
`-Dextractpdf4j.paddle.recModel=/local/rec` are supplied, the adapter uses their
actual `inference.yml` model names. This avoids a Paddle runtime defaulting to a
different model family. It works both for explicitly selected Paddle OCR and
opt-in mixed-content recovery. Both directories must exist.

For small handwriting in large images, optionally add
`-Dextractpdf4j.paddle.detLimit=1536` (range 960–1920; default 960). The larger
detector input is not automatically selected: memory and runtime can increase
substantially, and accuracy can worsen. On restricted hosts use a suitable
locally provisioned mobile detector and benchmark representative scans first.
If a local text-line orientation classifier is provisioned, set
`-Dextractpdf4j.paddle.orientationModel=/local/orientation`; no classifier is
enabled implicitly. The classifier option has not been validated on a real
handwriting corpus.

The adapter keeps the original neural line when word alignment would omit
observed punctuation/digits. Line-level scores remain line-level and require
review. Whole lines crossing a ruled table's cells are retained as separate
text, not invented cell values; enabling mixed-content region recovery proposes
separate source-linked cell observations and never silently replaces primary
values. See the handwriting/complex-layout validation notes in
`benchmarks/ocr/HANDWRITING_COMPLEX_VALIDATION.md`.

### Optional English handwriting-specific TrOCR provider

The `trocr` provider uses a local, separately provisioned Paddle text detector
for line polygons and a local TrOCR encoder/decoder checkpoint fine-tuned for
English handwriting. It is an experimental provider, **not a certified
accuracy improvement**. It is intentionally separate from general-purpose
PaddleOCR recognition, but still uses the same single OCR extraction mode.
The [Microsoft TrOCR base handwritten model card](https://huggingface.co/microsoft/trocr-base-handwritten)
describes single text-line recognition, not full-page layout or clinical
handwriting. It lists an MIT licence; confirm the intended model/data rights
and deployment constraints separately. No model weights are distributed by
ExtractPDF4J.

Provision an isolated Python environment with the CPU PyTorch build and
`tools/ocr_adapters/requirements-trocr.txt`. Download model assets independently,
including the tokenizer and image processor, and verify their revision and
hashes. The Java provider refuses missing local safetensors and will not fetch
models or send document images to a hosted API. It accepts English
`HANDWRITTEN` only; use the existing provider for printed or mixed pages.

```bash
java -Dextractpdf4j.trocr.python=/opt/htr/venv/bin/python \
     -Dextractpdf4j.trocr.adapter=/opt/extractpdf4j/tools/ocr_adapters/trocr_tsv.py \
     -Dextractpdf4j.trocr.model=/opt/models/trocr-base-handwritten \
     -Dextractpdf4j.trocr.detModel=/opt/models/PP-OCRv5_mobile_det \
     -jar extractpdf4j-cli.jar handwritten.pdf --mode OCR --ocr-engine trocr \
     --ocr-content HANDWRITTEN --ocr-language eng --json
```

Both model-directory properties must be configured for automatic English
handwritten routing; absent them, default PaddleOCR routing is unchanged.
Explicit `--ocr-engine trocr` reports an error rather than silently falling
back to another model. The service uses the same operator-controlled provisioned
routing; callers cannot supply a model path. The existing printed and mixed
content routes are unchanged. PSM 7 is a supplied single-line crop only, not a
whole page. The adapter uses bounded crop counts (256), source pixel budget
(40 million), local detection resolution (960–1920, default 1536), CPU threads
and batch size (1–4, default 2), and a page process timeout (1–300 seconds,
default 120). Configure trusted JVM properties `extractpdf4j.trocr.detLimit`,
`extractpdf4j.trocr.threads`, `extractpdf4j.trocr.batch`,
`extractpdf4j.trocr.timeout` when needed. The base checkpoint alone is about
1.3 GB; do not enable it on a small-memory hosted VM without capacity tests.
The service still has its own document-level time budget.

Every handwritten observation is a line with unknown confidence, mapped to an
original-page rectangle; decoder scores are used only for orientation routing.
No word boxes or calibrated probabilities are invented. Handwritten table
cells are not inferred from the line text: they require independent
observations. Inline medical/claim values remain review-required and
cross-line spatial associations are intentionally withheld. Nonempty TrOCR
pages do not repeat neural inference solely because every line has unknown
confidence. See [validation](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/TROCR_VALIDATION.md) for
actual results and limits.

### Optional per-region routing, neural layout and multimodal extraction

The advanced features below are **opt-in development integrations** of the
single OCR mode. They do not assert ABBYY parity or replace verified primary
observations. All paths are trusted operator configuration (never upload
parameters). Weights and research datasets are not included in the artifact.

* `--ocr-region-routing`: bounded weak/uncovered region routing. The default
  policy uses the declared content, existing line provenance and crop geometry;
  it is not a trained or calibrated handwriting classifier. Provision the
  existing Paddle/TrOCR adapters to use them. Unknown/mixed line-shaped regions
  can retain competing OCR observations. A disjoint new token is review-only;
  a conflicting amount, name or dosage is never automatically replaced.
  Java callers can supply an `OcrRegionRouter` with a classifier and ordered
  provider policies.
* `--ocr-neural-layout`: configure `-Dextractpdf4j.layout.model=/local/PP-DocLayout-S`
  and/or `-Dextractpdf4j.table.model=/local/table-transformer`. These are local
  trained region detection and table-structure integrations, not the complete
  PP-StructureV3 pipeline. Region roles are exported in OCR layout JSON. Table
  Transformer runs on bounded proposed table crops; valid row/column/spanning
  detections become geometry-backed grid proposals. Reliable geometric ruled
  grids are protected, and every original OCR token is retained. Line-level
  handwriting cannot be split into fabricated word cells. Model failures retain
  geometric evidence. Proposals require source review.
* `--ocr-multimodal`: configure `-Dextractpdf4j.semantic.model=/local/fine-tuned-model`,
  `-Dextractpdf4j.semantic.license=operator-documented-license-basis` and
  `-Dextractpdf4j.semantic.labels=TOTAL=total,PATIENT=patient_name`. The
  adapter supports locally provisioned LayoutLMv3-compatible token classifiers,
  using the page image, observed words and normalized source boxes. A BIO label
  maps to observed text; a model cannot generate unseen values or overwrite
  existing fields. All suggestions require review. Base LayoutLMv3 is **not**
  an enterprise-ready fine-tuned classifier. The public Microsoft base weights
  are CC-BY-NC-SA-4.0; do not use them for commercial processing without
  appropriate permission. The license property records the operator's
  assertion, not legal certification.

Use `-Dextractpdf4j.models.python=/absolute/path/to/python`,
`-Dextractpdf4j.models.adapter=/absolute/path/to/document_models.py` for
these adapters. The default local per-call timeout is 90 seconds (bounded to
180 seconds). CPU models use offline local files; provision trusted model
directories and enforce OS/container network and memory restrictions as well.
Python dependencies are in `tools/ocr_adapters/requirements-document-models.txt`.
Service operators may enable corresponding flags
`extractpdf4j.regionRouting.enabled`, `extractpdf4j.neuralLayout.enabled`
and `extractpdf4j.multimodal.enabled` as JVM system properties.

#### Persistent TrOCR and offline encoder evaluation

Enable `-Dextractpdf4j.trocr.persistent=true` to keep one local model worker
per JVM with a serialized framed request protocol, bounded response/timeout,
private scratch directory and worker restart after failure. Line crops are
batched within each request; this is not cross-document concurrent batching.
Call `TrocrOcrEngine.closeSharedWorker()` to free the worker explicitly.
The normal process-per-request and PyTorch encoder remain defaults.

The runtime uses the original PyTorch encoder. Remove the former
`extractpdf4j.trocr.encoderOnnx` setting and `--encoder-onnx` adapter option.
Supplying either fails before model loading. The old experimental opt-in
cannot override this restriction. This retires external FP32 ONNX inference
as well because the runtime cannot establish the numerical format of arbitrary graphs.

External encoder and INT8 experiments are confined to the offline export and
benchmark tools. The INT8 candidate increased errors, memory and latency.
See the [measurement report](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/RESOURCE_AWARE_OCR.md).

See [intelligent model validation](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/INTELLIGENT_MODELS_VALIDATION.md)
for actual measured results, model revisions and remaining acceptance gates.

### Experimental learned routing, hierarchy and native semantics

Region routing can opt into `-Dextractpdf4j.routing.model=/path/region-development.tsv`.
`IntelligentOcrParser.hierarchicalLayout()` (CLI `--ocr-hierarchical-layout`)
adds review-only nested ruled-grid evidence without duplicating primary table
cells. Native multimodal semantics can opt into
`-Dextractpdf4j.semantic.nativeModel=/path/semantic-oracle-development.tsv`
with an explicit `-Dextractpdf4j.semantic.license=Apache-2.0`. All emitted
semantic suggestions require review. See the repository's
`models/ocr/README.md` and `benchmarks/ocr/LEARNED_MODELS_VALIDATION.md`.
Persistent TrOCR accepts bounded `extractpdf4j.trocr.workers`,
`extractpdf4j.trocr.queue`, `extractpdf4j.trocr.inflightPixels`,
`extractpdf4j.trocr.idleSeconds` and `extractpdf4j.trocr.beams` properties.
A second worker duplicates model memory; measure available RAM first.
