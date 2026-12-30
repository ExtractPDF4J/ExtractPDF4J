# Spatial and semantic OCR regression reproduction

The original 12-page printed development corpus and its labelled-layout
subset are described in [ADAPTIVE_SWEEP.md](ADAPTIVE_SWEEP.md). These are not
independent production measurements. For actual paired timing, run both
revisions on the same hardware, JVM and Tesseract configuration, with all
runtime dependencies and DevelopmentSweep compiled into their classpaths:

```bash
D=$(mktemp -d)
python generate_anz_complex_cases.py --output "$D/anz"
python adaptive_sweep.py "$D/printed.json" --prepare "$D/anz/manifest.json" manifest.json layout-manifest.json
javac -cp "$BASELINE_CORE_CP" -d "$D" DevelopmentSweep.java SpatialHoldout.java
# psutil is a benchmark-only dependency.
python profile_spatial_reconstruction.py "$D/printed.json" \
  --baseline-classpath "$D:$BASELINE_CORE_CP" \
  --feature-classpath "$D:$FEATURE_CORE_CP" --runs 5 --output "$D/paired"
```

The profiler alternates arm order, launches fresh JVMs, verifies image
hashes, counts all expected characters (including missing text), captures
wall-clock time and samples aggregate RSS across the Java process and
its descendants. RSS is a sampled, non-isolated process-tree metric;
it is not a production memory guarantee or an Oracle measurement.

Fresh original synthetic line-item cases are generated separately after
the distant-value change. The diagnostic suite exposed a missed currency
association and was then used to inform development; it is not a held-out
suite. The fresh suite is not to be used for tuning. Both contain intentionally
difficult cases, including photos/scanned PDF, a right-angle rotation, and a
nonfinancial negative control. The generator uses Pillow and DejaVu fonts.

```bash
python generate_spatial_holdout.py --output "$D/fresh" --suite fresh
for arm in baseline feature; do
  if [ "$arm" = baseline ]; then CP="$BASELINE_CORE_CP"; else CP="$FEATURE_CORE_CP"; fi
  OMP_THREAD_LIMIT=1 java -Xmx384m -cp "$D:$CP" SpatialHoldout "$D/$arm" "$D"/fresh/*.png "$D"/fresh/*.jpg "$D"/fresh/*.pdf
  python score_spatial_holdout.py "$D/fresh/holdout.json" "$D/$arm" --output "$D/$arm.json"
done
```

The score uses exact observed description/amount pairs after case and
whitespace normalization, with multiset matching. Missing records count
against recall, extra records against precision. Results are synthetic
development evidence only, not calibrated confidence or independent ABBYY
parity evidence. No supplied private sample PDF is committed.
