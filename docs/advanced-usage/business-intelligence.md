# Evidence-based business intelligence

Use unified OCR for PDF/PNG/JPEG recognition and select strict projections
when a workflow needs source-grounded fields, exact table cells, financial
records or claims. The 2.4.0 candidate adds these APIs alongside legacy
`parse()`, `OcrDocumentJson.export()` and existing modes.

## Java: one recognition pass, separate projections

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocument;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;

OcrDocument doc = new IntelligentOcrParser("claim.pdf")
        .pages("all").dpi(150).language("eng")
        .advancedLayoutReconstruction(true)
        .parseDocument();

String strict = DocumentIntelligenceJson.export(doc.intelligence());
String semantic = DocumentIntelligenceJson.export(doc.semanticIntelligence());
String business = DocumentIntelligenceJson.export(doc.businessIntelligence());
```

Use a fresh parser for each input. Source points refer to the original page
with top-left origin, not the rectified analysis orientation. The projections
do not rerun OCR, change original observations or perform external inference.
Enable advanced layout before recognition to use the optional verified
spatial reconstruction; custom layout engines retain their existing behavior.

| Projection | What it adds |
|---|---|
| `DocumentIntelligenceResult` | Immutable evidence catalog, structural graph, grounded field/cell/record claims. |
| `SemanticDocumentResult` | Sections, verified label/header associations, record continuations and logical records, open-schema attributes, separate confidence assessments and reconciliation checks. |
| `BusinessDocumentResult` | Business scopes, claim expenses, invoice/receipt items, bank transactions, record fragments and origins, claim/receipt and duplicate-review links, signed financial checks. |

The business projection uses the preceding semantic projection as its source.

## Value states

- `OBSERVED`: exact source text, normalized form where provable, and source
  locations/observations, method and recognition confidence. Resolve
  observation references against the same catalog. Normalization does not
  repair digits, infer missing currency, or replace original literals.
- `DERIVED`: explicitly calculated result with inputs and evidence; it is
  not a value observed on the document.
- `UNRESOLVED`: no supported value asserted; reason and relevant candidate
  evidence may be available. A structural empty cell is not a factual value.

Source evidence is necessary, not sufficient for correctness. Recognition
can misread source text and a verified label association can still be wrong.
Confidence dimensions and heuristic association scores are not calibrated
probabilities of real-world accuracy. Review inconsistencies and abstentions.

## Financial records and reconciliation

The library attempts to link source-grounded fragments using compatible
identity, headers, continuation cues and currency. Signed amounts, debit/
credit reversals, cumulative insurance benefits, other-payer components and
carried balances may be reconciled using exact decimal arithmetic where
operands are supported. Check status explicitly: RECONCILED, MISMATCH, NOT_APPLICABLE or
INSUFFICIENT_EVIDENCE. Never replace a source amount with a number that
makes a balance work. Missing operands, unknown currency, conflicting
identities and ambiguous associations require review.

A possible duplicate or supporting-document link is a review candidate, not
a determination of fraud, claim eligibility, medical facts or reimbursement.

## Standalone service: business JSON

```bash
curl --fail-with-body -F file=@fictional-claim.pdf -F dpi=150 \
  -F format=business http://localhost:8080/api/extract/document
```

The versioned `schemaVersion: 1` business envelope includes `source` (strict
and semantic projections with shared evidence), `scopes`, `records`,
`links`, `checks`, `issues`, `requiresReview` and `confidenceMeaning`.
Ordinary `format=json` remains the legacy document OCR schema; legacy
`POST /api/extract` and the CLI are unchanged. Use the
[enterprise service guide](enterprise-service.md) for authentication,
resource settings, deadlines and deployment limits.

## Verification boundaries

See [benchmarks and validation](../benchmarks.md) for measured development
results, known difficult scans and handwriting, and independent evaluator
requirements. The new APIs are implemented, not a proof of general
unfamiliar-document accuracy or zero hallucinations on unseen data.
