# Document intelligence architecture proposal — review required

This is a design and ranked work plan, not an implementation or a declaration
of 95% accuracy. The preceding phase intentionally makes **no production
behavior changes**. All existing OCR/table APIs remain intact.

## Current API and parser map

| Public entry point / contract | Current role | Compatibility requirement |
|---|---|---|
| `BaseParser.pages/stripText/diagnostics/parse/parseResult/parse(PDDocument)` | Shared legacy parser contract; table result and diagnostics | Preserve signatures, existing page conventions and table projection |
| `StreamParser`, `LatticeParser` | Native PDF text/coordinates and ruled table paths | Preserve text-based resolution; do not route good native text through OCR |
| `OcrStreamParser` | Legacy table-only OCR stream | Preserve legacy consumer contract, no additional public mode |
| `HybridParser`, `HybridMlParser`, `MlTableExtractor`, `LocalDocumentModel` | Strategy/model-assisted table extraction | Preserve fallback, score and options semantics |
| `IntelligentOcrParser.parseDocument(path/PDDocument/BufferedImage)`, `parsePages`, `document`, `ocrEvidence` | Unified OCR document API and streaming page API | Keep unified OCR mode; add document intelligence result alongside existing document/table projection |
| `OcrEngine`, `OcrOptions`, `OcrImageOptions`, `OcrLayoutEngine`, `OcrTableValidator` | Provider contracts, geometry options and validation | Retain external providers and source-coordinate contract; respect opt-outs, budgets, language/script and confidence scope |
| `ExtractPdfConfig`, `ExtractPdfAnnotations.parserFrom`, `ParserMode`, `ParserSelection` | Annotation/factory and parser-selection compatibility | Keep current names, defaults and legacy OCRSTREAM |
| `Table`, `ExtractionResult`, `ExtractionDiagnostics`, `CsvExporter`, `JsonExporter` | Legacy values and exports | Keep existing fields, constructors, CSV/JSON and optional document |
| `OcrEvidence`, `OcrLayout`, `OcrDocument`, `OcrSemanticRecords`, `OcrEntityExtractor`, `OcrFieldSchema` | Observed token evidence, page layout, heuristic semantics, extraction/validation records | Preserve schema v1 and add versioned intelligence alongside it; do not change an extracted value silently |
| `OcrDocumentJson`, `OcrEvidenceJson`, `OcrDocumentExports`, `OcrDocumentXlsx`, `SearchablePdfExporter` | Document/legacy export contracts; explicit confidence and source geometries | JSON additions additive, old columns/projection unchanged; optional new export only |
| CLI `com.extractpdf4j.cli.Main` | Parser mode/options and CSV/JSON/JSONL/XLSX/native document exports | Keep flags and default output; no new OCR mode |
| Service `POST /api/extract` and `POST /api/extract/document` | Legacy table upload and unified document request incl. formats/settings | Preserve endpoint, error/status, upload/capacity, cache headers; add optional intelligent output version separately |
| Existing web bridge/UI | Consumes unified core JSON via existing integration | Do not solve core semantic problems in React/backend adapters; release/deploy separately after approval |

**Current pipeline:** file/PDDocument/raster → preprocessing/projective
source transform → provider(s) and retry/consensus → geometric layout
→ page-local `OcrDocumentAnalyzer` → fields/entities/records and domain
checks → `OcrDocument` cross-page structures → JSON/table/other exporters.

Important existing implementation:

- `OcrPreprocessor`, `OcrAdaptivePreparation`, `OcrImageQuality`,
  `OcrDewarp`, `ProjectiveTransform` and `OcrPipeline` already separate
  upright analysis coordinates from the original source; the default
  parser applies a strong photo boundary, explicit auto-orientation exists.
  Default rotation is not automatically resolved in all cases.
- `TesseractOcrEngine`, `TsvCommandEngine`, `PaddleOcrEngine`,
  `TrocrOcrEngine`, `OcrWorkerPool`, region routing/consensus, and
  learned region/field taggers are available provider mechanisms.
  Handwriting confidence/line granularity differ from word confidence.
- `GeometricLayoutEngine`, `OcrHierarchicalLayoutEngine`,
  `NeuralLayoutEngine`, `OcrReadingOrder`, `OcrTextOrder` and zones own
  geometry, language/logical order, tables and page blocks.
- `OcrDocumentAnalyzer` uses dictionary aliases, spatial association,
  domain classification and validation. `OcrSemanticRecords` identifies
  table semantics from header dictionaries; `OcrSpatialLineItems` fallback
  requires aligned rows, observed compatible currency and one unique
  reconciling anchor. This is safe in some cases but incomplete.
- `NumericFieldRecovery`, `OcrDomainValidation`, `LedgerBalanceValidator`,
  `OcrFieldSchema`, and validation records do not comprehensively address
  all financial cross-page statements. Legacy correction paths may propose
  normalized OCR values; future intelligence must expose observed versus
  derived/candidate explicitly, never manipulate value to reconcile.
- `OcrTableSequences`, `OcrPageZones`, `OcrStructureGraph` link repeated
  headers/page margins and document structure, but page-local record
  extraction is not a coherent cross-page business association graph.
- `OcrConfidenceProfile` supports empirical calibration profiles; engine
  scores and rule scores elsewhere must not be represented as calibrated
  probabilities absent independent calibration evidence.

## Proposed additive architecture

```
Native PDF observation / OCR provider observations
                  |
         immutable EvidenceRef index
        original page + polygon + raw text
        analysis transform + engine/method/confidence
                  |
        Hierarchical DocumentGraph
    page -> section -> block -> line -> token
    logical cell and reading-order edges
    spatial / label / header / column adjacency
                  |
    Candidate semantic-role association
    lexical meaning + geometry + section + context
    schema type constraints + competing candidates
                  |
    constrained assignment and abstention
       unresolved / observed / derived
                  |
     document-level record assembly
   cross-page continuation + unique evidence ownership
                  |
     independent reconciliation and anomaly reporting
                  |
      additive DocumentIntelligenceResult
      existing OcrDocument/Table projections unchanged
```

### Layer 1 — Immutable evidence and transform integrity

Use immutable, stable document/page/observation IDs rather than row label or
file name. Maintain original text and source polygons, upright coordinates
and transformation chain, engine identity/version, preprocessing method,
granularity, confidence scope and raw score. PDFs with native text include
native geometry as a distinct observation provider when reliable. No
reconstruction of glyphs from unknown values. When providers disagree,
keep competing observations with confidence and provenance; do not silently
discard source. Establish an explicit method tag for input/source vs
normalization vs derived value.

### Layer 2 — Document graph and layout

Replace page-wide nearest-neighbor assumptions with a graph of local
token/line/block relations and reading order. Candidate layout hypotheses
include ruled, borderless, merged/spanning cells, paragraphs, sections,
and nested structures. Use robust scale-relative spacing and alignment,
semantic column consistency and row continuity instead of page-specific
coordinates or names. Compare competing layouts without mutating evidence.
Account for right-to-left scripts, explicit orientation settings and
page/region boundaries. An ambiguous graph remains unresolved.

Orientation recognition must be bounded and evidence-gated. Existing OSD
provider can supply direction; use credible word-geometry or recognition
improvement to select a retry, preserve original candidate and source
mapping, avoid multiplying retries and respect explicit opt-outs. Test
rotations on independent development source families with upright controls,
sparse forms and vertical writing. Do not make a blanket rotation or
cropping default that harms text accuracy.

### Layer 3 — Semantic association

Generate candidates from label synonyms / learned semantic roles,
observation syntax, nearby and distant geometry, column titles, adjacency,
section type, and repeated document context. Semantic schemas describe
domain roles and types, not vendor identities/templates. A score is an
association ranking not a calibrated probability. Constrained assignment
requires unique evidence by role and explicit ambiguity margins; avoid
greedy first-match behavior. Headerless rows can be proposed from repeated
type/geometry consistency with supporting independent document context,
not from arithmetic alone. Require representative negative controls.

### Layer 4 — Document-level records and financial validation

Assemble records in the canonical graph with stable record IDs, page
spans, and source links; preserve continuation across page boundaries
only if column identity, section, header and neighboring type consistency
support it. Do not duplicate repeated headers, carry-forward balances, or
subtotals as line items. Each role carries a state:

- **OBSERVED:** raw source text + normalized representation permitted only
  by declared lossless type parsing; stable evidence refs per value.
- **DERIVED:** explicit formula identifier/version, exact input evidence
  values and reference IDs, Decimal result; no direct source assertion.
- **UNRESOLVED:** candidates and reason; no value asserted.

Reconciliation is a separate validation pass, not a decoding objective
that chooses values to match a sum. Validate quantity × observed unit
price, per-line taxes/discounts, subtotal, declared tax/rounding, totals
and per-currency running balances. If inputs disagree report mismatch
and observed values. For ambiguous/unavailable inputs report
unverified/unresolved. Keep decimal arithmetic and declared currency
rules explicit; never infer a missing transaction just from balance
difference. A computed result must not overwrite any observed field.

### Layer 5 — Versioned outputs and integration

Introduce proposed additive `DocumentIntelligenceResult` (name subject to
review) accessible beside `OcrDocument` and `ExtractionResult.document()`.
Expose stable evidence refs, graph, record/value states, method, reasons,
derived formula/inputs, validation outputs, page coverage and confidence
scope. Existing parser signatures, old record/table JSON keys and existing
CSV/XLSX columns remain unchanged; a versioned optional extension or new
export carries intelligence, so existing CLI/service/web consumers can
continue. Use explicit compatibility tests in the core build and request
contracts; never place substantive extraction intelligence in UI code.

## Phased implementation and acceptance gates — NOT started here

| Phase | Primary work | Gate / evidence |
|---|---|---|
| 1 (this review) | API map, strict evaluator, API contract, measured development baseline, failure analysis and architecture | User approves scope/definitions; no production behavior change |
| 2 | EvidenceRef/graph primitives, observed/derived/unresolved types, lossless normalization; audit existing correction paths | Evidence invariants, transformation/source tests, no fabricated values, compatibility snapshot + behavioral tests |
| 3 | Bounded rotation/photo recovery, geometry, table hypothesis/reading order | Rotation/content subgroup dev/validation metrics, source polygons, original text/legacy table nonregression; resource caps |
| 4 | Typed semantic candidate graph, multi-column/irregular/multiline and headerless record association | Adversarial negatives, ambiguity abstention, no duplicated source, exact record/content & grounded comparison per domain |
| 5 | Cross-page context/record continuation, statements, claims, lab/health documents and separate Decimal validation | Cross-page positive/negative tests, mismatch never rewritten, sum/adjustment/currency/running-balance tests |
| 6 | Independent validation with distinct source families, handwriting/rotation subgroup and calibration | Rights-cleared separate validation, sample support, stratified accuracy and uncertainty, no uncalibrated confidence claims |
| 7 | Frozen evaluation by independent steward (no frozen inspection), resource regression and acceptance report | >=95% grounded record precision/recall and >=95% exact cell precision/recall; zero unsupported assertions, no failed case or material regressions; adequate coverage and documented confidence intervals |
| 8 | Release readiness | Full existing/new CI, paired P50/P95/P99, memory, concurrency/soak, actual staging Oracle checks; any release/merge/publish/deploy requires user approval |

Use a single primary feature branch or dedicated follow-up draft PR; retain
existing gates. Each implementation phase is gated by failing regressions
first and separate dev/validation evaluation. Evaluate resource use on the
same machine/runtime/input with alternating fresh processes and document
latency, CPU, sampled RSS, throughput, failure count and confidence
intervals. Oracle deployment and independent security or ABBYY comparisons
are separate externally dependent tasks. Do not claim parity without actual
authorized comparison.

**Review decision:** Approve or revise the strict definitions and this
layered architecture before production implementation. The frozen corpus
must be a steward-held, independent set, not created/tuned by the developer.
