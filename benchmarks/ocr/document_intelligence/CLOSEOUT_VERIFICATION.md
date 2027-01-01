# Phase 5 engineering closeout and evaluator handover

## Audit and status

Starting revision: `76547c66f27ba50adacc8bec5bfc3910dae00a80` (PR 168).
Existing Phase 5 domain API, six fictional digital development cases, strict
source projection and prior business evaluator were present. Missing:
field-occurrence/scan-stratum metrics, signed cross-page and multi-payer
reconciliation, demo integration, vendor-neutral comparison, independent
real-world/frozen acceptance. No independent corpus or licensed ABBYY export
was provided. No frozen document was opened by the implementation team.

| Work | Engineering evidence | Independent gate |
|---|---|---|
| Field metrics | Shared scorer + tests; prior outputs re-audited | Pending real strata |
| Signed continuation and insurance | Six developer scenario tests; old code fails first | Pending unseen validation and CI |
| Demo | Companion API/UI PRs with opt-in tests; full CI/build required | Pending deployment review |
| ABBYY | Offline adapter and identical score runner; test interchange only | Blocked: actual licensed exports and audit |
| Frozen | Locked one-attempt evaluator + original acceptance protocol | Blocked: corpus, reviewer, commitments |

## Matching contract (registered before evaluation)

An observed field occurrence is a page-level `field` or a role inside a
`record:KIND`. Each occurrence matches at most one truth occurrence, and
each truth matches at most once (maximum bipartite matching). Same canonical
role, record kind/surface, original page, source box region (existing
`same_region` rule), exact NFC + collapsed whitespace text and independently
annotated visible source evidence required. Signs, case, currency, decimal
digits, punctuation and date format are preserved; there is no fuzzy matching.
Fixed explicit role aliases only; duplicate claims reduce precision. Record
field localization is not a substitute for whole-record matching. Keep original
record/cell metrics and ground truth unchanged. A false role association is a
false positive and false negative even if the value literally occurs on the
source page. A hallucinated value is any asserted value not supported by the
source document at the asserted location; malformed/missing evidence, token
binding or unsupported exact normalization counts against the system. Audit
observed occurrences in strict source fields, cells, records and open schema as
well as business fields and record roles. Calculations separately verify
grounded distinct inputs, currency and exact arithmetic; invalid derivations
are unsupported outputs. Abstentions have no asserted text; missing predictions
are false negatives. Missing/invalid output fails a document, contributes all its
truth fields as false negatives; zero hallucinations on failure is NOT a pass.
Report micro precision = TP/(TP+FP), recall = TP/(TP+FN), unsupported count and
rate over audited occurrences including calculations. Wilson 95% confidence
intervals describe item counts; fixed-seed document bootstrap intervals account
for within-document clustering (few docs do not establish generalization).
No denominator => null, never a perfect score. Overlapping strata are explicit:
insurance claims, GP receipts, distorted scans, and handwriting. Annotation
requires original-page geometry and exhaustive visible spans; strata labels must
be committed before extraction. Do not infer GP/handwriting from filename.
 
## Reproduce developer evidence

From repository root, run the existing full Maven regression suite, with the
same OCR dependencies as CI:

```bash
mvn -B verify
python3 -m unittest discover -s benchmarks/ocr/document_intelligence -p 'test_*.py'
mvn -B -pl extractpdf4j-core -am test -Dtest=BusinessContinuationTest -Dsurefire.failIfNoSpecifiedTests=false
```

Against the original PR 168 compiled classes the continuation scenario fails
at the missing previous-page carry check; against the changed classes all six
scenarios pass. They use deterministic geometry without OCR: negative signed
movement, contradictory carry values (retained), identity and currency
conflicts, continuation without a carry, explicit negative debit/credit
reversals, other-payer/three-component cumulative insurance amounts, and missing payer plus signed insurance reversal.
Unknown allocation, multiple table ownership, missing identity/currency/coverage
or ambiguous operands abstain; there is no balancing adjustment.

`phase5-field-audit-pr168.json` records re-scoring of the **pre-closeout**
six-document digital development outputs (not a fresh new-core OCR run).
Rebuild the original revision and generate its candidate JSON with the business
probe per PHASE5_BUSINESS_INTELLIGENCE.md, then run the new scorer:

```bash
cd benchmarks/ocr/document_intelligence
python3 generate_business_dev.py /private/fictional-dev --field-metadata
# Generate one BusinessProbe JSON per manifest case in /private/dev-outputs.
python3 evaluate_fields.py /private/fictional-dev/manifest.json \
  --manifest-sha "$(sha256sum /private/fictional-dev/manifest.json | cut -d' ' -f1)" \
  --core-dir /private/dev-outputs --output /private/field-report.json
```

Six synthetic documents (original development manifest with explicit digital/rotation metadata): 84/84 precision (100%, Wilson 95% 95.63–100%),
84/85 recall (98.82%, 93.63–99.79%), 0/254 unsupported (0–1.49%).
Worst: invoice, 12/13 fields, one abstention. Insurance: 3 docs, 44/44 each,
0/131 unsupported. GP, distorted and handwriting strata: zero annotated docs,
not measured. These metrics do not establish real-world performance or the
new revision's OCR performance. Per-type counts, intervals and ranked cases are
in the JSON. All added scenario fixtures are synthetic. No prior thresholds
were lowered.

## Offline ABBYY benchmark

Select and licence an exact ABBYY product/version; agree on OCR settings,
language, rotation, runtime budget, hardware and mapping before viewing any
outputs. Use separate validation (or explicitly labelled development) documents.
The independent reviewer must preserve raw native exports, hashes and an
exhaustive mapping of native field/cell classifications to common roles. Do not
look up values in truth, silently discard unmatched roles or correct exports.
If native OCR only supplies text and boxes, record unknown roles as unknown;
do not claim semantic extraction. The adapter's CSV contract is OUR interchange,
not a native ABBYY format. Transform original page coordinates to top-left
PDF points; for pixels DPI must be explicit; any page rotation/crop transform
must be preregistered and audited. CSV columns:
`surface,role,state,text,page,x,y,width,height`. Record surface is
`record:CLAIM_EXPENSE` etc., page-level fields use `field`, cells use `cell`.
Unresolved has no text. Every emitted value occurrence must be present. Missing
coordinates remain unsupported. Keep raw exports and mappings privately.

```bash
python3 abbyy_export.py --source /private/validation/case.pdf \
  --export /private/abbyy-native/case.csv --mapping /private/mapping.json \
  --engine-version "$ABBYY_PRODUCT_AND_VERSION" --output /private/abbyy-common/case.json
python3 compare_abbyy.py /private/validation/manifest.json \
  --split validation --manifest-sha "$VALIDATION_SHA" \
  --exclusions /private/cumulative-exclusions.json --core-revision "$CORE_SHA" \
  --core-dir /private/core-outputs --abbyy-dir /private/abbyy-common \
  --abbyy-version "$ABBYY_PRODUCT_AND_VERSION" --mapping /private/mapping.json \
  --mapping-sha "$MAPPING_SHA" --output /private/paired-field-report.json
```

The runner uses the same corpus, truth, field semantics, strata and intervals for
both; binds exports to input SHA, version, mapping and raw export SHA. Missing
outputs are failed docs; no ABBYY exports means hard failure. Provenance is
attested by the reviewer, not proof of native execution by itself. Report
latency separately with matching hardware/conditions; do not claim overall
parity from the field comparison alone. No ABBYY output has been fabricated or
measured. Tests exercise only labelled synthetic interchange examples.

## Independent frozen acceptance (DO NOT RUN as developer)

Appoint independent reviewer and two annotators/adjudicator. Use rights-cleared,
de-identified real source documents, all prior source families excluded,
separate development and validation sets plus frozen unseen set. Preserve
data privately and offline; no GitHub uploads. Annotate every target and every
visible source span before running. Commit digest, strata counts, exact split
and expanded exclusion catalog. Include adequate samples in every requested
stratum and negative controls. Register revision, environment, command
(executable plus args accepting input PDF and output JSON paths), timeout,
and thresholds. Build exact revision in a clean checkout; preserve runtime
binary/model digests independently. Use absolute private paths; keep receipt
location in independent custody. Example lock file (placeholders):

```json
{
  "protocol": "field-acceptance-v1",
  "independent_evaluator_attestation": true,
  "reviewer": "INDEPENDENT REVIEWER ID",
  "revision": "FULL CORE GIT SHA",
  "manifest_sha256": "PREREGISTERED FROZEN MANIFEST SHA256",
  "exclusions_sha256": "PREREGISTERED EXCLUSION SHA256",
  "command": "ABSOLUTE PROBE EXECUTABLE AND ARGS",
  "timeout": 120,
  "precision": 0.95,
  "recall": 0.95,
  "hallucinations": 0
}
```

```bash
python3 locked_field_acceptance.py /private/frozen/manifest.json \
  --lock /private/lock.json --lock-sha "$LOCK_SHA" \
  --exclusions /private/cumulative-exclusions.json \
  --receipt /private/registered-attempt-receipt.json \
  --output /private/frozen-field-report.json
```

Before any run lock the original business-record/cell acceptance protocol from
README.md too. Coordinate the two scorers as one registered evaluation session
on the same exact revision (same inputs and thresholds, no interim feedback).
The field gate requires >=95% precision AND recall, zero unsupported values,
nonempty denominators and no failed cases overall AND by all four strata.
Original record and exact cell gates are additional; the field runner does not
declare overall acceptance. It verifies the lock/digests/clean checkout and
creates an exclusive attempt receipt before source access. It cannot technically
prevent a malicious reviewer deleting a receipt; independent custody enforces
one attempt. Only numeric opaque-case/aggregate reports are returned. Do not
delete receipts, rerun, inspect failures or tune on this set. If a developer
sees source or uses failures to guide fixes, retire the set and obtain a new
unseen corpus. Lack of data, license, reviewer, or failure is NOT a pass.
