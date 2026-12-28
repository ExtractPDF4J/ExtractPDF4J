#!/usr/bin/env python3
"""Optional local PP-OCRv5 word-alignment adapter. Model weights must be provisioned separately."""
import argparse
import contextlib
import json
import math
import sys


def regions(data):
    """Keep actual model word alignments; retain line-level scores with explicit provenance."""
    data = data.get("res", data)
    texts, scores, polygons = data["rec_texts"], data["rec_scores"], data.get("rec_polys")
    if polygons is None or len(texts) != len(scores) or len(texts) != len(polygons):
        raise ValueError("PaddleOCR geometry/text mismatch; coordinates will not be invented")
    word_texts, word_boxes = data.get("text_word"), data.get("text_word_boxes")
    if (word_texts is None) != (word_boxes is None):
        raise ValueError("PaddleOCR word-alignment metadata is incomplete")
    if word_texts is not None and (len(word_texts) != len(texts) or len(word_boxes) != len(texts)):
        raise ValueError("PaddleOCR word/line count mismatch")
    for line, (text, score, polygon) in enumerate(zip(texts, scores, polygons), 1):
        confidence = float(score) * 100
        if not math.isfinite(confidence) or not 0 <= confidence <= 100:
            raise ValueError("Invalid model confidence")
        # Alignment metadata sometimes omits characters, e.g. punctuation in cursive
        # or connected groups. Never replace the actual recognized line with a
        # lossy set of word fragments. Preserve its real line box and LINE scope.
        aligned = word_texts[line-1] if word_texts is not None else None
        if aligned and len(aligned) != len(word_boxes[line-1]):
            raise ValueError("PaddleOCR word geometry/text mismatch")
        if aligned and "".join("".join(str(w).split()) for w in aligned) == "".join(str(text).split()):
            for index, (word, box) in enumerate(zip(word_texts[line-1], word_boxes[line-1]), 1):
                if len(box) != 4:
                    raise ValueError("Expected model word box [left, top, right, bottom]")
                yield line, index, word, confidence, box, "WORD"
        else:
            xs, ys = [p[0] for p in polygon], [p[1] for p in polygon]
            yield line, 1, text, confidence, [min(xs), min(ys), max(xs), max(ys)], "LINE"


def provisioned_model_name(directory):
    """Explicit name prevents newer Paddle defaults silently selecting a different family."""
    from pathlib import Path
    import yaml
    with (Path(directory) / "inference.yml").open(encoding="utf-8") as config:
        name = yaml.safe_load(config)["Global"]["model_name"]
    if not isinstance(name, str) or not name.strip():
        raise ValueError("Missing provisioned model name")
    return name


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--image", required=True)
    p.add_argument("--language", default="en")
    p.add_argument("--det-model-dir")
    p.add_argument("--rec-model-dir")
    p.add_argument("--det-limit", type=int, default=960,
                   help="Maximum detection image side; opt-in higher resolution for small handwriting (960..1920)")
    p.add_argument("--textline-orientation", action="store_true",
                   help="Optional local text-line orientation classifier (requires separately provisioned classifier)")
    p.add_argument("--orientation-model-dir")
    a = p.parse_args()
    if bool(a.det_model_dir) != bool(a.rec_model_dir):
        p.error("Both provisioned model directories are required")
    if not 960 <= a.det_limit <= 1920:
        p.error("--det-limit must be between 960 and 1920")
    if a.textline_orientation != bool(a.orientation_model_dir):
        p.error("Text-line orientation requires a provisioned local classifier directory")
    model_options = {}
    if a.det_model_dir:
        from pathlib import Path
        import os
        if not Path(a.det_model_dir).is_dir() or not Path(a.rec_model_dir).is_dir():
            p.error("Provisioned local model directories do not exist")
        os.environ.setdefault("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK", "True")
        model_options = {"text_detection_model_dir": a.det_model_dir,
                         "text_recognition_model_dir": a.rec_model_dir,
                         "text_detection_model_name": provisioned_model_name(a.det_model_dir),
                         "text_recognition_model_name": provisioned_model_name(a.rec_model_dir)}
    if a.orientation_model_dir:
        from pathlib import Path
        if not Path(a.orientation_model_dir).is_dir():
            p.error("Provisioned orientation model directory does not exist")
        model_options["textline_orientation_model_dir"] = a.orientation_model_dir
        model_options["textline_orientation_model_name"] = provisioned_model_name(a.orientation_model_dir)
    with contextlib.redirect_stdout(sys.stderr):
        from paddleocr import PaddleOCR
        engine = PaddleOCR(ocr_version="PP-OCRv5", lang="en" if a.language == "eng" else a.language,
                           device="cpu", cpu_threads=1, enable_mkldnn=False,
                           text_det_limit_side_len=a.det_limit, text_det_limit_type="max",
                           use_doc_orientation_classify=False, use_doc_unwarping=False,
                           use_textline_orientation=a.textline_orientation, return_word_box=True, text_rec_score_thresh=0.0, **model_options)
        results = list(engine.predict(a.image))
    print("level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\tconfidence_scope\tgranularity")
    line_offset = 0
    for result in results:
        data = result.json
        if isinstance(data, str):
            data = json.loads(data)
        last_line = 0
        for line, index, text, confidence, box, granularity in regions(data):
            if not all(math.isfinite(float(v)) for v in box) or box[2] < box[0] or box[3] < box[1]:
                raise ValueError("Invalid word geometry")
            left, top = max(0, math.floor(box[0])), max(0, math.floor(box[1]))
            right, bottom = math.ceil(box[2]), math.ceil(box[3])
            text = str(text).replace("\t", " ").replace("\n", " ").replace("\r", " ")
            if not text.strip():
                continue
            print(f"5\t1\t1\t1\t{line+line_offset}\t{index}\t{left}\t{top}\t{right-left}\t{bottom-top}\t{confidence}\t{text}\tLINE\t{granularity}")
            last_line = max(last_line, line)
        line_offset += last_line


if __name__ == "__main__":
    main()
