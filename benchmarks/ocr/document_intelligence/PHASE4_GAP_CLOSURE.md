# Phase 4 — five engineering gaps: developer closure

Baseline: PR #167 at `02f161c6101078788516de8d18eeedeb0ab87a28`.
Candidate implementation: `acf4ec50cd6721136e7a3fdc593ee19faa080e95`.
The source digest in reports is SHA-256 over sorted path/content SHA-256
records for core main Java source:
`048e082fa8fd1df58b1d6cc1fcfb8e163d1d58de730b2480fbd2bb3d7ffb697e`.
All material is original synthetic developer data; independent validation
and frozen unseen acceptance remain **Pending**. No frozen inputs were read.

## Done criteria and measured engineering outcomes

For the five implementation gaps, use the existing strict source audit, exact
cell scorer, and same original business record truth (95% precision and
recall, zero unsupported observed values), positive/negative feature fixtures
and the following additional diagnostics. The existing page-local record
metric is not redefined or replaced; a separate one-to-one logical business
record metric scores complete assembled roles against the same truth using
exact evidence on their respective pages. No changing expected values,
normalization, thresholds or removing truth to improve results.

| Gap | Developer done criterion | Baseline → final |
|---|---|---|
| Unfamiliar vocabulary | ≥95% P/R for novel explicit label/value pairs with source geometry; reject ambiguous duplicate labels; unchanged existing tests | 0/16 → 16/16 exact, 0/0 spurious on duplicate-label negative control; canonical fields 60/88 → 80/88 |
| Cross-page reconstruction | ≥95% P/R of verified adjacent links and complete logical records, same identity/cue/schema and complementary source roles; reject contradictory/missing evidence | 1/5 → 5/5 links, 0/4 → 4/4 complete logical records; new six-page calibration stress cohort first iteration 50/75 → 75/75 links |
| Complex rotation | ≥95% P/R of records and exact cells on affected rotations, original source polygons, independent recognition agreement | 0/4 → 4/4 records; 0/24 → 24/24 cells on the 90° and 180° failing documents |
| Scientific notation / nested records | ≥95% P/R for affected lab records and exact cells; exact nested cells; no arbitrary operator/number substitution | lab 1/2 → 2/2 records, 11/12 → 12/12 cells; nested cells 3/4 → 4/4; bounded scalar-interpretation tests pass |
| Confidence calibration | Fixed family-disjoint split, each of seven dimensions ≥20 annotated assessment predictions from ≥2 families, coverage ≥95%, ECE ≤0.05, Brier no worse than raw score on paired available scores; no unsupported score | baseline no calibrated model; first iteration 3/7 gates; final 7/7, coverage 99.81–100%, ECE 0.096–2.083% |

All feature gates above pass on the development fixtures. This is not a
claim of arbitrary real-world schema coverage. Canonical field recall is
90.91% and document type accuracy remains 39/42 (92.86%); those do not
satisfy a hypothetical 95% field/classification gate. Raw page-local recall
on the extended corpus is 94.59% because that representation cannot
express four fully verified multi-page records. That number is retained,
not hidden or reclassified as passing. Independent acceptance is pending.

## Root causes and generic changes

* Label-to-value association had a closed vocabulary and excluded clear
  widely separated same-band pairs. General semantic alias lookup and
  geometry/corridor verification recover known associations; open-schema
  explicit aligned label/value pairs preserve novel literal labels without
  assigning a guessed canonical role. Ambiguous duplicate labels abstain.
* Cross-page record assembly formerly required a record identifier column.
  Unique incomplete ruled boundary fragments also qualify with matching
  observed document identity, explicit record cue and repeated source
  headers. Chains can span three or more adjacent pages, including a
  one-role intermediate fragment. Every role refers to its original claim
  ID; conflicting values are never overwritten, and mismatches remain
  explicit. Legacy page-local records remain unchanged.
* A rotated alternate OCR page missed isolated numerals in a sparse
  segmentation. Confirm the OSD-supported orientation via a different
  segmentation, require 95% exact source-location word coverage, and retain
  all attempts. Disagreement still abstains.
* Recover missing nested ruled-cell text only when two differently
  segmented, scaled source crops agree exactly in word and geometry.
  Ambiguous printed scientific glyphs use two original pixel threshold
  profiles and independent surrounding literal recognition; do not infer
  from expected units. Visual glyph scores remain unknown (-1), with
  original OCR confidence separately retained. Exact observed scalar
  scientific notation is available through SemanticScientificNotation,
  including e-notation and multiplication/power notation, with bounded
  exponent; no reinterpretation of ambiguous stars or unit strings.
* A wider header in the third calibration layout caused a low-confidence
  OCR disagreement at a rule overhang. On advanced printed digital PDFs,
  the original rendered word can be corroborated by the exact native glyphs
  occupying the same box. This is bounded, excludes conflicting/duplicate
  glyphs and alternate high-confidence disagreements, never promotes a
  native-only claim, and preserves the original OCR score and attempts.
* SemanticCalibration supports a separately fitted empirical probability by
  confidence dimension, support status and fixed score band, minimum ten
  labelled observations from two families per stratum. Scores lacking
  coverage stay unavailable. Assessment families never appear in fitting;
  raw OCR and heuristic scores remain separate. A calibrated estimate
  cannot authorize an observation.

## Before/after results: 42 paired DEV documents

| Corpus | Docs | Strict page-local record recall baseline → final | Exact cell recall baseline → final | Logical-inclusive business match final |
|---|---:|---:|---:|---:|
| Original | 12 | 23/24 → 24/24 | 112/114 → 113/114 | 24/24 |
| Spatial | 8 | 10/14 → 14/14 | 52/76 → 76/76 | 14/14 |
| Completion | 6 | 10/10 → 10/10 | 61/62 → 62/62 | 10/10 |
| Semantic | 4 | 6/6 → 6/6 | 30/30 → 30/30 | 6/6 |
| Hybrid | 3 | 8/9 → 8/9 | 62/63 → 62/63 | 9/9 |
| Gap fixtures | 9 | 8/11 → 8/11 | 104/104 → 104/104 | 11/11 |
| Combined | 42 | 65/74 → 70/74 | 421/449 → 447/449 | 74/74 |

| Metric | Baseline | Final |
|---|---:|---:|
| Complete page-local grounded record precision | 65/65 = 100% | 70/70 = 100% |
| Complete page-local grounded record recall | 65/74 = 87.84% | 70/74 = 94.59% |
| Business record precision (logical-inclusive, supplementary) | 65/65 = 100% | 74/74 = 100% |
| Business record recall (same original business truth) | 65/74 = 87.84% | 74/74 = 100% |
| Exact cell precision | 421/422 = 99.76% | 447/447 = 100% |
| Exact cell recall | 421/449 = 93.76% | 447/449 = 99.55% |
| Unsupported observed values (unchanged strict audit) | 0/688 | 0/766 |
| Verified associations | 29/29 | 29/29 |
| Reconciliation truth | 8/8 | 8/8 |
| Invalid derived checks | 0/22 | 0/34 |
| Invalid confidence assessments | 0/2012 | 0/2097 |

Original 33-doc regression subset: 62/63 page-local records (98.41%)
and 343/345 exact cells (99.42%), both 100% precision; no unsupported
observations. Four assembled records are all correct but cannot be represented
as a complete single-page claim; the original metric continues to count them
as missed. The two final exact-cell misses are bank and digital/scan packet,
where ambiguous boundary strokes are not guessed. Bank cell recall 14/15
(93.33%), mixed packet 20/21 (95.24%). Confidence intervals are descriptive,
not independent population confidence: final business precision/recall Wilson
95% 95.07–100%, exact cell precision 99.15–100%, exact cell recall
98.39–99.88%, page-local record recall 86.91–97.88%. Zero observed
unsupported values is a finite-sample observation, not a statistical guarantee.
The [combined report](phase4-gap-reports/combined-dev.json) includes worst
cases; [baseline by type](phase4-gap-reports/combined-dev-baseline-by_document_type.json),
[candidate by type](phase4-gap-reports/combined-dev-candidate-by_document_type.json),
[baseline by rotation](phase4-gap-reports/combined-dev-baseline-by_rotation.json),
[candidate by rotation](phase4-gap-reports/combined-dev-candidate-by_rotation.json)
include sample counts, denominators and descriptive intervals. Individual
corpus reports preserve all counts, including the misses.

## Separate calibration-only development stress run

15 fictional six-page families, 90 pages: final 165/165 logical-inclusive
business records, 1320/1320 exact cells, 75/75 links, 75/75 logical
records, 270/270 fields, 0/1950 unsupported values. The unchanged local
metric is 90/165 (not 165/165). These documents are deliberately not
added to the 42 paired headline run. Calibration uses family-disjoint
assessment predictions, not all possible extraction opportunities.
Outcomes are highly synthetic and mostly correct; external calibration
needs independent diverse incorrect as well as correct outcomes. See
[calibration metrics](phase4-gap-reports/calibration.json),
[first iteration](phase4-gap-reports/calibration-first-iteration.json),
[calibration labels](phase4-gap-reports/calibration-label-counts.json)
and [separate corpus report](phase4-gap-reports/calibration-dev.json).

## Reproduce

Use the baseline and candidate commits, separate build/runtime classpaths,
same Tesseract, Java and DPI. Generate the five previous corpora exactly as
in PHASE4_FOLLOWUP.md. Generate the additional corpora:

```bash
python generate_semantic_gap_dev.py /tmp/gap-dev
python generate_calibration_dev.py /tmp/calibration-dev
# For each of original-dev, spatial-dev, completion-dev, semantic-dev,
# hybrid-dev and gap-dev (manifest hash from sha256sum):
python evaluate_semantic.py "$MANIFEST" --manifest-sha "$MANIFEST_SHA" \
 --split dev --baseline-semantic --baseline-cp "$BASELINE_CP" \
 --candidate-cp "$CANDIDATE_CP" --baseline-revision "$BASELINE_SHA" \
 --candidate-revision "$CANDIDATE_SHA" --output "$REPORT" --timeout 300
python evaluate_calibration_dev.py /tmp/calibration-dev/manifest.json \
 --manifest-sha "$CAL_MANIFEST_SHA" --cp "$CANDIDATE_CP" \
 --revision "$CANDIDATE_SHA" --output /tmp/calibration-dev.json --workers 3
# Repeat --pair MANIFEST REPORT for each of the seven dev manifests/reports:
python calibrate_semantic.py --pair "$MANIFEST_1" "$REPORT_1" \
 --pair "$MANIFEST_2" "$REPORT_2" --pair "$MANIFEST_3" "$REPORT_3" \
 --pair "$MANIFEST_4" "$REPORT_4" --pair "$MANIFEST_5" "$REPORT_5" \
 --pair "$MANIFEST_6" "$REPORT_6" --pair "$CAL_MANIFEST" /tmp/calibration-dev.json \
 --output /tmp/calibration.json
python summarize_phase4_gap.py "$REPORT_1" "$REPORT_2" "$REPORT_3" \
 "$REPORT_4" "$REPORT_5" "$REPORT_6" --output /tmp/combined-dev.json
```

Archived reports compact numeric counts; raw per-assessment arrays and
full per-corpus group summaries are generated by the evaluator; grouped
calibration counts preserve dimensions, score, support and exact outcome.
All 650 Java tests (648 core + 2 service/example reactor tests) passed
with no failures/errors/skips; all 34 Python evaluator tests passed. The
prior core run had 640 tests and 32 Python tests. Compared exact public JVM
inventory with PR #167 baseline: 206 declarations and 1406 signatures
preserved, candidate 219 declarations and 1478 signatures, no removals.

## Remaining risks and independent evaluation

* Engineering feature gates pass only on this finite development corpus.
  Canonical field misses, class ambiguity, boundary strokes, indirect
  continuations without explicit source evidence, rotation beyond covered
  cases, arbitrary nesting, handwritten/scientific low-confidence snippets
  and independent calibration remain limitations or unknowns.
* The strict page-local metric remains below 95% on the expanded paired
  set; preserve this diagnostic. The logically complete records are measured
  separately against the same truth, without modifying the previous scorer.
* Calibration is opt-in, not a production probability guarantee; do not
  deploy synthetic model probabilities as representative of real users.
* The independent evaluator must use the [updated instructions](INDEPENDENT_SEMANTIC_VALIDATION.md)
  and [exclusions](phase4-gap-validation-exclusions.json) (57 developer
  files, 50 families, strict superset of all previously recorded exclusions).
  A separately curated rights-cleared corpus, two-annotator adjudication,
  externally controlled family disjointness and frozen test execution are
  still required. No frozen acceptance result or ABBYY comparison is claimed.

Run `python check_phase4_gap_gates.py phase4-gap-reports` to enforce the
developer feature gates on the archived paired counts. This command exits
nonzero when a gate is missed; it separately prints the unchanged page-local
record recall, canonical field recall and classification accuracy. Its
[recorded gate result](phase4-gap-reports/developer-gates.json) passed all
five implementation feature gates and the original regression subset.
