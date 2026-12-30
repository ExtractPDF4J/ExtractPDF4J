# Independent evaluator kit: advanced spatial and layout reconstruction

**Status: executable evaluation kit, not an executed independent
validation.** The repository owner does not yet have a separate external
test corpus. An evaluator must supply rights-cleared material and
independent exhaustive ground truth. The small synthetic development
reports are not evidence of unfamiliar-real-world performance.

## 1. Curate before running

An evaluator who did not implement these changes selects the documents
and annotations before looking at either revision's output. Use a
representative range of actual, permissioned or openly licensed business
documents: invoices, receipts, bank statements, lab reports, insurance
claims and forms, handwritten/mixed where relevant, scans and
digital-born documents, varied source families/countries/languages,
difficult nested and merged structures, headerless and repeated-header
multi-page tables, rotated/mixed-orientation regions, and text/form
negative controls. Stratify by type and scan quality; report real sample
counts rather than assuming a corpus size proves a target. Do not
duplicate page/supplier/template families across splits. Use only
material the evaluator is authorized to process. Anonymise when
required before annotation, preserving layout. Do not upload customer
or patient documents, OCR outputs, or ground truth to a public issue,
PR or CI log.

Use two independent annotators where feasible, adjudicate differences
before evaluation, and record provenance/rights and disagreements.
Freeze the validation manifest SHA-256 before running any measured
comparison. The independently held frozen acceptance corpus is a
different split and **must not be accessed** by this script/development
workflow.

## 2. Ground truth contract

Use the exact existing version-1 manifest format described in
[README.md](README.md), with `split: "validation"`. Every case needs
the SHA-256 of the input file, an independently assigned source-family
identifier, a rights statement, document type, content type, rotation,
complete observations (actual text and source boxes), fields, records
and tables. All geometry is original rendered-page points, top-left
origin. Business record roles, text normalization, exact cells and
unsupported assertion metrics are unchanged. Negative documents still
require complete empty annotations. Never change a truth label or
source region to fit output.

Optional additional exhaustive topology annotations (include empty
lists on annotated negative examples):
* `nested_tables`: list of page, box, parentTable (box), parentCell
  (box), and cells, each with row, column, rowSpan, columnSpan, literal
  text and box. The parent table/cell and child geometry must all match.
* `continuations`: list of from_page, to_page (immediately adjacent),
  from_box and to_box; annotate true document/table continuation only.
* `regions`: ordered list of page, box, role. Role is
  `SPATIAL_COLUMN`, `LOCAL_ORIENTATION_CW_90`,
  `LOCAL_ORIENTATION_CW_180` or `LOCAL_ORIENTATION_CW_270`.
  Orientation is the correction needed to read the original region.
  When a page has mixed orientation, annotate local geometry but do not
  invent an order between sideways and upright regions. Consecutive
  same-page columns in the annotated list define the order reference.

Only these supplemental topology metrics use these additional
annotations. They do not modify the original acceptance scorer.

## 3. Build both revisions independently

Use Java 17+ and a fixed Tesseract version/language installation; the
development run used Java 21.0.8, Tesseract 5.5.0 and English. On the
evaluator's machine, check out exact reviewed baseline and candidate
commits in separate directories. `mvn -pl extractpdf4j-core -am
compile` in each checkout. Use each built core's runtime dependency
classpath (e.g. via Maven dependency:build-classpath); no previous
ExtractPDF4J jars or test classes should be ahead of the intended
compiled classes. Compile `DocumentIntelligenceSpatialProbe.java` in
separate probe directories against each classpath. Include the probe
directory, correct core classes and runtime dependencies in each
classpath. Use the same JDK, Tesseract options, input and DPI. Do not
include external model providers, hidden preprocessing or vendor
specific configuration.

Generate known dev manifests with `generate_dev.py`,
`generate_spatial_dev.py`, `generate_completion_dev.py` (Pillow with
DejaVu fonts, as in the development report). The checked-in
`phase3-validation-exclusions.json` records the known three development
corpora's original hashes and family IDs. Add all other prior development
families (including actual documents used for tuning and previous
validation data if running a new hold-out) to the evaluator's exclusion
catalog. The repository helper `build_validation_exclusions.py` accepts
multiple original dev manifests. A hash check cannot establish source
family independence in the absence of honest source metadata.

## 4. Run the private validation

From this benchmark directory:

```bash
export OMP_THREAD_LIMIT=1
python -m unittest discover -s . -v
# Commitment is recorded by the independent evaluator BEFORE any run.
python evaluate_completion.py /private/validation/manifest.json \
  --split validation \
  --manifest-sha "$COMMITTED_VALIDATION_SHA256" \
  --exclusion-catalog /private/prior-split-exclusions.json \
  --baseline-cp "$BASELINE_PROBE_AND_CORE_CP" \
  --candidate-cp "$CANDIDATE_PROBE_AND_CORE_CP" \
  --baseline-revision "$BASELINE_GIT_SHA" \
  --candidate-revision "$CANDIDATE_GIT_SHA" \
  --output /private/phase3-independent-validation-report.json
```

The script verifies split, committed manifest hash, document hashes,
rights metadata, family disjointness and required annotations; compares
two declared different revisions using the same probe and unchanged
Phase 1 and Phase 2 evaluation functions; counts failed cases against
recall; and emits only numeric results, type/rotation, ordinal case
references and timing. It uses temporary OCR outputs and removes them
at the end. Keep the machine and report private; check host logging and
temporary directories meet the organization's controls. Revision labels
are supplied by the evaluator; record build logs and exact commit hashes
independently. The script rejects frozen mode before reading a path.

## 5. Review and sign off

Provide the report and independent attestation of corpus independence,
rights, annotation completeness, prior split exclusion, exact builds,
model versions and observed failures. Report precision and recall with
denominators and intervals by class; empty denominator is N/A, not
100%. Include strict cell exact metrics, strict grounded complete-record
metrics, source unsupported assertions, unresolved counts, structural
metrics and review of the worst anonymized cases. Source-support zero
failures on a small/selectively asserted sample is not proof of zero
hallucinations. A correct OCR phrase assigned to the wrong role is a
semantic false positive. Do not use the development sample or the
validation run to claim frozen acceptance.

The independent evaluator may classify major failure categories and
provide separate dev reproductions when appropriate, but do not release
private validation documents to the implementation team for targeted
tuning. Any later revision requires a fresh evaluation and separately
controlled frozen release gate. Do not adjust the original metrics or
ground truth to pass. The release targets remain business-record
precision and recall >=95%, cell exact precision and recall >=95%,
and zero unsupported assertions on the untouched frozen test.
