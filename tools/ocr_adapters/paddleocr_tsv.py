#!/usr/bin/env python3
"""Optional local PP-OCRv5 adapter. Install PaddleOCR separately; model downloads may occur on first run."""
import argparse
import contextlib
import json
import sys

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--image", required=True)
p.add_argument("--language", default="en")
a = p.parse_args()
# Keep the TSV channel clean; do not merge model logs with recognized content.
with contextlib.redirect_stdout(sys.stderr):
    from paddleocr import PaddleOCR
    engine = PaddleOCR(ocr_version="PP-OCRv5", lang="en" if a.language == "eng" else a.language,
                       device="cpu", cpu_threads=1, enable_mkldnn=False,
                       text_det_limit_side_len=960, text_det_limit_type="max",
                       use_doc_orientation_classify=False,
                       use_doc_unwarping=False, use_textline_orientation=False,
                       text_rec_score_thresh=0.0)
    results = list(engine.predict(a.image))
print("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext")
line = 0
for result in results:
    data = result.json
    if isinstance(data, str):
        data = json.loads(data)
    data = data.get("res", data)
    texts, scores = data["rec_texts"], data["rec_scores"]
    polygons = data.get("rec_polys")
    if polygons is None:
        raise ValueError("This PaddleOCR version does not provide rec_polys; no coordinates will be invented")
    if len(texts) != len(scores) or len(texts) != len(polygons):
        raise ValueError("PaddleOCR geometry/text mismatch")
    for text, score, polygon in zip(texts, scores, polygons):
        line += 1
        xs, ys = [p[0] for p in polygon], [p[1] for p in polygon]
        left, top = max(0, int(min(xs))), max(0, int(min(ys)))
        right, bottom = int(max(xs)), int(max(ys))
        text = text.replace("\t", " ").replace("\n", " ")
        print(f"5\t1\t1\t1\t{line}\t1\t{left}\t{top}\t{right-left}\t{bottom-top}\t{float(score)*100}\t{text}")
