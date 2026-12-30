# Phase 3 — advanced spatial and layout completion

This increment builds on the original Phase 3 tree of PR #166
(`81ce8d86cba5a046db3a697a930a84434a5d0d74`, source tree
`f75936cdc2bec69cd5a41a79a78d8e501d00b5fc`). The exact baseline
source/POM/test blobs were verified before compilation. No frozen corpus
was available, inspected, or used for tuning.

## What's new (opt-in)

`new IntelligentOcrParser(path).advancedLayoutReconstruction(true).parseIntelligence()`
uses the existing OCR workflow and projects an immutable evidence-first
result. The default OCR mode remains unchanged; custom layout providers
retain their previous behavior. No vendor, filename, fixed page-format
or document-template rule is used.

* **Merged and nested ruled topology:** independent closed frames,
  connected internal rules and rectangular cell components. Disconnected
  child rules cannot create parent boundaries. A significant partial rule
  is ambiguous, not evidence of a missing border. Foreign/crossing or
  multiply assigned tokens reject the proposal. Existing primary table
  ownership is preserved; sparse closed child grids with at least three
  occupied slots retain unread slots as unresolved topology, not invented
  text. Nested children are graph topology, not extra
  primary cells/records. Direct parent cells are validated using actual
  geometry and token containment. Bounded cropped child analysis adds
  ruled and strongly supported borderless child hypotheses, including
  nested depth up to three (12 child grids/attempts).
* **Mixed page-region orientation:** reliable engine word order and
  locally consistent direction votes can recover a separated rotated
  block or coherent neighboring single-line engine blocks without rotating the whole page, changing source geometry, or
  re-recognizing/replacing text. Local lines have their own frame
  attribute. The graph deliberately does not claim cross-region reading
  order around rotated regions. Sparse, contradictory, overlapping and
  vertical-writing regions abstain.
* **Multi-column reconstruction:** sustained bilateral prose and shared
  whitespace gutters identify separate reading columns, with spanning
  heading/footer bands and recursive splitting. Form-like labels or
  numeric/table evidence do not authorize a prose cut. An unverified
  all-prose grid is suppressed only when an independent multi-column
  hypothesis accounts for its tokens and multiple spanning bands.
* **Semantic structure:** explicit, unique, source-backed labelled field
  association checks exact built-in aliases, value tokens, same-band
  geometry, intervening observations, confidence, contrary alternatives
  and validation issues. Multiple candidate labels, approximate aliases,
  unsupported normalization, recovery/provisional pages and failed
  validation remain unresolved. Number-labelled identifiers lacking a digit
  remain candidates (even if genuinely alphabetic); OCR letter/digit
  confusion is not silently corrected. Legacy correction paths are not promoted.
  Multi-row table header models associate unique leaf roles beneath
  observed group spans and use the existing domain-neutral semantic
  header vocabulary. No role is guessed from a number. Associations
  and results remain evidence-addressable; unresolved candidates are
  explicit. No legacy record is duplicated or replaced.
* **Cross-page structure:** adjacent last-to-first compatible tables,
  aligned physical columns, consistent observed identity and compatible
  data shape. Repeated headers are observed separately; no text or
  source boxes are copied between pages. Headerless inheritance requires
  both matching explicit document identifier and an observed
  continuation cue. Geometry/content-only candidates are explicitly
  possible, not asserted. Conflicting identifiers and nonadjacent
  pages stop linking; provisional pages cannot authorize a continuation.
* **Review and reconciliation:** `HEADER_FOR`, `LABEL_FOR` and
  `CONTINUES_TABLE` identify verified associations in the scoped
  evidence/geometry contract. `POSSIBLE_*` relationships are unresolved
  proposals, not factual values. A quantity × price mismatch creates a
  graph issue; the observed amount is retained unchanged. All assertions
  still go through the Phase 2 source-span and normalization checks.

The graph adds enum values and nodes/edges only in advanced mode. The
legacy JSON schema remains unchanged. New strict records for multi-row
and continuation tables use source-page cell evidence and explicit
cross-page header graph links, rather than inventing header tokens on
subsequent pages.

## Bounds and limitations

These are conservative deterministic methods, not a trained neural
layout transformer or general semantic system. Dark axis-aligned
closed frames with sufficiently resolved rules are supported; arbitrary
curves, partly visible frames, arbitrary-angle rotated regions, dense
overlapping content, deeply nested layouts beyond the budget and
genuinely ambiguous text are not guaranteed. Multi-column inference
requires sustained prose and gutters; complex forms and ambiguous
column graphs retain review flags. The strict layer does not infer
unknown currencies or non-ISO date formats. Cross-page relationships
are not a document-identity/authenticity guarantee; several distinct
documents can use the same identifier. Retain document-type context and
human review for high-impact processing. No promises of universal
merged/nested accuracy, 95% acceptance, zero hallucinations in general,
ABBYY parity, or independent real-world validation are made.

## Reproducible development comparison

The exact original Phase 3 baseline is built separately, without using
the candidate source/class directory. Both revisions use the same
opt-in advanced probe, Java, Tesseract, DPI (150), printed OCR config,
heap (1 GiB), Tesseract thread limit, and unchanged original record/cell
scorer and strict audit. The comparison process alternates revisions,
starts a fresh JVM for each case, has time/output limits, counts failed
documents against recall, and reports sample counts, intervals, resource
diagnostics, rotation, domain and worst cases.

Three development corpora:
* Original 12 cases: SHA-256 `59e4c25d66528fd78e2dea702ae84b0bd53db4577fc9fc6694922d696f017966`.
* Original eight spatial cases: SHA-256 `2f92a8dda086a2f09fd5e6bbc521c1874c58b152eb205bec9970dc1b2bf1a664`.
* Six completion cases: SHA-256 `62a36440927b89fe55a77863598c7138321c1f0a71bef876363aa57207c2ef6f`. This covers printed multi-row invoices, headerless continuation, incompatible document packets, nested/merged ruled topology, three-column prose and a rotated sidebar. It is original dev material, not independent validation.

The new strict exact-cell metric uses the original table-region and
cell matching functions. It counts an observed cell or explicitly empty
structural slot only. Unresolved nonempty content never becomes an
empty-string prediction. Separate optional topology metrics count
matching nested parent/cell geometry, verified adjacent continuation
links, column/orientation regions and consecutive column order. These
diagnostics do not replace the original acceptance definitions.

See [independent evaluator instructions](INDEPENDENT_SPATIAL_VALIDATION.md)
for running the paired comparison against an independently curated
validation corpus. The development and validation modes reject the
frozen split. The evaluator may receive developer reports, but the
developer must not see frozen documents, labels, or per-case debugging.

## Final measured results — 2026-12-31, development only

Candidate production source fingerprint:
`2b908b1d21dbd5a7fda891d9b431d40d2c2890195a15651a76fb6830d62fc221`.
Reproduce from the candidate checkout with
`find extractpdf4j-core/src/main/java -name '*.java' -type f -print0 | sort -z | xargs -0 sha256sum | sha256sum`.
Both revisions ran against the same committed manifest bytes. Three paired
runs were executed concurrently with the full regression suite on a shared
host: timings/peak RSS are diagnostic, not isolated latency comparisons.

| Metric | Original 12 (before → after) | Spatial 8 (before → after) | Completion 6 (before → after) |
|---|---:|---:|---:|
| Legacy grounded record precision | 20/22 → 20/22 | 11/11 → 11/11 | 4/4 → 4/4 |
| Legacy grounded record recall | 20/24 → 20/24 | 11/14 → 11/14 | 4/10 → 4/10 |
| Legacy exact-cell precision | 100/102 → 100/102 | 76/76 → 76/76 | 58/89 → 61/62 |
| Legacy exact-cell recall | 100/114 → 100/114 | 76/76 → 76/76 | 58/62 → 61/62 |
| Strict grounded complete-record precision | 14/14 → 14/14 | 4/4 → 4/4 | 4/4 → 10/10 |
| Strict grounded complete-record recall | 14/24 → 14/24 | 4/14 → 4/14 | 4/10 → 10/10 |
| Strict exact-cell precision | 65/65 → 65/65 | 26/26 → 26/26 | 58/71 → 61/62 |
| Strict exact-cell recall | 65/114 → 65/114 | 26/76 → 26/76 | 58/62 → 61/62 |
| Unsupported strict assertions | 0/105 → 0/114 | 0/40 → 0/43 | 0/74 → 0/107 |
| Unsupported legacy values | 5/202 → 5/202 | 2/135 → 2/135 | 1/98 → 1/84 |

Completion-specific diagnostics: verified continuations 0/1 → 1/1;
nested table 0/1 → 1/1; nested exact cells 0/4 → 3/4;
annotated orientation/column regions 0/4 → 4/4; consecutive column order
0/2 → 2/2. The missing nested numeral has no OCR observation; the
algorithm recovers geometry but does not manufacture the numeral.
A letter-only OCR invoice-number misread found during development remains
unresolved. No acceptance metric or truth annotation was changed.

All 26 dev documents combined (micro counts, not independent documents):
strict grounded record precision 28/28 (100%), recall 28/48 (58.3%);
strict exact cells precision 152/153 (99.3%), recall 152/252 (60.3%);
0 unsupported strict assertions / 264 asserted values. Legacy grounded
record precision 35/37 (94.6%), recall 35/48 (72.9%); legacy exact-cell
precision 237/240 (98.8%), recall 237/252 (94.0%); 8 unsupported
legacy values / 421 predictions. Strict unsupported assertions are
not guaranteed zero outside this synthetic dev corpus. Confidence
intervals, denominators, per-type/rotation, failed cases and resource
diagnostics are preserved in the raw reports:
[original](phase3-completion-original-dev-report.json),
[spatial](phase3-completion-spatial-dev-report.json),
[completion](phase3-completion-new-dev-report.json).

Worst strict recall cases include bank, invoice-1, lab, repair-1,
design-sparse, stock-sparse and rotated supply invoices: strict
abstention still frequently prevents complete records and cells.
Priorities remain stronger source recognition, evidence-qualified
semantic association on these document types, then independent
validation. No 95% frozen acceptance target is established.
The evaluator kit is ready; an independent reviewer must provide a
rights-cleared validation corpus and execute it before certification.

Local regression: 626 Java tests, 26 Python tests; no failures.
All three API snapshots preserved: 997, 1230 and 1255 public signatures.
The initial Phase 3 API snapshot verifies 190 public declarations.
