# Phase 5 — insurance and financial document intelligence

Status: engineering implementation and developer checks completed for the
bounded capabilities below. Independent real-world validation and frozen
acceptance are **pending**. Baseline is merged PR 167 at
`a17701752e9e30b64dd9fa47b417f7da2d7de10f`.

## API and behavior

```java
var document = new IntelligentOcrParser(path)
    .dpi(150).advancedLayoutReconstruction(true).parseDocument();
var business = document.businessIntelligence();
String json = DocumentIntelligenceJson.export(business);
```

Also available as `document.semanticIntelligence().businessIntelligence()`;
the original semantic projection is retained through `business.source()`.
JSON schema version 1 nests the complete previous projection in `source`
with its observation catalog. All new observed claims have source page,
bounding box, text, method, raw confidence, source pieces, proof references
and independent header/label references. Derived decimal amounts are separate
with original operand claim IDs, currency and evidence. Raw confidence is not
a calibrated probability. No OCR engine, template, vendor/filename rule,
paid model or external service is added. Existing CLI and HTTP output modes
are unchanged; this is an opt-in Java API, not yet a web demo feature.

| Capability | Developer evidence |
|---|---|
| Insurance and benefit semantics | Separate claimed charge, eligible charge, insurer benefit, patient share, deductible, copay, coinsurance and noncovered roles; exact observed headings/labels/column headers |
| Medical receipts and invoices | Explicit document scope, metadata, item records, line and aggregate arithmetic |
| Bank statements | Signed amounts or explicit debit/credit, exact running balances, opening/closing checks; absent amount is never zero |
| Multi-page records | Reuse Phase 4 verified header inheritance and logical chains, preserve each origin and avoid duplicate fragments |
| Mixed claim packets | Unique explicit receipt/invoice or claim reference; conflicting or multiple candidate identities abstain |
| Duplicate review | Only matching explicit provider and bill ID; never delete records or label fraud |
| Claim financial reconciliation | Eligibility is not actual reimbursement; retained mismatches; explicit matching currencies for supporting-document charge comparison, not coverage or payment decisions |
| Safety | Missing/uncertain evidence is unresolved; no true value inferred from arithmetic; ambiguous document scope and incomplete aggregate coverage abstain |

Phase 4 previously treated eligible amount as a fallback for reimbursement
in a financial check; removed that semantic error without changing API.
Money normalization now accepts an explicitly printed leading plus; raw
text retains the sign. A signed header is necessary for direction; an
ordinary Amount column is not direction evidence. No cross-page totals
are calculated just because the pages have similar layouts.

## Reproducible developer results

[Machine-readable report](phase5-dev-results.json) contains per-case and
per-document-type counts, Wilson 95% item intervals and document-cluster
bootstrap intervals when more than one document exists. The six original
fictional developer PDFs (eight pages) have a committed manifest SHA-256:
`9c9d1ecb2921538be0bab7f1e3630363e24bfe439bf27368f1aaa1d9d07b979f`.
Input families and documents are excluded from future validation.
Both revisions used the same PDFs and parser configuration.

| Metric | Merged Phase 4 | Phase 5 |
|---|---:|---:|
| Domain business record precision | 6/10 (60.00%) | 14/14 (100%) |
| Domain business record recall | 6/14 (42.86%) | 14/14 (100%) |
| Exact cell precision | 72/72 (100%) | 72/72 (100%) |
| Exact cell recall | 72/72 (100%) | 72/72 (100%) |
| Explicit domain field precision | 27/27 (100%) | 36/36 (100%) |
| Explicit domain field recall | 27/37 (72.97%) | 36/37 (97.30%) |
| Unsupported domain observed assertions | 0/51 | 0/84 |
| Independent arithmetic checks invalid | not compared | 0/21 |
| Link evidence invalid | not compared | 0/2 |
| Page scope exact | not compared | 8/8 |

This supplementary domain benchmark is not the original frozen record metric.
It requires an exact role set, exact source text (NFC/whitespace only), source
page, region and independently verified evidence; no denominator was weakened.
The original strict cell scorer is reused unchanged. A repeated observed
record role is conservatively unmatched by this page-local scorer; use
the existing Phase 4 logical-chain metric separately. Review all domain
and source assertions in independent evaluation, not just the new claims.

Worst case: invoice number label had only 68.476425 raw OCR confidence in
the fixture; its association remains unresolved. This is a miss, not a
hallucinated or force-fit identifier. Claim mismatch (121 observed vs 120
derived) remains unchanged and is flagged by two checks. Benefits and
claim pages previously missed new benefit/eligibility roles, signed-account
rows were unrecognized, and the mixed receipt packet had no complete Phase
4 records. The new projection addresses those classes generically.

Regression: **681 Java tests passed**, 0 failures, 0 errors, 0 skipped
(661 core, 10 CLI, 8 service, 2 example; includes 13 new Phase 5 tests).
**36 Python tests passed** including two new evaluator checks. Local service
tests required explicit Mockito javaagent because VM self-attachment is
blocked in the sandbox; no test was changed or skipped. API diff against the
merged Phase 4 compiled classes preserved **219 public declarations and
1,478 signatures**.

## Reproduce

Use Java 21 and the repository Maven configuration; build baseline and
candidate in different worktrees. Obtain each runtime dependency classpath,
add its compiled classes, and compile the appropriate probe separately.
Set BASELINE_CP and CANDIDATE_CP to the respective full runtime classpaths.

```bash
mvn test
# In a restricted VM, use -DargLine="-javaagent:/path/to/mockito-core.jar".
python -m unittest discover -s benchmarks/ocr/document_intelligence
cd benchmarks/ocr/document_intelligence
python generate_business_dev.py /tmp/phase5-dev
mkdir -p /tmp/p5-base-probe /tmp/p5-new-probe /tmp/p5-base /tmp/p5-new
javac -cp "$BASELINE_CP" -d /tmp/p5-base-probe DocumentIntelligenceSemanticProbe.java
javac -cp "$CANDIDATE_CP" -d /tmp/p5-new-probe DocumentIntelligenceBusinessProbe.java
for f in /tmp/phase5-dev/*.pdf; do
  n=$(basename "$f" .pdf)
  java -cp "/tmp/p5-base-probe:$BASELINE_CP" DocumentIntelligenceSemanticProbe "$f" "/tmp/p5-base/$n-legacy.json" "/tmp/p5-base/$n.json"
  java -cp "/tmp/p5-new-probe:$CANDIDATE_CP" DocumentIntelligenceBusinessProbe "$f" "/tmp/p5-new/$n.json"
done
python evaluate_business.py /tmp/phase5-dev/manifest.json \
  --manifest-sha 9c9d1ecb2921538be0bab7f1e3630363e24bfe439bf27368f1aaa1d9d07b979f \
  --baseline /tmp/p5-base --candidate /tmp/p5-new --output /tmp/phase5-report.json
python api_contract.py --classes "$BASELINE_CLASSES" --snapshot /tmp/p5-api.json --capture
python api_contract.py --classes "$CANDIDATE_CLASSES" --snapshot /tmp/p5-api.json
```

Digest is specific to the generator/dependencies used; on an alternate
ReportLab/Pillow build, prerecord the newly generated development digest
before extraction and report the difference, never replace the committed
measurement. No frozen corpus was viewed.

## Remaining risks / not completed

The corpus is small and fictional; six documents cannot establish 95%
generalization. Digital PDFs traverse OCR in the probe, but independent
scans/handwriting, poor photos, medical codes, highly nested insurance
benefits, multiple claims on one page, unmarked continuation, unsupported
currency formats, and document families outside this vocabulary remain
unverified. Signed-amount bank cross-page balances beyond Phase 4 verified
continuations are not newly implemented. Full domain-label calibration,
independent ABBYY comparison, external security audit and production-scale
performance are separate pending work. The new packet relation does not
adjudicate claims, prove identity/entitlement, or detect fraud. Do not
make acceptance or production claims based on this dev report.

See [INDEPENDENT_BUSINESS_VALIDATION.md](INDEPENDENT_BUSINESS_VALIDATION.md).
