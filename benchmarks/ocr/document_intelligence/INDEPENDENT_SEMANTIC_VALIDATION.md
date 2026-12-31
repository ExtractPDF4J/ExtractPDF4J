# Independent evaluator kit — Phase 4 semantic intelligence

**Independent validation and frozen acceptance are outstanding.** This kit
does not access the acceptance corpus. Follow the rights, split isolation,
two-annotator/adjudication, source-family and privacy requirements in
[INDEPENDENT_SPATIAL_VALIDATION.md](INDEPENDENT_SPATIAL_VALIDATION.md). Use
real unfamiliar documents, including negative controls, mixed packets,
partial evidence, different countries/currencies, lab notation, rotated
scans, handwriting and digital PDFs. Pre-register material, exhaustive
annotation and metrics before seeing results. Do not send private documents
or annotations to GitHub.

## Ground truth

Use the unchanged version-1 manifest (see [README.md](README.md)); use
`split: "validation"`. Record roles and normalization remain unchanged.
Examples of role sets, never guessed fields:

* INVOICE_LINE: description, quantity, unit_price, amount (when actually present).
* RECEIPT_LINE: description, amount; quantities and unit prices when visible.
* BANK_TRANSACTION: date, description, debit/credit and balance as actually
  displayed; do not fill missing debit or credit with zero.
* MEDICAL/INSURANCE and laboratory records: use the existing documented
  record kinds and their printed fields, never infer diagnosis or payment.
* Unknown forms: annotate observable fields and cells even if no record type
  can be assigned. Annotate true negatives with empty lists.

For semantic diagnostics additionally annotate exhaustive lists per case
(include empty lists for explicitly annotated negative examples; omit a list
only when that metric is not annotated):

* `association_truth`: `page, key, label_box, value_box`. Both regions are
  source-page coordinates; label region includes all printed words.
* `page_type_truth`: `page, type` (existing OcrDocument.Type enumeration).
  Packet-level type remains the original document-level classification
  target; page contexts are scored separately.
* `reconciliation_truth`: `page, operation, target_role, target_text,
  target_box, status`; for RECONCILED/MISMATCH add exact decimal string
  `derived` and observed ISO `currency`. Include an expected
  INSUFFICIENT_EVIDENCE check if a printed target lacks the requisite inputs.
  Never annotate an invented currency or intermediate value as observed.
* `record_continuation_truth`: `from_page, to_page, roles`; adjacent pages,
  mapping each canonical role to a list of original-page value truth objects
  (page, box, text, source_text, type). Include both printed record identifiers
  when repeated. Annotate only exhaustive explicit record-fragment cases; use
  an empty list for annotated negative cases. This supplementary diagnostic
  does not replace complete primary record truth. The audit rejects missing,
  fabricated, conflicting or ungrounded role references.
* `continuations` and other topology annotations use the existing Phase 3
  contract, with adjacent original-page region pairs; do not connect
  unrelated invoices in a packet.

An explicit source mismatch is not corrected. A derived amount is separate
from the target and must recompute exactly from distinct observed input
claims, with explicit currency support. The scorer audits this independently
even when no reconciliation expectation is provided. The association score
is a heuristic, not a probability; reliability bins report empirical
field-match frequencies, not claimed calibration. Separate confidence dimensions are audited for evidence IDs, raw OCR values,
and valid score scope, not calibration. No expectation for a
missing optional annotation is silently manufactured. Full primary
record and cell truth and source observations remain mandatory.

## Executable protocol

Build exact revisions as in the Phase 3 kit. Baseline commit:
`be4e6b2342dc5c806a26883c6a49e0b21cf00859`. Use separate runtime
classpaths and output folders; compile DocumentIntelligenceSpatialProbe.java
against baseline and DocumentIntelligenceSemanticProbe.java against
the candidate. To compare against the previous Phase 4 revision, compile
the semantic probe on both revisions and pass `--baseline-semantic`.
Use identical DPI (150), JVM, Tesseract, environment and
input corpus. The semantic probe leaves legacy JSON unchanged.

```bash
python -m unittest discover -s . -v
# Add any additional development families to the checked-in exclusions first.
python evaluate_semantic.py /private/validation/manifest.json \
  --manifest-sha "$PRECOMMITTED_MANIFEST_SHA" --split validation \
  --exclusion-catalog /private/complete-exclusions.json \
  --baseline-cp "$BASELINE_CP" --candidate-cp "$CANDIDATE_CP" \
  --baseline-revision "$BASELINE_SHA" --candidate-revision "$CANDIDATE_SHA" \
  --output /private/paired-semantic-report.json
```

The exclusion catalog [phase4-validation-exclusions.json](phase4-validation-exclusions.json)
includes all five known generated dev manifests (33 files, 26 families).
Add all previously seen private samples and related families outside this
repository. Hashes alone cannot prove family independence. The runner accepts
only dev or validation splits, requires a precommitted manifest hash, counts
failed documents as missed truth and returns numeric diagnostics/opaque
case ordinals on private validation. It retains previous scorers and reports
additional per-type and per-rotation sample counts, Wilson intervals,
document-cluster bootstrap intervals, and worst-case counts. Do not claim
zero population hallucination from a zero count in a small sample. A separate
independent frozen acceptance run is required; this diagnostic runner is not
the acceptance evaluator.

## Gap-closure extensions (same Phase 4 protocol)

Use [phase4-gap-validation-exclusions.json](phase4-gap-validation-exclusions.json)
instead of the earlier catalog. It is a strict superset, including the
calibration-only development families. Annotation extensions:

* `open_schema_truth`: exhaustive literal unfamiliar label/value pairs
  (`page, label, value`, each value includes source page, box and exact text).
  Include negative controls such as duplicate labels and conflicting values.
  No canonical semantic key is guessed when unfamiliar vocabulary is observed.
* `logical_record_truth`: complete chains, with `from_page, to_page, roles`
  (same exact per-role source objects as adjacent continuation truth, spanning
  any number of pages). Include partial/missing/conflicting chain controls and
  ground truth for each adjacent edge as well. Full business record truth
  still includes cross-page records. The supplementary business-record metric
  matches local and logical record predictions one-to-one against that same
  original denominator; the previous page-local strict metric is retained.
* `entity_truth`: exhaustive `page, kind, text, box` for format candidates
  (DATE, CURRENCY_AMOUNT, EMAIL, URL, PHONE, IBAN). Do not assert true identity
  from formatting. Also exhaustively label fields, cells, semantic roles,
  correct/incorrect associations and explicitly linked records.
* For calibration, preregister a separately labelled rights-cleared calibration
  family set, and a disjoint assessment family set. Use the same fixed
  SHA-256 family partition rule (first byte modulo 3 == 0 is assessment);
  ensure at least two fit families per stratum and at least 20 assessment
  labelled predictions across two families per dimension. Include positive
  and negative outcomes with a wide range of scores, rotations, handwritten
  and digital/scan cases; count and describe abstentions separately. The
  developer-calibration runner intentionally rejects validation and frozen
  manifests. On the independent evaluator's own machine, map opaque case
  ordinals to manifest family IDs and use `SemanticCalibration.fit(...,10,2)`
  on labelled fit predictions only and `Model.evaluate(...)` on disjoint
  assessment families; use fixed raw score bands, minimum 95% coverage of
  annotated predictions and ECE <= 0.05 for each dimension, report Brier
  and matched-sample raw Brier (where a raw score exists). No calibration
  estimate for unrepresented strata. Never silently turn a calibrated
  probability into an observed value or trust it as evidence.
* Do not use independent validation or frozen acceptance inputs to debug,
  tune or choose thresholds. Keep developer reports visibly separate. Report
  per-document-type sample counts, complete denominators, descriptive 95%
  intervals, worst-case counts, unresolved values, and exact source audit.
  Only the independent frozen acceptance evaluator may assess the ultimate
  95% precision/recall, zero hallucination target.
