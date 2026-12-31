# Document intelligence: evaluation contract and review gate

**Phase 1 only; review required before production implementation.** This is
a stricter, complementary evaluation to the existing OCR/text/layout
benchmarks. It is not a replacement for their gates. No target is claimed to
have been reached. The current public OCR JSON schema remains version 1.

## 1. Exact measurement definitions

### Population and units

A **document** is the original file, including every page selected for this
evaluation. A case has a unique identifier, original-file SHA-256, rights
statement, independently assigned source-family identifier, annotated domain,
printed/handwritten/mixed content type and original rotation. Subgroups are
assigned from ground truth, never from extractor classification. The scorer
counts failed/missing documents against recall; a true-negative document
contributes false positives if the extractor emits records or tables. An empty
denominator is reported as null (not 100%). Unsupported output schemas and
invalid extraction outputs fail closed. All annotated metrics are exhaustive
within the declared case; do not silently omit failed cases or difficult rows.

A **business record** is one typed document-specific business event or item
observed in one or more source regions, e.g. an invoice charge, payment, bank
transaction, claim line, prescription medication or laboratory result. Each
record has a declared kind and the entire set of expected value roles. Current
v1 roles are the core enum/keys, with only the pre-existing `item` →
`description` alias. A predicted record matches one truth record iff kind,
complete role set, page per value and each canonical value match; no partial
record credit. For **grounded** matching, every value must additionally pass
the source audit and match the independently labelled source region (see
below). An observed amount is not a derived amount. Duplicate predictions
cannot match twice; one-to-one maximum-cardinality bipartite assignment.
False positives = emitted records minus matched; false negatives = truth
records minus matched. Precision = matches / emitted; recall = matches / truth.
Content-only record metrics are retained as diagnostic metrics, never as the
grounded acceptance target.

A **table cell exact match** is a cell in a one-to-one matched table on the
same page, with exact zero-based row/column index, row/column span, and text
after only NFC/whitespace normalization, with compatible source geometry.
Table identity requires source-box IoU >= 0.5; no content-based table
permutation. Within the paired table each cell is matched once. For grounded
source regions (and cells) the overlap relative to the smaller box must be
>= 0.5 and the area ratio <= 10. Empty structural cells count for exact cell
metrics; nonempty cells also undergo source-value audit. Merged-cell errors,
wrong row/column/span, duplicate cells, missing tables and false tables
reduce the relevant score. The table region, not a specific vendor template,
is the comparison unit.

### Normalization — fixed before frozen evaluation

- Text and exact cells: Unicode NFC; collapse whitespace runs to one space
  and trim edges. Preserve case, punctuation, digits, accents, sign and
  meaningful separators. No edit-distance tolerance, fuzzy replacement,
  OCR-character correction, or currency conversion.
- Business fields annotated as `decimal`: exact Decimal comparison using
  optional minus sign, digits, correctly grouped comma thousands separators,
  and optional decimal point. Numerically equivalent trailing decimal zeros
  are allowed. Malformed separators and other symbols are rejected; currency
  strings/codes are separate text semantics or literal annotated text. No
  rounding, tolerance, sign coercion, or missing-value imputation.
- Other values (dates, IDs, names, currencies, lab ranges): text exact-match
  normalization only. Label the legitimate observed formatting; do not
  change truth to match extraction.
- Classification comes from the annotated domain. Every field is linked to
  its source page and actual bounding region in rendered-page points (72
  points/inch, original top-left orientation).

### Grounding, derivation, and hallucination

An emitted **observed assertion** (each nonempty cell, field or record value)
must reference valid token indexes, original page/box, source text, method,
and confidence (0–100 engine-specific or explicitly -1 unknown; not a
calibrated probability). Legacy cells inherit page and table-kind method;
their evidence confidence is the minimum of referenced raw token
confidences for audit purposes. This does not create a calibrated probability
or alter the serialized legacy output.

The declared source envelope must contain the linked tokens (at least
half of every linked token's area). Exact source text must match
the referenced tokens; the emitted value must be a contiguous token phrase.
For independent grounding compare the bounding union of **that actual value
span**, not the encompassing physical table cell or label/value envelope,
against the labelled visible-source region. This is necessary because a
valid wide physical cell can be hundreds of times the glyph area; a
falsely claimed source box still fails containment. The independent
source observation must also contain the exact phrase. This metric
definition was refined on **dev fixtures only** before any frozen corpus was
available, and a wide-cell regression plus wrong-box negative test locks it.

A **derived assertion** is not an observed fact. An explicit
`origin: DERIVED`, `provenance: derived` and `derivation` object must give an
allowed operation and individual grounded input values with page, box,
source text, method and confidence, and verify the result with decimal
arithmetic. Supported v1 evaluator operations: sum, subtract and multiply
(two inputs for subtraction/multiplication). Input evidence cannot be reused,
currencies cannot be mixed, and a currency multiplication needs one
dimensionless factor. Derived confidence cannot exceed the minimum input
confidence. No observed amount may be changed to make a reconciliation pass.
Future operations (tax rounding, exchange, domain-specific arithmetic) need
an explicit contract and independent tests **before** freezing the corpus.
The baseline emits no such derived values.

A **hallucinated/unsupported assertion**, operationally for this gate, is a
nonempty asserted value which cannot be independently verified using its
source phrase and evidence, or an invalid/unlabelled derivation. Report
`bad_evidence` (missing/invalid provenance), `source_mismatch` (OCR/source
phrase or region does not support value) and `derived_invalid` separately.
This is a conservative *upper bound on unsupported claims*, not proof of a
generative hallucination: plain OCR misrecognition also fails the source
audit. A correctly transcribed value assigned to the wrong semantic role
is a semantic false positive even if the source phrase is real. Counts
are per emitted assertion (the same number may be represented in cell and
record). Nonempty unresolved values are illegal; explicit unresolved
values contain no value and count as missing for recall. **Zero observed
unsupported assertions is required, not merely zero detected inventions.**
Manual independent provenance review is still necessary to certify the
completeness of the truth and evaluate source/role ambiguity. Phase 1's
assertion audit covers selected fields, business-record values and nonempty
cells. Raw OCR tokens, alternate/recovery diagnostics and generic entity/
visual-artifact outputs outside those surfaces are not included in the
assertion denominator; auditing the latter and checking their domain-specific
evidence is a release requirement if they are presented as business assertions.

All truth observations must be exhaustively independently annotated. The
harness cannot prove that labels are complete or that an operator did not
inspect the frozen source. A steward must attest rights, annotation
completeness, independence and provenance before release decisions.

### Statistical reporting

For each domain, content type and rotation: document counts, record and
cell numerators/denominators, precision/recall, 95% Wilson descriptive
intervals on item counts and a reproducible 2,000-resample document-cluster
bootstrap interval. Wilson treats items as independent and can be too
narrow for correlated rows; clustered intervals can be degenerate in tiny
homogeneous samples. One-document groups report no cluster interval.
No confidence interval is offered when the denominator is zero. Report
worst case IDs and numeric counts only (no raw text). Field and unsupported
value rates are distinct diagnostics; report all failed cases. The 95%
target refers to point estimates, not a confidence-limit claim; adequate
sample support, independent review, coverage of difficult cases and no
material performance regression remain release gates.

## 2. Split governance and reproducible usage

- **Dev:** authored source and truth visible to engineers; used for tests and
  investigation. The included generator creates dev only. Do not claim
  independent performance from its results.
- **Validation:** independent source families and files, no repeated document
  SHA or family from dev; use for controlled comparison, not ad hoc tuning on
  the frozen set. Prior split catalog required.
- **Frozen:** independent evaluator/steward prepares and holds source and
  complete truth, commits their manifest hash before evaluating the
  implementation, and supplies a hash/family exclusion catalog covering
  dev + validation. No source/label access, tuning/debugging, or per-case
  transcription by development. Only aggregate metrics and opaque worst
  IDs/numeric counts may be returned. If a result informs future algorithm
  changes, that corpus can no longer qualify as unseen for the next claim;
  a new steward-held frozen corpus must be defined. No source data from
  users' uploaded receipts is committed.
- Never redefine metrics/normalization or revise ground truth for a failing
  frozen result. New metric versions require a reviewed specification and
  fresh independent evaluation. Never replace missing outputs by omitting
  them. The harness validates exact file hashes and split/family exclusion;
  it cannot independently guarantee family labeling or human blindness.

### Manifest format (version 1)

```json
{
  "version": 1,
  "split": "dev",
  "cases": [{
    "id": "opaque-id", "file": "original.pdf", "sha256": "...",
    "family_id": "independently-assigned-source-family",
    "rights": "document use authorisation",
    "document_type": "RECEIPT", "content": "printed", "rotation": 0,
    "fields": [], "records": [], "tables": [], "observations": []
  }]
}
```

All four lists must exist; empty lists state a complete negative
annotation for that target. Record example:
`{"kind":"RECEIPT_LINE","values":{"amount":{"page":1,"text":"19.50","type":"decimal","source_text":"19.50","box":[10,20,50,12]},"description":{...}}}`.
Fields include `key` plus the same value schema. Tables have page, box,
cells with row/column/rowSpan/columnSpan/text/box. Observations have
page/text/box and cover ALL observable factual phrases, not just valid
business records; this allows source verification separately from
semantic-role correctness. Blank cells do not emit a factual value.
All boxes `[x,y,width,height]` in original rendered-page points.

### Commands

From this directory, using a Java 17+ runtime, Python 3.10+, Pillow
and DejaVu fonts for the development generator:

```bash
python -m unittest discover -s . -v
python generate_dev.py --output /tmp/di-dev
python exclusion_catalog.py --dev /tmp/di-dev/manifest.json --output /tmp/di-dev-catalog.json
# Build the core with Maven in each revision; supply that revision's real
# dependency classpath (no other revision's ExtractPDF4J jar on it).
javac -cp "$CORE_CP" -d /tmp/di-probe DocumentIntelligenceProbe.java
OMP_THREAD_LIMIT=1 python evaluate.py /tmp/di-dev/manifest.json \
  --split dev --revision "$GIT_SHA" --output /tmp/di-dev-result.json \
  --command java -Xmx384m -cp "/tmp/di-probe:$CORE_CP" DocumentIntelligenceProbe
# Validation (no overlap with dev source families/files):
python evaluate.py /steward/validation/manifest.json --split validation \
  --excluded-catalog /tmp/di-dev-catalog.json --revision "$GIT_SHA" \
  --output /tmp/di-validation.json --command java -Xmx384m \
  -cp "/tmp/di-probe:$CORE_CP" DocumentIntelligenceProbe
# Steward only: append validation exclusion information, freeze manifest hash
# before running, keep source and truth away from the development agent.
python exclusion_catalog.py --dev /tmp/di-dev/manifest.json \
  --validation /steward/validation/manifest.json --output /steward/prior-splits.json
python evaluate.py /steward/frozen/manifest.json --split frozen \
  --manifest-sha "$PRECOMMITTED_MANIFEST_SHA" --excluded-catalog /steward/prior-splits.json \
  --revision "$GIT_SHA" --output /steward/aggregate-results.json \
  --command java -Xmx384m -cp "/tmp/di-probe:$CORE_CP" DocumentIntelligenceProbe
```

The adapter runs the actual default unified OCR Java parser at 150 DPI with
no synthetic token injection. The evaluator runs each document in a
separate process with bounded timeout; raw output lives in a temporary
directory and is deleted, even in development. Do not run the steward's
frozen corpus from an interactive development session. The harness uses
no neural model training or OCR reimplementation. A one-sample frozen
report can mechanically satisfy point metrics, so `acceptance_candidate`
is intentionally not a release gate or a claim of representative accuracy.

### API compatibility contract

`api-pr164.json` was captured using javap on the exact production sources
at PR #164 head 95990d9; snapshot covers public declarations and signatures
in the core namespace, including nested public types, not private/package
implementation. Future public methods/types may be added; removing or
changing a declaration/signature fails the check. This is conservative
(even a changed interface declaration needs review). It is a signature
check, not a complete binary link or behavioral compatibility proof.

```bash
python api_contract.py --classes ../../../extractpdf4j-core/target/classes \
  --snapshot api-pr164.json
```

Behavioral consumer checks additionally verify parser factories and enum
names, legacy mutable table and CSV/JSON output, OcrEngine request/word
constructors, default unified parser document/evidence access, schema v1
JSON and semantic export column names. Existing CI and legacy regression
tests remain intact.

### Phase 2 opt-in evidence projection

See [Phase 2 evidence contract and development audit](PHASE2_EVIDENCE.md).
The legacy evaluator and its frozen acceptance definitions are unchanged.

### Phase 3 opt-in spatial/layout reconstruction

See [Phase 3 implementation and paired development evaluation](PHASE3_SPATIAL.md).
The original frozen acceptance definitions and legacy default OCR are unchanged.

### Phase 3 completion and external validation
- [Advanced spatial and layout completion](PHASE3_COMPLETION.md) — connected merged/nested topology, local orientation, column reconstruction, evidence-linked semantics and page continuation.
- [Independent evaluator instructions](INDEPENDENT_SPATIAL_VALIDATION.md) — standalone validation kit, separate from frozen acceptance. External evaluator/corpus required.

## Phase 4: opt-in semantic intelligence

See [PHASE4_SEMANTIC.md](PHASE4_SEMANTIC.md) for architecture, API examples,
measured development results and limitations, and
[INDEPENDENT_SEMANTIC_VALIDATION.md](INDEPENDENT_SEMANTIC_VALIDATION.md)
for the executable independent evaluator protocol. The semantic engine does
not change the ordinary OCR/table outputs or previous strict opt-in result.

See [PHASE4_FOLLOWUP.md](PHASE4_FOLLOWUP.md) for the follow-up implementation,
33-document regression comparison, digital/mixed generator and guarded
record continuation plus confidence-dimension diagnostics.
