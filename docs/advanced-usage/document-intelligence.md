# Document intelligence use cases

The [2.4.0 source candidate](../release-status.md) exposes one user-facing
OCR mode for full-document recognition. Its output is observed text, inferred
layout and source-linked candidates—not an authoritative record. Select
`IntelligentOcrParser` locally, `--mode OCR` in the CLI or OCR in the demo.

## What can be extracted?

| Target document | Examples of supported candidate extraction | Review before accepting |
|---|---|---|
| Australian GP receipt | Provider/patient labels, invoice or receipt reference, date, charges, observed tax/total; claim-related labels when recognised | Provider vs patient association, exact item numbers, AUD, eligible and paid amounts; missing fields must stay missing. |
| New Zealand GP receipt | Practice and patient labels, receipt/date/amount, same-currency arithmetic | NZD, exact GST fields where present, subsidy/private charge allocation, provider identity, dates. Never infer a tax rate or ID. |
| Insurance claim and attachments | Claim/policy identifiers, claimant/provider labels, supported claim line records, eligible amount and contribution candidates | Link attachments to the right claim, detect conflicts across pages, reconcile only observed amounts, review handwritten values and signatures. |
| Medical records and prescriptions | Supported label and table patterns for medication/dose/frequency/route/duration and lab result/unit/reference-range | Match the correct patient, retain raw units, decimal and negative signs; require clinical review. No diagnosis, prescribing or authentication. |
| Financial statements and invoices | Invoice number, amounts, tax/discount/shipping, ledger and invoice line records; some multi-page continuation candidates | Date locale, debit/credit sign, currency, opening/closing balance, linked rows, merged cells; do not assume a locale or currency. |
| Certificates and application forms | Recognised full text, key/value candidates, reading-order blocks, optional checkbox/signature/stamp candidates | Missing text layer, skew, uneven light, mixed scripts, stamps and handwritten additions; verify reading order and no-text warnings. |
| Enterprise batches | Bounded parallel processing, per-document failure handling, source JSON and review evidence | Admission, data protection, backpressure, memory, latency, sustained workload, model provenance and independent security gates. |

These are realistic evaluation scenarios, not an assertion that every field or
document layout is recognised. Use fictional or explicitly rights-cleared,
de-identified documents. AU/NZ tax, claim and medical rules require independent
domain ground truth; the library compares observed data, rather than deciding
eligibility, treating patients or verifying authenticity.

## Evidence-first business intelligence

Use the [strict business projection](business-intelligence.md) for claims, expenses, invoices, receipts and signed bank transactions. It retains original record fragments, source-linked values and reconciliation checks; ambiguous values remain unresolved. Automatic reimbursement, eligibility and fraud decisions are not provided.

## Local document extraction

For privacy-sensitive workflows, build the source candidate in a trusted
environment, install appropriate OCR models, and run locally. Example with a
fictional receipt:

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \\
  receipt.png --mode OCR --ocr-language eng --require-fields total \\
  --out receipt.json
```

Export field and record candidates for review (not just detected table cells):

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \\
  receipt.png --mode OCR --document-fields --format xlsx --out fields.xlsx
```

The optional OCR providers can process mixed or handwritten content when the
required local adapter and model have been configured. See
[OCR engines and review](ocr-engines.md) for PaddleOCR, TrOCR, routing, neural
layout/table and multimodal setup, licensing and runtime limitations.

## Validation and human review

- Keep the original document securely; preserve observed text and source boxes.
- Review candidate values, ambiguous associations, low/unknown confidence and
  conflicts. Provider confidence is not a calibrated probability.
- Do not replace source observations with a model guess. Review-only learned
  and neural suggestions remain separate; missing values remain missing.
- Verify selected field/record outputs against independent, human-reviewed
  annotations. Retain corrections separately; the native training utilities
  and calibration tools require disjoint training/holdout documents and manual
  validation before choosing a candidate.
- Use the [local review workflow](unified-ocr.md#batch-and-review) and
  [benchmark methodology](../benchmarks.md) to evaluate a document family.

The [public demo](../live-demo.md) intentionally has limited memory and
does not enable optional neural workers. Use only non-sensitive synthetic
documents there.
