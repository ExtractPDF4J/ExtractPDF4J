# Phase 4 — Advanced semantic document intelligence

## Architecture and usage

```mermaid
flowchart LR
  A[Existing OCR / digital observations] --> B[Evidence catalog and Phase 3 layout]
  B --> C[Existing document intelligence]
  C --> D[Opt-in semantic projection]
  D --> E[Header and row verification]
  D --> F[Ranked label-value candidates]
  E --> G[Evidence-backed records and graph]
  F --> G
  G --> H[Non-mutating financial reconciliation]
  H --> I[Observed / unresolved / derived JSON]
```

```java
var parser = new IntelligentOcrParser("document.pdf")
    .advancedLayoutReconstruction(true);
var original = parser.parseDocument();
var semantic = original.semanticIntelligence(); // reuses OCR evidence
var strict = semantic.projection();
var graph = strict.graph();
var reconciliation = semantic.reconciliations();
String json = DocumentIntelligenceJson.export(semantic);
```

Alternatively use `parser.parseSemanticIntelligence()` or call
`parser.semanticIntelligence()` after parsing. No new OCR modes or model
providers are required. The old `intelligence()` projection is unchanged.
The original evidence catalog and public PDF extraction outputs remain the
source of truth. The Phase 4 projection adds independently verified records
and fields, not destructive modifications to OCR output.

* Header-anchored recognition: common role vocabulary; typed data shapes,
  explicit geometry, source token ownership, genuine header evidence and
  corroborating rows. Borderless reconstruction is a new strict projection,
  not a change to legacy tables. Unverified rows/cells stay unresolved.
* Ranked field candidates: exact observed label aliases, structural
  proximity, alignment, above/below/beside candidates and datatype/label
  compatibility. Competing candidates remain unresolved. No fuzzy rewriting.
* Semantic graph: document/page/section, label/field, tables and inherited
  headers, record/value, unresolved entity candidates, reconciliation and
  source evidence. Labels and values are separate evidence. Section anchors
  require an observed heading. No invented names or classification of
  unverified candidate entities.
* Cross-page context: verified adjacent identity, explicit continuation cue,
  aligned table boundaries/columns and all rows supported. No identity
  inheritance across unrelated pages, and no value copied from a prior row.
* Reconciliation: exact BigDecimal comparisons, explicit money units,
  non-mutating observed target, derived value and its inputs, explicit
  RECONCILED, MISMATCH, INSUFFICIENT_EVIDENCE or NOT_APPLICABLE. No inferred
  zero, conversion, currency, correction or balancing amount.
* Confidence: original OCR observations and raw confidence are retained;
  distinct matching retry observations can support a literal with low primary
  confidence. Conflicting evidence, uncertain scientific symbols and
  ambiguous date order do not get normalized by guess. A verified date
  literal may remain TEXT (calendar interpretation unresolved).
* Opt-in resource budgets: per-page token/table limits and bounded candidate
  and arithmetic operand counts; a budget-exceeded page retains the earlier
  projection. This is not a sustained-load or security audit.

## Validation and compatibility

Local Java core regression suite: 636 tests, 0 failures/errors/skips (626
baseline plus 10 new targeted tests); Python scorer suite: 30 tests passed.
The exact merged PR #166 API snapshot preserves 190 public declarations and
1,265 signatures; earlier snapshots remain part of CI; the new snapshot is exercised by the existing Python test discovery when compiled core classes are present. No dependency,
public extraction mode or ground-truth/metric replacement.

## Remaining limitations

This is a deterministic, evidence-first semantic engine, not a trained
language model or independently proven general-purpose understanding engine.
Vocabulary is finite; unknown terminology, long-distance multi-column
associations, subsection/packet boundary semantics, amounts with unknown
currency, mixed scripts, damaged/ambiguous handwriting, nested complex
financial records and more general multi-page partial-row assembly remain
limited. Page classification is candidate context, not calibrated.
Separate calibrated confidence for every requested dimension is not yet
available. Handwritten and digital performance require representative
independent validation. Performance numbers are local development measurements,
not production guarantees. Full GitHub CI and independent evaluator outcomes
must be checked separately. No claim of 95% unseen-corpus acceptance or
population-level zero hallucinations.

## Reproduced development comparison

Paired real OCR runs (30 documents, 54 records and 282 cells; four
development-only manifests, not independent or frozen). All file hashes
and original truth were unchanged; the three earlier manifests exactly
reproduced PR #166 baseline counts. New fictional cases were generated
before running them. Candidate code identity (SHA-256 of sorted
`sha256sum` records for files under `checkout/extractpdf4j-core/src/main`):
`27fb32209d83389ab1b3b693a6ada580690a988d896bcc750a30369c3f444a09`.
The baseline commit is `be4e6b2342dc5c806a26883c6a49e0b21cf00859`.
The evaluated candidate source files correspond to this PR; the source hash
is computed before committing to avoid a self-referential commit ID.

| Dev family (documents) | Grounded records, baseline → candidate | Strict exact cells, baseline → candidate |
|---|---:|---:|
| Original (12) | 14/24 → 23/24 | 65/114 → 112/114 |
| Spatial (8) | 4/14 → 10/14 | 26/76 → 52/76 |
| Completion (6) | 10/10 → 10/10 | 61/62 → 61/62 |
| New semantic (4) | 0/6 → 6/6 | 0/30 → 30/30 |
| Combined (30) | 28/54 → 49/54 | 152/282 → 255/282 |

Combined grounded-record precision 28/28 (100%) → 49/49 (100%);
recall 51.85% → 90.74%. Strict exact-cell precision 152/153 (99.35%)
→ 255/256 (99.61%); recall 53.90% → 90.43%. These strict metrics
count observed claims, not all candidate records; unresolved records
reduce recall and must never count as matches. The unchanged legacy
metrics are also in every paired report.

* Unsupported observed assertions: 0/267 baseline, 0/459 candidate, a
  descriptive count on these source-annotated dev documents only.
* Grounded fields: 20/20 → 39/39 precision and 20/67 → 39/67 recall.
* Explicit association annotations: 10/10 precision, 10/13 recall
  on the four new cases; baseline has no verified association extension.
* Financial calculations: 8/8 independently annotated checks matched on
  the new cases, including the intentionally mismatched amounts. Across
  all four dev corpora 17 DERIVED comparisons independently recomputed,
  with zero invalid derived checks.
* Grounded bank transactions: 0/2 → 2/2 on the original bank case.
* Legacy document classification: 27/30 both; no independently annotated
  semantic page classifications yet. Unresolved assertion rate decreased
  from 251/518 to 81/540. The high support bin has only 19 confirmed out
  of 19 predictions; not a calibrated confidence model.
* Worst cases: supply-90 and supply-180 each miss 2 records and 12
  strict cells; lab misses one record and one cell (uncertain scientific
  notation deliberately unresolved); bank misses one cell despite both
  complete literal transaction records; nested inspection still has one
  exact cell error. Ground truth is not altered.

Full report files, with sample counts, per-document-type and rotation
metrics, confidence intervals, per-case failures, and resource diagnostics:
[original](phase4-reports/original-dev.json),
[spatial](phase4-reports/spatial-dev.json),
[completion](phase4-reports/completion-dev.json),
[new semantic](phase4-reports/semantic-dev.json),
[combined](phase4-reports/combined-dev.json).
Timing and RSS are local process measurements under concurrent benchmark
and regression loading; don't interpret wall-clock differences as
single-process production throughput.

Reproduce using the four committed generator scripts and the exact
manifest SHA-256s in the reports; compile the two probes against their
own separately built core classes/runtime dependencies. Use the paired
commands in the independent kit with `--split dev` rather than private
validation. Earlier dev manifests are unchanged; no frozen data was
accessed. Neither overall development recall reaches 95%, and independent
acceptance has not run.

Combined item-level descriptive 95% Wilson intervals for candidate grounded
record precision/recall: 92.73–100% / 80.09–95.98%. Exact cell precision/recall:
97.82–99.93% / 86.43–93.34%. Confidence intervals are descriptive, not evidence
that the population target is met. Local paired process diagnostics:
baseline/candidate p95 9.12/9.19 seconds, max child RSS 220,872/231,096 KiB.

## Follow-up to initial Phase 4

See [PHASE4_FOLLOWUP.md](PHASE4_FOLLOWUP.md) for subsequent measured changes.
The above report is retained as the historical initial Phase 4 comparison.
