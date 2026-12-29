# Linux OCR host probe

Run from the repository root on the target Linux instance with a shaded CLI JAR built from the same revision. You can build it on a larger host with Maven and copy it to the instance. The probe needs a JDK 17 or later, Tesseract with English, Python 3.9 or later with Pillow, DejaVu Sans and readable Linux procfs. Supply `--font PATH` if the font is outside /usr/share/fonts.

```bash
python3 benchmarks/ocr/oracle_probe.py --jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar > oracle-ocr.json
```

The probe runs five fresh 384 MiB heap JVMs sequentially with OMP_THREAD_LIMIT=1. Each processes the twelve synthetic printed development pages. It does not use a cloud API, inspect user documents or download models. The heap limit excludes native code and child processes. Run while the host is idle and avoid running it alongside a memory-constrained production service.

The JSON records host architecture, visible CPU count, kernel, runtime versions, input and JAR hashes, wall and CPU seconds, character edits, reference lengths, exact page counts and median time. Check the hashes before comparing two runs. Font and rendering library differences can change the generated cases. CER normalizes whitespace only. All other characters count, including punctuation. A failed or timed-out run exits nonzero. No partial score is published.

On Linux, peak_process_kib is the maximum process RSS returned by wait4. sampled_tree_peak_kib sums resident pages across the JVM and its descendants at roughly 50 ms intervals. It may double-count shared pages or miss short peaks. Neither metric measures cgroup memory or guarantees deployment capacity. These fixtures cannot certify production handwriting or table accuracy.
