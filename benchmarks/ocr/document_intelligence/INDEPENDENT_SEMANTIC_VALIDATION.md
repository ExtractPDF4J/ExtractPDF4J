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
