# Experimental native-Java OCR models

These small TSV coefficient files are optional, review-only development candidates.
They are not bundled into Maven defaults and contain no images, recognized document
text, pretrained transformer weights, or clinical/patient records.

- `region-development.tsv`: five-class visual region classifier; trained with
  original fictional synthetic print/mixed/table/degradation examples and
  GNHK publisher-annotated handwriting/print crops. GNHK (Alex W. C. Lee, Jonathan Chung and Marco Lee, *GNHK: A Dataset for
  English Handwriting in the Wild*, ICDAR 2021), CC BY 4.0, source
  https://github.com/GoodNotes/GNHK-dataset
  and https://www.amazon.science/publications/gnhk-a-dataset-for-english-handwriting-in-the-wild .
  The training subset and derivative coefficients have been transformed by
  cropping, feature extraction and supervised learning. See
  https://creativecommons.org/licenses/by/4.0/ for the source data license.
  Do not interpret the publisher attribution as endorsement.
- `semantic-oracle-development.tsv` and `semantic-observed-development.tsv`:
  original fictional forms and known labels; the observed version also uses
  local Tesseract output aligned to exact original token labels. Neither
  requires third-party neural weights. These original coefficients and the
  original code are distributed under the repository license.

See [development validation](../../benchmarks/ocr/LEARNED_MODELS_VALIDATION.md).
The experimental classifier is optional via
`-Dextractpdf4j.routing.model=/absolute/path/region-development.tsv`
when region routing is enabled. For semantic suggestions, set
`-Dextractpdf4j.semantic.nativeModel=/absolute/path/semantic-oracle-development.tsv`
and `-Dextractpdf4j.semantic.license=Apache-2.0`.
Only do so in evaluation: fields may be incorrectly suggested and always
require review. The observed variant has increased recall but also more false
suggestions; do not promote it automatically.
