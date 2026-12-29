# Adaptive preprocessing and OCR development sweep

These measurements use development data. The six synthetic AU/NZ documents, three statement variants and three layout fixtures include related examples and were used during tuning. They cannot establish production accuracy. No ABBYY output was available.

## Results

Character error rate counts case, punctuation and digit edits after whitespace normalization. A missing transcription counts as deleting the entire reference. The 12 printed pages contain 2,647 reference characters.

| Printed pipeline | Nonempty pages | Character edits | Error rate | Exact texts |
| --- | ---: | ---: | ---: | ---: |
| Core after PR 161 with adaptive preparation | 12 | 34 | 1.28% | 7 |
| Updated adaptive preparation | 12 | 8 | 0.30% | 7 |
| Tesseract 5.5.0 alone, English PSM 3 | 12 | 639 | 24.14% | 3 |

The Java pipeline uses Tesseract plus preprocessing and layout reconstruction. Reading order affects this metric. The standalone comparison uses a single configuration. The Java run enables automatic boundaries and leaves automatic orientation off for these upright pages. Five pages still have transcription differences, including item identifiers and punctuation.

The six AU/NZ pages produced ten semantic rows, up from six. The added rows are two quantity and amount invoice lines and two bank movements without a running balance. All four require review. Missing unit prices and balances remain absent. The NZ GP summary contains no item table. Counts do not measure field accuracy.

An additional AU receipt stress run used the same source at half linear resolution and three full-resolution rotations. With both adaptive flags enabled, all four variants returned the medical receipt type and two lines. Prior to the confirmation pass all three rotations returned unknown. These variants are not independent documents and are excluded from the 12-page totals.

## Handwriting

The dataset is GoodNotes GNHK (Lee, Chung & Lee, ICDAR 2021, CC BY 4.0), via radhakrishnadeshpande/gnhk-pagelevel revision 0189a76ad06a7df77f21b1fb6fb1fd12414b00f3. The 40 test lines belong to 14 source families disjoint from the local training crops. The reference has 1,176 characters. Publisher annotations were used without independent revalidation.

| Engine | Nonempty lines | Character edits | Error rate | Exact lines |
| --- | ---: | ---: | ---: | ---: |
| TrOCR base handwritten | 40 | 299 | 25.43% | 7 |
| Tesseract 5.5.0 PSM 7 | 23 | 876 | 74.49% | 0 |

These are pre-cropped lines. Detection, mixed pages and medical handwriting were not tested by this comparison. Keep manual review. The local CPU run used Torch 2.8.0 and Transformers 4.57.3 in warm mode. The loader reported newly initialized encoder pooler weights. The safetensors SHA-256 was 25a40cddc7e6120140a3d5b9e3dd3878a92ada7b4f312953ab22edc19c2a5acc. This model was not run inside a 1 GB instance.

## Cost

Java 21, Linux x86-64, 384 MiB maximum Java heap, one OpenMP thread. On the AU GP image, caching gray conversion and interpolation weights reduced the median preparation time from 90.45 to 58.96 ms across 15 iterations after five warmups. Sampled pixel checksums matched. This is a comparison between revisions of the normalization code.

A separate sequential 12-page measurement including JVM startup before the final statement classifier change took 15.31 s on the PR 161 baseline and 17.39 s with the updated preprocessing and row extraction. CPU time was 27.52 and 31.41 s respectively. Peak process RSS was approximately 243 and 248 MiB. RSS does not measure combined concurrent subprocess memory. These are single runs on shared infrastructure. There is no demonstrated end-to-end speedup or Oracle deployment certification.

## Reproduction

Run from benchmarks/ocr with a built core and runtime dependencies on CORE_CP. Use a private temporary directory for inputs and OCR outputs. Keep all handwriting crops and output local.

```bash
export OMP_THREAD_LIMIT=1
D=$(mktemp -d)
python generate_anz_complex_cases.py --output "$D/anz"
javac -cp "$CORE_CP" -d "$D" DevelopmentSweep.java PreprocessTiming.java ReceiptStress.java
python adaptive_sweep.py "$D/printed.json" --prepare "$D/anz/manifest.json" manifest.json layout-manifest.json
python run_tesseract.py "$D/printed.json" --psm 3 --allow-unverified --output "$D/raw.json"
python adaptive_sweep.py "$D/printed.json" --java-classpath "$D:$CORE_CP" --version "$(git rev-parse HEAD)" --output "$D/core.json" --results "$D/raw.json"
java -Xmx384m -cp "$D:$CORE_CP" PreprocessTiming "$D/anz/au-gp-itemised.png"
java -Xmx384m -cp "$D:$CORE_CP" ReceiptStress "$D/anz/au-gp-itemised.png"
python benchmark.py "$D/printed.json" --engine extractpdf4j="$D/core.json" --engine tesseract="$D/raw.json" --allow-unverified --output "$D/report.json"
```

For the optional handwriting run, use the provisioned TrOCR environment with MODEL_DIR pointing to the local model. The preparation scripts need access to the pinned publisher dataset if crops are not already cached.

```bash
python prepare_gnhk_regions.py --output "$D/regions" --train-pages 40 --test-pages 24
python prepare_gnhk_recognition.py "$D/regions/manifest.json" --output "$D/labels.json"
python adaptive_sweep.py "$D/lines.json" --prepare "$D/labels.json" --handwriting
python run_trocr.py "$D/lines.json" --model-dir "$MODEL_DIR" --single-line --warm --allow-unverified --output "$D/htr.json"
python run_tesseract.py "$D/lines.json" --psm 7 --allow-unverified --output "$D/line-raw.json"
python adaptive_sweep.py "$D/lines.json" --results "$D/htr.json" "$D/line-raw.json"
```

For an independent ABBYY comparison, review and freeze the references first. Provide the same image files to a licensed evaluator. Use import_abbyy_verified.py with their run metadata, per-file hashes and genuine exports. Add the resulting engine file to benchmark.py with --engine abbyy=FILE. Do not use the development override for accuracy claims.
