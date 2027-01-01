# Independent evaluator — Phase 5 insurance and financial intelligence

**Pending**: no independent rights-cleared corpus is available to the
implementer. Follow the isolation and rights/privacy protocol in
[INDEPENDENT_SEMANTIC_VALIDATION.md](INDEPENDENT_SEMANTIC_VALIDATION.md) and
[INDEPENDENT_SPATIAL_VALIDATION.md](INDEPENDENT_SPATIAL_VALIDATION.md).

1. Appoint independent evaluators and create distinct validation and frozen
   acceptance datasets with rights-cleared, de-identified documents; avoid
   private data uploads or GitHub artifacts. Exclude all seen samples,
   near-duplicates and related issuer/layout families. Start with the strict
   cumulative [phase5-validation-exclusions.json](phase5-validation-exclusions.json):
   68 document digests, 61 families, and append all private development
   families. Split by family, not by a random page.
2. Include real AU/NZ and other-country medical receipts and claims, benefits
   statements, bank and card statements, invoices, partial reimbursements,
   mixed packets, legitimate duplicate identifiers, negatives, ambiguous
   associations, conflicting currencies/amounts, multiple line items,
   nested tables, rotated photos, handwriting, and digital/scan PDFs.
   Two independent annotators and adjudicator produce exhaustive source
   page-coordinate truth before running either revision. Register sample
   counts, target definitions, manifest digest, revisions, engine version,
   resource limits and environment before viewing outputs.
3. Keep the original Phase 1 business-record and cell metrics and
   hallucination definition unchanged; include the Phase 4 logical and
   confidence diagnostics. Separately annotate the Phase 5 domain schema:
   scopes (page/kind); complete record kinds CLAIM_EXPENSE, INVOICE_ITEM,
   RECEIPT_ITEM, BANK_TRANSACTION; canonical roles and their exact printed
   source text, page and boxes, and complete fields/tables/observations.
   Use signed money literal as text in the supplementary record truth
   so the plus sign is not discarded by the old decimal grammar.
   Include eligible and paid as distinct roles even if values coincide.
   Annotate absent roles as absent, never zero; annotate true negatives.
   Separately record logical fragments and repeated role observations,
   expected claim/receipt references and duplicate-review candidates,
   expected arithmetic input/target/currency, exact result or abstention.
4. Build baseline and candidate independently using the reproducibility
   commands in [PHASE5_BUSINESS_INTELLIGENCE.md](PHASE5_BUSINESS_INTELLIGENCE.md)
   but the validation PDFs and their already-committed SHA. Generate JSON
   into private folders. Execute:

```bash
python evaluate_business.py /private/validation/manifest.json \
  --split validation --manifest-sha "$PREREGISTERED_SHA" \
  --exclusion-catalog /private/cumulative-exclusions.json \
  --baseline /private/phase4-json --candidate /private/phase5-json \
  --output /private/paired-business-report.json
```

The diagnostic accepts dev/validation only, not frozen. Validation manifest
uses the existing v1 fields including content and rotation; add scopes as
above. Never set a frozen split to dev or validation. Input/output failure
must be recorded, not dropped: a failed document contributes all expected
records and cells as misses. The comparison command fails closed if outputs
are absent or malformed; record those failures and rerun if infrastructure
can be corrected without changing a model or annotation. A successful run
alone is not the complete validation: independently audit all new
label/header meanings and cross-page links, source references, derived
amounts and both legacy and new observed assertions. Link evidence audit
checks references, not correctness of claim linkage. For cross-page repeats
use the Phase 4 logical scorer plus exhaustive independent domain review.

5. Report micro and per-type precision and recall, denominators, Wilson
   intervals and document-cluster confidence intervals, worst cases (opaque
   identifiers), abstentions, wrong semantic associations, source-unsupported
   values and invalid derived outputs. Report packet, page, and record counts,
   scanned vs digital results, and subgroup metrics. Do not equate zero
   hallucinations in a small sample to a guarantee. Preserve original target:
   **business-record and exact cell precision AND recall each >=95% and zero
   hallucinated values on the frozen unseen corpus**. Never tune/debug using
   frozen documents or reveal their identities/contents to development.
   An independent evaluator alone runs frozen acceptance, using the original
   evaluator and the registered supplementary domain annotations, and reports
   only approved aggregate results. If a gate fails, the evaluator reports
   failed—not a modified metric or weakened ground truth.
