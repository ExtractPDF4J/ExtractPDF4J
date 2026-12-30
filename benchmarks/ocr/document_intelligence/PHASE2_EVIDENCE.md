# Phase 2 — evidence-first intelligence foundation

This is Phase 2 of [the approved architecture](ARCHITECTURE_REVIEW.md).
It is an **opt-in core API**, not an OCR replacement or a new parser mode.
The legacy `OcrDocument`, fields, semantic records, tables, CLI/service JSON
and extraction heuristics are unchanged. New code consumes the actual
selected unified OCR result; it does not rerun recognition when projecting it.

## Consumer contract (Java 17+)

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;
import com.extractpdf4j.intelligence.IntelligenceValue;

var parser = new IntelligentOcrParser("document.pdf");
var result = parser.parseIntelligence();
// Or: parser.parseDocument().intelligence(); parser.intelligence() (last parse).
for (var field : result.fields()) {
    if (field.value() instanceof IntelligenceValue.Observed actual) {
        System.out.println(field.key() + ": " + actual.observedText());
        System.out.println(actual.source()); // immutable original observations
    }
}
System.out.println(DocumentIntelligenceJson.export(result));
```

No template, filename, or vendor-specific selection is used. The strict
projection takes the existing candidates as hypotheses, not guaranteed
semantic assignments. A record's `complete()` means all *emitted candidate
roles* are resolved, **not** that required roles or complete records were
found, or that a ground-truth match exists.

### Evidence and graph

* `EvidenceCatalog.Ref(observationSetId,page,tokenIndex)` addresses the exact
  selected observation. SHA-256 namespace is a versioned, binary-encoded
  fingerprint of sorted page numbers, source and analysis geometry, raw text,
  DPI, engine, raw confidence, token metadata, and selected token-level
  observations. Page/order/token IDs are stable for identical evidence, not
  a physical file ID, persistent identity across changed OCR, or proof of
  content authenticity. No filename is used. Layout node IDs are scoped to
  the graph projection and can change when the layout changes.
* Catalog retains raw text, original rendered-page point box and optional
  polygon, upright analysis box (explicitly distinct), engine and method,
  raw confidence/scope/granularity, status, alternative token observations
  and page preparation summary. No synthetic coordinates for line substrings.
  Missing references and malformed observations cannot support a claim.
  Inconsistent/duplicate page identity is rejected rather than merged.
* Graph contains page, existing block, table, cell and nested-table nodes;
  edges record containment, unique existing reading order and explicit
  unambiguous nested ownership. Ties/missing references become issues.
  Structural nodes/edges are **layout hypotheses**, not factual values.
  New sections, competing layout hypotheses, direction detection and
  cross-page semantic relationships belong to subsequent phases.
* The catalog indexes **selected** observations. Legacy `legacyDocument()`
  retains page recovery attempts, MRZ retry, visual artifacts, validation
  warnings and original candidate values. Engine versions and complete
  transformation matrices are not exposed by all existing providers; this
  phase does not invent them. Native PDF observation providers and indexing
  alternate full-page attempts are later extensions.

### Assertions, uncertainty and typed normalization

| State | What can consumers trust? |
|---|---|
| OBSERVED | Exact contiguous NFC/whitespace-equivalent source phrase with validated unique token refs, original envelope overlap, exact UTF-16 substring ranges, raw source value, method and minimum raw engine confidence. Confidence is not calibrated. |
| DERIVED | Exact decimal result from explicit independently observed inputs, with operation and all inputs retained. No direct page/box is fabricated for a calculation. |
| UNRESOLVED | No normalized or asserted value; reason and optional `candidateNotAsserted` are diagnostic only. Empty structural cells are absent, not facts. |

Normalization is narrow and deliberate: NFC and whitespace folding for
text; ASCII signed decimal with optional conventional comma grouping and
dot fraction, exact BigDecimal (no rounding); uppercase explicit ISO
currency code or unknown currency on money (no symbol/locale guessing);
strict ISO date only; recognized currency code. Raw source retains original
spelling, digits, punctuation and spacing. Ambiguous local formats are not
repaired or inferred. Unknown currency prevents monetary calculations.
This grammar is not a general locale detector.

Provider score below 65, unknown score/scope, review flag, contradictory
reliable token observations, repeated matching source spans, unsupported
normalization, missing evidence, and ambiguous association cause
abstention. The raw score threshold is conservative, **not calibrated**.
Token-backed text still cannot prove the OCR read it correctly.

Existing candidate correction paths audited:

* The old numeric retry and currency-context associations are never
  promoted to asserted fields by the strict projection; the legacy value
  remains available for review.
* A recovered/combined value differing from the cited exact source phrase
  (including candidate normalization of running balances) is unresolved.
* Inline candidates must occupy a common horizontal band in upright
  analysis geometry when available; absent reliable upright geometry, a
  multi-line assembly is unresolved. This is a generic source invariant,
  not a rotation recovery implementation.
* Repeated conflicting values for the same page field role, legacy
  review-required candidates and records, and table issues/warnings cause
  abstention. Record extraction cannot bypass the same table warnings that
  withhold corresponding cell assertions.

### Explicit reconciliation (not automatic financial association)

`IntelligenceValue.derive(Operation.SUM|SUBTRACT|MULTIPLY, inputs)`
accepts only observed typed decimals, a single observation namespace and
distinct token references. Unknown or mixed currencies and mismatched
units abstain. Multiplication accepts at most one monetary operand,
dimensionless decimals otherwise. Sum supports 2–100 inputs; subtract
and multiply require exactly two. No rounding, conversion or inferred
subtotal. `Reconciliation.compare(observed, calculated)` returns
MATCH, MISMATCH or UNRESOLVED; it preserves both inputs, exposes exact
observed-minus-calculated difference where valid and never rewrites the
original total. Derived inputs must be disjoint from the comparison
total. The caller selects relevant operands; inferring line items, tax,
running balance or cross-page scope is later semantic work.

### JSON

New versioned schema **extractpdf4j.document-intelligence**, independent
of legacy JSON v1. Evidence catalog entries and graph IDs link each field,
cell or record value to observations. `normalized:null` on UNRESOLVED,
diagnostic candidate separate. Derived JSON from `exportValue` includes
operation and explicit observed inputs with complete evidence refs; when
communicating it alone, supply the relevant catalog as well. No source
coordinates or calibrated confidence are manufactured for derived values.

## Reproduce development-only audit

Use the exact `generate_dev.py`/manifest family from Phase 1, on a Java 17+
runtime with Tesseract and Pillow/DejaVu. `CORE_CP` must include the new
compiled core and its dependencies, not the old core jar.

```bash
python -m unittest discover -s . -v
python generate_dev.py --output /tmp/di-dev
javac -cp "$CORE_CP" -d /tmp/di-probe DocumentIntelligenceAuditProbe.java
OMP_THREAD_LIMIT=1 python audit_evidence.py /tmp/di-dev/manifest.json \
  --manifest-sha "$(sha256sum /tmp/di-dev/manifest.json | cut -d' ' -f1)" \
  --output /tmp/di-phase2-audit.json \
  --command java -Xmx1024m -cp "/tmp/di-probe:$CORE_CP" DocumentIntelligenceAuditProbe
```

Dual exports come from **one recognition pass**. The unchanged Phase 1
`score_case` scores legacy output, including missing and extra records/cells;
the new audit checks every asserted source span, its catalog reference,
source box, confidence and independently annotated visible text with the
unchanged evidence verifier. It additionally counts abstentions and
grounded complete candidate records using the same record definitions.
The source-support rate is **not** field or cell semantic precision;
the strict projection's complete-record metric excludes unresolved
candidate records from asserted predictions but keeps all ground truth
as the recall denominator. A missing document still prevents the audit
from succeeding. No frozen or validation data is accessed.
This is a development diagnostic, not a replacement for the original
frozen acceptance harness or the eventual full strict-cell matching adapter.


## Measured development results (not acceptance)

Runtime: Java 21.0.8 executing release-17 classes, Tesseract 5.5.0,
English, default unified OCR at 150 DPI; `OMP_THREAD_LIMIT=1`.
Manifest SHA-256: `59e4c25d66528fd78e2dea702ae84b0bd53db4577fc9fc6694922d696f017966`.
12 **previously used synthetic development documents**, not unfamiliar,
held-out, representative or frozen. Raw report: [phase2-dev-audit.json](phase2-dev-audit.json).
The report uses descriptive Wilson 95% intervals; the legacy report additionally retains document-cluster bootstrap intervals.

| Unchanged legacy acceptance-harness definitions | Phase 1 dev | Phase 2 dev |
|---|---:|---:|
| Grounded record precision | 14/16 (87.5%) | 14/16 (87.5%) |
| Grounded record recall | 14/24 (58.3%) | 14/24 (58.3%) |
| Exact cell precision | 82/90 (91.1%) | 82/90 (91.1%) |
| Exact cell recall | 82/114 (71.9%) | 82/114 (71.9%) |
| Unsupported factual assertions | 13/171 | 13/171 |
| Failed documents | 0/12 | 0/12 |

All legacy aggregate counts match the same Phase 1 audit **exactly**.
For the new opt-in strict projection, the separate source audit measured:

* 95/95 asserted values grounded in annotated visible source, zero counted
  unsupported among those assertions (Wilson 95% source-support interval
  96.1–100%). This does not prove zero hallucinations on unseen documents.
* 76 candidates abstained (29 fields, 31 nonempty cells and 16 record
  values); 2 structural blanks shown separately. No field candidate was
  asserted on this corpus: 29/29 were unresolved. This intentionally
  conservative foundation is not yet adequate as a general extractor.
* 12/12 complete asserted record candidates matched the independent ground
  truth (100% precision; Wilson 75.8–100%); only 12/24 expected records
  matched (50% recall; Wilson 31.4–68.6%). Four existing record candidates
  were incomplete. Missing candidates are not silently removed from recall.
* 57 cell strings asserted with supported evidence. The strict projection
  is not yet scored on exact cell coordinates/spans and is not credited
  with meeting the cell accuracy target. The existing exact-cell metrics
  above still apply to the unchanged legacy API.

The preceding diagnostic run observed 2 unsupported assertions: an
unoriented rotated page yielded a cross-line inline assembly, and a
table with warnings yielded a unit misread as a confident record value.
The general invariants rejecting cross-line inline spans and preventing
records from bypassing table warnings resolved these on the same dev set;
the precision/recall trade-off is included above. No correction of the
underlying OCR, frozen-set inspection or metric/ground-truth relaxation.

| Document type | n docs | Strict grounded record precision (95% CI) | Strict grounded record recall (95% CI) | Observed source support |
|---|---:|---|---|---|
| RECEIPT | 4 | 100.0% (2/2; 34.2–100.0%) | 25.0% (2/8; 7.1–59.1%) | 10/10 |
| INVOICE | 3 | 100.0% (6/6; 61.0–100.0%) | 75.0% (6/8; 40.9–92.9%) | 60/60 |
| MEDICAL_RECEIPT | 1 | 100.0% (2/2; 34.2–100.0%) | 100.0% (2/2; 34.2–100.0%) | 10/10 |
| BANK_STATEMENT | 1 | N/A | 0.0% (0/2; 0.0–65.8%) | 0/0 (N/A, no asserted values) |
| LAB_REPORT | 1 | N/A | 0.0% (0/2; 0.0–65.8%) | 0/0 (N/A, no asserted values) |
| INSURANCE_CLAIM | 1 | 100.0% (2/2; 34.2–100.0%) | 100.0% (2/2; 34.2–100.0%) | 15/15 |
| MEDICAL_RECORD | 1 | N/A | N/A | 0/0 (N/A, no asserted values) |

Worst recall cases: rotated receipt variants repair-1/-2/-3 (each 0/2);
rotated invoice-1 (0/2); bank (0/2); lab (0/2). Bank and lab withheld all
asserted values; this is a coverage failure, not proof of correct semantic
understanding. Negative medical-record case has no expected records and
no asserted records. Exact legacy per-type metrics and confidence intervals,
and strict per-case counts, are preserved in the raw report.

## Verification status

* Full Maven core suite: **600 tests, zero failures/errors/skips** before
  adding the parser projection no-rerun test. The separate targeted test
  run covers that addition.
* 16 Python audit/evaluator unit tests passed (Phase 1 tests retained).
* API contract: all 154 declarations and 997 signatures preserved.
* Frozen corpus untouched, no claim of ≥95% acceptance, no release/merge
  or deployment of this Phase 2 branch without approval.
* Next Phase 3 should prioritize rotation/upright geometry, warning-aware
  table topology and layout hypothesis reconstruction. Phase 4 must
  recover actual semantic fields/candidate association and retention of
  independently supported values; Phase 5 assembles document-level
  financial records and reconciliation.
