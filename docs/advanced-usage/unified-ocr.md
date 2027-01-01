# Unified OCR document extraction (2.4.0 candidate)

The unified and strict document APIs are additive and experimental where noted; they require a [2.4.0 source build](../release-status.md). Try printed documents in the [live demo](../live-demo.md); its small host does not enable optional neural workers. For domain-specific cases and evidence, see [document use cases](document-intelligence.md) and [benchmarks](../benchmarks.md).

Use **OCR** for document understanding. STREAM, LATTICE and HYBRID remain table
extraction modes. OCRSTREAM remains accepted for existing table consumers and
continues to share the recognition pipeline; its historical table-only fallback
is deliberately not used in OCR mode.

## Java

```java
var parser = new IntelligentOcrParser("receipt.pdf")
        .pages("all")
        .dpi(300)
        .language("eng");

OcrDocument document = parser.parseDocument();
String json = OcrDocumentJson.export(document);
List<Table> tables = document.tables(); // only detected tables
```

Import the parser and OCR types from `com.extractpdf4j.parsers` and
`com.extractpdf4j.ocr`. `parseDocument(PDDocument)` also accepts a loaded PDF;
`parseDocument(BufferedImage, dpi)` accepts an image. PNG/JPEG paths are
supported directly. `parseResult().document()` exposes the full result
through BaseParser; `parse()` remains a table-only projection. Parser
instances are per-document, not thread-safe.

### CLI

```sh
extractpdf4j receipt.pdf --mode OCR --out document.json
extractpdf4j scan.png --mode OCR --ocr-language eng+hin --dpi 150
extractpdf4j document.pdf --mode OCR --format csv --out tables.csv
```

OCR returns document JSON by default (also with `--json`). Explicit
`--format csv|jsonl|xlsx` exports actual detected tables only. The legacy
`OCRSTREAM` mode still produces table output. Multilingual recognition depends
on installed provider models; e.g. install Hindi and English traineddata first.
Use `--ocr-language auto` to opt into local Tesseract OSD script detection
and installed-model routing. Latin-script language identification remains
ambiguous; select the appropriate explicit language(s). Predominantly RTL
text lines use a conservative logical ordering while table columns retain
physical geometry. Only the models actually installed can be selected.

For neural handwriting recognition, install the optional PaddleOCR adapter and
select `--ocr-engine paddleocr --ocr-content MIXED` (or HANDWRITTEN).
The built-in Tesseract provider declares printed text only. When no provider
is explicitly configured, declared PRINTED content routes to Tesseract and
MIXED/HANDWRITTEN to the optional local PaddleOCR adapter. The adapter and models must be installed. To request
neural alternate recognition of weak pages and up to three weak/uncovered ink
regions, use `--ocr-neural-recovery`
with the provisioned model directories configured by JVM properties
`extractpdf4j.paddle.detModel` and `extractpdf4j.paddle.recModel`. This
explicitly supplies local weights rather than relying on implicit model
acquisition; no general accuracy claim is made for the chosen weights.
Crop-based results are always separate review candidates, with coordinates
mapped to the original page; they do not overwrite primary text. Java callers
can opt in via `neuralRecovery(provider).neuralRegionRecovery(true)`. Automatic
region proposals are geometric, not a trained handwriting detector.

### Service

This describes the library's standalone service module, **not** the restricted public demo API. See [live demo API](../live-demo.md) for that separate endpoint contract.

The source service adds `POST /api/extract/document` with multipart `file`
(PDF, PNG or JPEG by file signature). Optional form parameters:

| Parameter | Default / accepted values |
|---|---|
| language | eng; installed Tesseract models joined by +, or auto |
| dpi | 300; 100–300 |
| pages | all; bounded page selection |
| adaptive, autoOrientation, mrzRetry, dewarp | false |
| pageRecovery, visualArtifacts | true |
| requiredKeys, uniqueKeys | comma-separated canonical keys |
| format | json (legacy OCR), business (versioned strict business JSON), csv, xlsx (semantic fields/records), pdf (searchable copy) |
| content | PRINTED; MIXED or HANDWRITTEN when enabled by operator |
| neuralRecovery | false; true requires operator-provisioned local models |

The existing `POST /api/extract` CSV shape is unchanged. The document endpoint
defaults to two shared concurrent slots (one in Docker), admits before multipart
parsing, and limits uploads to 20 MiB (21 MiB request), 20 pages, 12 million
rendered pixels per page, 72 million document pixels and 40,000 tokens.
The default in-process profile has a cooperative two-minute deadline. The [enterprise profile](enterprise-service.md) adds an externally enforced worker deadline and authentication. No-store/nosniff response headers and
generic errors are provided. Optional operator-configured API-key admission
uses EXTRACTPDF4J_SERVICE_API_KEY; supply X-API-Key when enabled. Server-managed provider/model configuration remains
separate from client parameters. Exports have a 16 MiB output ceiling. The REST searchable PDF is a new
rasterized copy of selected pages with an OCR text layer; it does not retain
source PDF scripts, actions, interactive forms, attachments or metadata.
The local Java/CLI searchable-copy behavior is unchanged.
Set JVM property `extractpdf4j.service.neural.enabled=true` only after local
model directories and adapter are provisioned; explicit model language is
required for neural requests. Configure `extractpdf4j.service.unicodeFont` to a
server-managed font supporting the requested script for searchable PDFs.
The Dockerfile installs English Tesseract, OSD and DejaVu fonts in a non-root
runtime; additional language packs and neural models are operator-managed.
See [enterprise acceptance](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/benchmarks/enterprise)
for test procedures, evidence and the release gates. This does not certify
production deployment or independent security review.

```sh
curl -F file=@receipt.png -F dpi=150 -F language=eng -F requiredKeys=total \
  http://localhost:8080/api/extract/document
```

## Strict evidence and business interpretation

Use `document.intelligence()`, `document.semanticIntelligence()` or
`document.businessIntelligence()` for separate evidence-first projections.
Enable `advancedLayoutReconstruction(true)` before parsing to opt in to
verified spatial associations. These projections reuse the same OCR evidence,
not another recognition pass. See the [business intelligence API](business-intelligence.md).

## Result structure

- Versioned JSON, full text, document type and per-page classification signals.
- Repeated fields are preserved as a list: canonical key, original label,
  observed value, source box, token indices, minimum OCR confidence, and review flag.
- Page evidence keeps original OCR observations and geometry, layout blocks,
  actual tables and cell spans. Coordinates are rendered-page points (top-left
  origin, 72 points per inch).
- Validation reports an explicit result, not a corrected or fabricated value.
  TD1, TD2 and TD3 MRZ checksums, visible identity-field comparison and
  exact same-currency subtotal/tax/discount/shipping reconciliation are implemented
  for supported formats. MRZ dates remain
  raw YYMMDD, without guessing the century. Checksums are not identity or
  authenticity verification. Medical content is transcribed, not diagnosed.
- Optional dedicated MRZ crop retry (`--ocr-mrz-retry`) preserves its separate
  OCR evidence and candidate fields; it does not substitute them into the
  primary recognition. A valid checksum alone is not authenticity proof.
- Page artifacts include decoded local QR/barcodes with source landmarks, and
  conservative checkbox, signature and stamp candidates where labels provide
  context. These visual candidates require review; they are not authentication.
- Semantic records preserve source cells for supported lab-result, prescription,
  invoice, bank and claim rows. Cross-page table sequences are candidates linked
  by matching headers or conservative continuation data-shape evidence; the first row is retained unless it is a verified matching header. Original tables remain intact. Repeated top/bottom lines are reported as candidate page zones. Cross-page conflicting
  identity/claim/invoice fields are flagged rather than resolved automatically.
- Source-linked email, URL, international phone, date, currency and IBAN pattern candidates are exposed separately from labelled fields. IBAN checksum validation is not account verification.
- Custom aliases can be supplied via `fieldAliases(Map<String,String>)`.
  Unfamiliar colon-labelled values are discovered without a per-layout template.
  Unlabelled prose is retained; it is not converted into invented fields.
- Geometric and lexical heuristics are experimental. Spatial associations and
  low confidence require review; scores are provider-specific, not calibrated
  probabilities. Forms that resemble borderless two-column tables are
  conservatively filtered. Other false-positive and false-negative layouts
  remain possible.

Default budgets: 300 DPI, 40 million pixels/page, 200 pages, 100,000 document
tokens and eight uncertain-region retries/page. Use selected pages, lower
DPI, or explicit budgets where necessary. Additional default admission limits
are one billion source pixels/document and a cooperative ten-minute processing
deadline (not a hard subprocess timeout). `parsePages(PDDocument, Consumer<Page>)`
streams each page without retaining earlier pages. Use `parseDocument` for
whole-document validation and table continuation candidates.

The default Java document parser now probes for a strongly supported bright
photographic page quadrilateral before its first recognition pass. When detected,
the parser rectifies perspective and normalizes illumination while mapping evidence
back to the original source page. Ordinary scans with no supported boundary and
explicit image geometry are left unchanged. Call `adaptivePreparation(false, false)`
to opt out; the explicit adaptive option additionally permits illumination-only
normalization on uneven paper. This is a heuristic, not a guarantee of crop accuracy.

For photos, explicit quarter rotation and document corners, illumination
normalization, and deskew are supported by the shared pipeline. Opt in with
`--ocr-adaptive` for prominent bright quadrilateral detection and
`--ocr-auto-orient` for a bounded local Tesseract OSD probe. These heuristic
options may fail on dark, curved, cluttered or ambiguous pages. `--ocr-dewarp` (Java:
`curvedPageDewarp(true)`) estimates a common smooth horizontal text curvature
from multiple independent ink projections and abstains on uncertain fits.
Source boxes enclose sampled inverse-mapped edges; corner polygons approximate
curved boundaries. Arbitrary curl, occlusion, security background removal and
representative real-photograph quality remain unverified.

### Automatic weak-page recovery

Unified OCR now checks low/unknown confidence, image contrast/edge diagnostics
and small observed text heights. When weak, it may perform up to two bounded
alternate OCR passes with local background normalization, contrast/detail
enhancement, plain bicubic upscaling for tiny text and different text segmentation modes. A blank
primary can be recovered from a credible alternate. A nonempty primary is only
promoted to an alternate if two passes from the same engine agree on all
extracted values, preserve confident observed fields and most confident token text, and
add a high-confidence observed field or agree on a low-confidence field correction
at the same source region. The original field value remains in the original
observation, and the promoted values are flagged for human review. All promotions retain original evidence
and require review; other alternatives remain separate under
`recoveryAttempts`. The thresholds are heuristics, not probability calibration.
Use `--ocr-no-recovery` or `.pageRecovery(false)` to disable extra passes.
Common OCR glyph confusions in longer explicit labels can map to a unique
canonical label, while the observed label and value remain raw and require
review. Unfamiliar labels are not corrected using a dictionary. The local
printed subprocess defaults to one OpenMP thread (unless inherited settings
override it) and distinguishes unavailable models/nonzero
exit/timeouts from a successful blank page and bounds stdout before buffering
more than 16 MB. These safeguards do not sandbox arbitrary provider code.

### User-trained document and field intelligence (Java)

Train a local classifier from annotated, representative OCR text:
```java
var classifier = OcrTrainedDocumentClassifier.train(labeledExamples, 0.36, 0.15);
var tagger = OcrTrainedFieldTagger.train(annotatedPages, 0.65, 0.15);
var parser = new IntelligentOcrParser()
    .documentClassifier(classifier)
    .fieldTagger(tagger);
```

The classifier learns word and character trigram TF-IDF centroids, rejects
out-of-vocabulary and ambiguous inputs, and suggests a class only for
UNKNOWN/FORM pages. The field tagger learns from annotated single-token
values and surrounding observed context; it never replaces existing fields,
extracts from table cells already accounted for, or generates text. All
learned suggestions require review. Fit on representative training documents
and select thresholds using a disjoint validation set; the example thresholds
are not calibrated probabilities. No trained production model is distributed.
Multi-token learned extraction, hierarchical/multilingual learned models and
trained visual segmentation remain outside this implementation's coverage.

### Visual region candidates

When visual artifacts are enabled, substantial colored textured regions and
isolated axis-like drawings also produce source-linked
`VISUAL_REGION_CANDIDATE` artifacts, always marked for review. They do not
suppress OCR observations or infer picture contents or chart data. This is a
conservative geometric proposal system, not trained picture/chart recognition.

### Empirical confidence calibration

Raw OCR scores are not probabilities. To use a calibrated profile, collect
human-reviewed field observations from a **single** provider/version/domain,
separate fitting and holdout documents, and run
`benchmarks/ocr/calibrate_confidence.py`. The tool refuses document leakage or
unverified labels, reports held-out Brier score and requires 30 or more scored
fields per supported bucket. Provide the result using
`--ocr-calibration-profile profile.csv` or
`OcrDocumentJson.export(document, profile)`. Supported WORD-scored fields
receive an empirical correctness rate, sample count and Wilson interval.
Promoted recovery pages abstain; missing/undersampled bins return no estimate.
Ensure the actual engine/version, domain and processing configuration match
the profile. No production calibration profile is shipped, and a profile
does not override review decisions.

### Batch and review

`OcrBatchProcessor.process(paths, workers, deadline, factory, consumer)`
processes at most 100 independent paths with 1–4 workers, admits at most the
worker count concurrently and delivers completion results to the consumer.
Use a fresh parser per input; errors are indexed and do not expose document
names. Deadline/cancellation interrupts workers; custom providers must also
honour interruption. Processing is not distributed.

Open `examples/document-review/index.html` locally to inspect source-linked
fields against a matching original raster, filter review issues and export
separate human decisions. No external network requests or document uploads
are made by the reviewer example. This is not a deployed multi-user review
queue. Source JSON is unmodified.

### Semantic exports and schemas

```sh
extractpdf4j receipt.pdf --mode OCR --document-fields --format xlsx --out fields.xlsx
extractpdf4j receipt.pdf --mode OCR --require-fields total,receipt_number --out doc.json
extractpdf4j scan.pdf --mode OCR --searchable-pdf searchable.pdf --out doc.json
extractpdf4j passport.jpg --mode OCR --ocr-adaptive --ocr-mrz-retry --out doc.json
```

For receipt and invoice pages with no grid-derived semantic records, the core
can emit conservative two-column line-item candidates from observed upright
word geometry. This fallback requires repeated alignment, a uniquely matching
adjacent run, and exact BigDecimal reconciliation to an observed subtotal or
unadjusted total/payment in compatible currency. It does not invent a table,
a header, a quantity, or a monetary value. These records carry `tableIndex: -1`
and require review, with the original source boxes and token indices preserved.
When available, an explicit provider field takes precedence over a review-required
medical provider heading candidate.

Document JSON (schema version 1) retains all existing properties and adds
page-local source evidence metadata on fields and record values. The
`observedSourceText` on a field includes its label tokens if present; `normalizedValue`
is the selected extraction text, not a guarantee of verification. Record values
also include `observedText`, `minimumOcrConfidence`, `requiresReview`, and
`provenance` (table cell, explicit label group, or spatial line item).
These scores are raw OCR confidence evidence, not calibrated probabilities.
A successful item sum validation establishes arithmetic consistency only.
When a projected horizontal divider produces a thin, token-empty band next
to a much stronger full-width rule, the ruled layout engine can suppress the
partial duplicate. It retains distinct full-width rules and occupied narrow
bands, emits a layout warning for the suppression, and preserves source tokens.

Financial format validation flags ambiguous codes or amounts and explicit
currency conflicts without inventing or converting values. A constrained
balance-currency correction can use a valid explicit declaration corroborated
by the paid amount; the original remains available in observed source text,
and the correction requires review.
Explicit currency, date, reference and monetary labels can associate across
a wider page-relative gap only when value syntax supports the association
and no competing label lies between them. A unique explicitly currency-marked
summary can ground otherwise unmarked item candidates when no separate currency
declaration is available; incompatible explicit item currencies still cause abstention.

The long-form CSV/XLSX export includes fields, supported records, artifacts and unlabelled format candidates. CSV exports protect spreadsheet formula prefixes with a leading apostrophe; the JSON and XLSX string cells retain original values.
Use `--unique-fields` for keys whose observed values should agree. Java clients
may configure `fieldSchema(new OcrFieldSchema(requiredKeys, uniqueKeys))`.
A missing or conflicting value is a review issue, never synthesized content.
Searchable PDF output is a separate source-preserving copy with invisible text;
pages containing existing text are skipped (mixed image/text pages are not augmented). The service accepts PDF, PNG and JPEG; image uploads are embedded at the declared DPI. Supply `--ocr-font path/to/font.ttf` for
Unicode scripts covered by the font. This is a text-layer export, not a
PDF/A or fully editable reconstruction. The original PDF cannot be overwritten.

OCR output contains sensitive data. Use local processors and trusted model
adapters with appropriate access and retention controls. Do not commit genuine
passports, medical records or financial documents as test fixtures. See
[the full scope and gap register](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/ABBYY_GAP_REGISTER.md)
in the source repository.
