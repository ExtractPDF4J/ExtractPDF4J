# Phase 7 — paired comparative benchmark and evidence closeout

## Status and scope

This is benchmark engineering, not a claim of ABBYY parity. No licensed ABBYY
product, original ABBYY outputs, independently curated validation corpus or
frozen acceptance corpus have been supplied. The previous Phase 5 field-only
adapter remains compatible; the additive v2 evaluator additionally measures
whole records, exact grounded table cells, per-type and stratum metrics,
worst cases, abstentions, failures, latency and paired document-cluster
bootstrap intervals. Existing OCR CER/WER, reading order and layout tooling
in [the OCR benchmark](../README.md) remains in force; do not substitute
field accuracy for character recognition or vice versa. Existing frozen gates
and acceptance thresholds remain unchanged.

**Matching rules**: unchanged Phase 5 normalization (NFC, collapse whitespace,
case-sensitive, no digit/sign/unit edits), fixed role/kind aliases only;
one-to-one exact field match requires canonical role/surface, same page,
overlapping bounded source region and observed literal text backed by the
source. Unsupported factual values (including unsupported derivations) count
as hallucinations via the unchanged field scorer. Whole records require
the declared complete group, exact role set and exactly one grounded value
per expected role. A duplicate group is a false positive; unrelated correct
fields cannot be assembled into a correct record by the evaluator. Tables are
paired one-to-one by page and IoU >= 0.5 before comparing row, column, row
span, column span, same region and normalized literal text. An explicit
structural empty slot can match an independently annotated empty cell;
unknown text is not a prediction. Missing/failed jobs remain in recall
denominators, undefined precision is null, and malformed successful outputs
block the report instead of being silently dropped. Nonempty unsupported
cells cannot be correct even when their text matches. Reports provide item
counts, descriptive Wilson and document-cluster bootstrap 95% intervals
through the existing metric implementation. Paired differences are
ExtractPDF4J minus ABBYY, with shared document resampling (2,000 draws,
fixed seed); absent denominators remain null. Latencies are recorded per
document and summarized with sample counts and document-bootstrap intervals,
not hardware-normalized claims.

## Run development reference (no licensed software)

From the repository root, build the actual CLI; use the same production
probe and **existing** development families. Never use the frozen split.

```bash
mvn -B -pl extractpdf4j-cli -am package
d=benchmarks/ocr/document_intelligence
work=$(mktemp -d)
python "$d/generate_business_dev.py" "$work/corpus" --field-metadata
python "$d/generate_closeout_dev.py" "$work/stress"
cli=$(find extractpdf4j-cli/target -maxdepth 1 -name 'extractpdf4j-cli-*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' ! -name '*-tests.jar' | head -1)
mkdir "$work/probe"
javac -cp "$cli" -d "$work/probe" "$d/DocumentIntelligenceBusinessProbe.java"
for kind in corpus stress; do
  digest=$(sha256sum "$work/$kind/manifest.json" | cut -d' ' -f1)
  python "$d/phase7_compare.py" "$work/$kind/manifest.json" --manifest-sha "$digest" --split dev \
    --core-revision "$(git rev-parse HEAD)" \
    --core-command "java -Docr=cli -cp '$work/probe:$cli' DocumentIntelligenceBusinessProbe" \
    --output "$work/phase7-$kind.json"
done
python -m unittest discover -s "$d" -v
```

No vendor entry is emitted without an export ledger; the output explicitly
reports `blocked_no_licensed_exports`. CI publishes both reports as
`ocr-development-quality` for the exact checked-out commit. Previous recorded
synthetic Phase 5 closeout results, not newly measured ABBYY results:

| Existing development cohort | Precision (Wilson 95% CI) | Recall (Wilson 95% CI) | Unsupported assertions |
|---|---|---|---|
| Digital, 6 docs | 84/84 = 100% (95.63–100%) | 84/85 = 98.82% (93.63–99.79%) | 0/254 |
| Stress, 5 docs | 64/64 = 100% (94.34–100%) | 64/66 = 96.97% (89.61–99.17%) | 0/192 |

Source: phase5-closeout-regression-results.json and
phase5-closeout-stress-results.json; these contain the full clustered
intervals and worst cases. Synthetic results are not independent acceptance.
A simulated pen mark is not naturally written handwriting.

### Actual Phase 7 first-party execution

The existing Linux CI CLI artifact 18381002259 (head
7d125a0efe7f0ecd40fb0cfa50e90b4c1ba926f1) was verified by ZIP SHA-256,
then the Phase 7 runner and unchanged core business probe were executed on
the 6 digital and 5 stress development PDFs under the local JDK 21 and
Tesseract 5.5 runtime. See [phase7-local-results.json](phase7-local-results.json)
for the exact artifact/probe evidence, all counts, full intervals, strata and
worst cases. No new core recognition code is introduced in this PR follow-up.

| Cohort | Whole record P/R (Wilson 95% CI) | Exact grounded cell P/R (Wilson 95% CI) |
|---|---|---|
| Digital (6 docs) | 14/14 = 100% (78.47–100%) | 72/72 = 100% (94.93–100%) |
| Stress (5 docs) | 10/10 = 100% (72.25–100%) | 86/86 = 100% (95.72–100%) |

Fields equal the Phase 5 counts above; zero unsupported values in 254
and 192 audited assertions (Wilson 95% upper limits 1.49% and 1.96%).
The 3 missed field occurrences remain misses, not guesses. Worst cases:
digital invoice 12/13 field recall; rotated GP receipt 7/8; simulated pen
receipt 2/3. GP receipts overall have 17/19 = 89.47% field recall, distorted
scans 7/8 = 87.5%, and the pen simulation 2/3 = 66.67%; these small
strata do not meet a 95% per-stratum target. See the recorded report for
denominators and intervals. No tuning on independent/frozen data took place.
The exact
CI-built candidate still requires its own full regression and restricted
container run.

## Independent licensed evaluator handover

1. Work on a local, rights-cleared de-identified corpus with separate images,
   annotations and outputs. Never commit any private documents, output or
   ground truth. Treat all document-derived JSON as private. Freeze the
   validation manifest and complete independent observation annotations.
   Include natural handwriting, rotated/poor scans, complex GP and claims
   receipts, multicolumn and multipage statements. Use the cumulative dev
   hash/family exclusion catalogue; no tuning on the frozen test set.
2. Select the exact legally licensed ABBYY product and version, language packs,
   recognition and layout settings, hardware/OS, concurrency, and timing
   boundaries; record the actual ExtractPDF4J commit, build/artifact digest,
   Java, OCR engine and settings. Preregister the settings, command, mapping,
   timeout, manifest hash and exclusion hash in the lock below *before*
   observing vendor outputs. Use same docs and resource allocation; measure
   separately if environments differ. A manual export workflow must record
   operator time separately from machine recognition latency.
3. Preserve the original native export for each successful job. Independently
   document the lossless product-specific conversion to the v2 neutral JSON;
   preserve all asserted values, unknown roles and geometry, including wrong,
   unsupported and duplicate outputs. No annotation-guided mapping, deletion,
   reconstruction, or manually correcting results. If ABBYY product does not
   produce a semantic record/table, leave it absent rather than synthesizing
   it (counts as recall loss). Native source and mapping are not certified by
   hashes alone: reviewer must inspect and audit native exports.
4. Record every input in the ledger, including actual failures/timeouts, sign
   the lock and ledger digests out of band, then run the exact paired command.
   A fabricated fixture is never a real ABBYY output. The runner checks
   original native bytes, normalized mapped bytes, input and mapping digests,
   exact case coverage and version. It cannot authenticate the vendor or
   certify the person conducting the evaluation.
5. Evaluate the same corpus using existing `../benchmark.py` and
   `../release_compare.py` for OCR text CER/WER, reading order/layout and
   product-specific release gates; record hardware and exact input SHA.
   If native text/reading order is not available report not measured, not
   a score of zero errors. Report metric sample counts, intervals, worst cases,
   failed documents and unsupported values, not a marketing parity conclusion.
6. Independently lock the final extraction code/thresholds before running the
   frozen corpus once with the existing locked acceptance protocol. If used to
   diagnose/fix anything, that set is no longer unseen. Required: at least 95%
   precision and recall for business records, cells and field acceptance,
   and exactly zero hallucinated values. Do not lower any gate. The Phase 7
   CLI rejects the frozen split even if a hash is provided.

### Version 1 comparison lock example (placeholders, not evidence)

```json
{
  "version": 1,
  "split": "validation",
  "manifest_sha256": "actual 64 hex manifest hash",
  "exclusions_sha256": "actual 64 hex cumulative exclusions hash",
  "core_revision": "actual 40 hex Git commit",
  "core_command": ["java", "-cp", "/private/probe:/private/cli.jar", "DocumentIntelligenceBusinessProbe"],
  "core_artifact_file": "cli.jar",
  "core_artifact_sha256": "actual CLI artifact hash verified by runner",
  "engine": "ABBYY",
  "engine_version": "exact licensed product and build",
  "mapping_sha256": "actual 64 hex mapping hash",
  "timeout_seconds": 120,
  "settings": {"languages": ["eng"], "other_settings": "record actual configuration"},
  "environment": {"hardware": "record actual CPU/RAM", "software": "record actual versions"}
}
```

### Native export ledger and neutral v2 format

Keep the verified CLI artifact beneath the lock directory; its resolved path
must be included in the locked command. The independently reviewed build
provenance must connect it to the locked Git revision.

All ledger file references must be relative to the ledger directory and hash-verified.
Exactly one ledger case per manifest ID; status is `ok`, `failed` or
`timeout`. No successful output may disappear; a failed run cannot supply
mapped data. Require at least one actual successful native export.

```json
{
  "version": 1,
  "lock_sha256": "actual lock digest",
  "engine": "ABBYY",
  "engine_version": "same exact product and build as lock",
  "mapping_file": "audited-mapping.txt",
  "cases": {
    "example": {
      "input_sha256": "same actual source digest as manifest",
      "status": "ok",
      "elapsed_seconds": 1.2,
      "native_file": "native/example.xml",
      "native_sha256": "actual native output hash",
      "mapped_file": "mapped/example.json",
      "mapped_sha256": "actual normalized JSON hash"
    }
  }
}
```

Neutral v2 JSON (illustrative schema only, not actual OCR). Values are in
original unrotated page-coordinate **points**, top-left origin, 1-based pages;
cell indices are zero-based. Group IDs need only be unique within a document,
not match ground truth. `records` must list every record candidate and
`complete` is the engine's declared completion, not inferred from truth.
`tables` list all table bounding boxes with IDs and page. `values` contains
all asserted or unresolved fields, record values (`record_id`), and cells
(`table_id`, row, column, rowSpan, columnSpan). Unknown roles stay unknown.
Use state OBSERVED for actual output and UNRESOLVED with null text for
abstentions; explicit empty cells require UNRESOLVED and empty:true.
Any unverified derived vendor value is unsupported rather than assumed valid.

```json
{
  "schemaVersion": 2,
  "inputSha256": "actual input hash",
  "nativeSha256": "actual native output hash",
  "mappingSha256": "actual mapping hash",
  "records": [{"id":"record-1","kind":"RECEIPT_ITEM","complete":true}],
  "tables": [{"id":"table-1","page":1,"box":[10,20,300,100]}],
  "values": [
    {"surface":"field","role":"total","state":"OBSERVED","text":"50.00","page":1,"box":[100,20,40,10]},
    {"surface":"record:RECEIPT_ITEM","record_id":"record-1","role":"amount","state":"OBSERVED","text":"50.00","page":1,"box":[100,80,40,10]},
    {"surface":"cell","role":"cell","table_id":"table-1","row":0,"column":0,"rowSpan":1,"columnSpan":1,"state":"OBSERVED","text":"50.00","page":1,"box":[100,80,40,10]}
  ]
}
```

```bash
python "$d/phase7_compare.py" /private/validation/manifest.json \
  --manifest-sha "$MANIFEST_SHA" --split validation --exclusions /private/exclusions.json \
  --core-revision "$LOCKED_CORE_REVISION" --core-command "$LOCKED_CORE_COMMAND" \
  --lock /private/lock.json --lock-sha "$LOCK_SHA" \
  --vendor-ledger /private/ledger.json --vendor-ledger-sha "$LEDGER_SHA" \
  --output /private/paired-report.json
```

Comparison status remains `paired_exports_pending_independent_audit` after a
valid run. An independent evaluator must sign the report, native export
audit and lock. No licence, corpus, independent reviewer or genuine native
export is currently available. No benchmark or parity claim is made.
