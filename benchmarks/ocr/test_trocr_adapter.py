import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location("trocr_tsv",Path(__file__).resolve().parents[2]/"tools/ocr_adapters/trocr_tsv.py")
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

class ReadingOrderTest(unittest.TestCase):
    def test_spanning_heading_staggered_two_columns_footer(self):
        boxes=[(235,57,335,69),(10,94,340,106),(10,62,125,74),(10,10,340,22),(235,37,345,49),(10,42,130,54)]
        self.assertEqual([3,5,2,4,0,1],module.reading_order(boxes))

    def test_unrelated_single_lines_do_not_become_columns(self):
        self.assertEqual([1,0],module.reading_order([(5,60,65,72),(200,15,280,27)]))

    def test_quarter_turn_mapping_round_trip(self):
        self.assertEqual((60,10,90,20),module.map_box((10,10,20,40),1,100,80))
        self.assertEqual((10,40,40,50),module.map_box((60,30,90,40),2,100,80))
        self.assertEqual((10,60,40,70),module.map_box((10,10,20,40),3,100,80))

    def test_orientation_uses_actual_line_axes(self):
        self.assertEqual(1,module.axis_turn([[(20,10),(30,10),(30,110),(20,110)]]))
        self.assertEqual(0,module.axis_turn([[(10,20),(110,20),(110,30),(10,30)]]))

    def test_all_line_indices_preserved(self):
        boxes=[(i*100,j*20,i*100+65,j*20+12) for j in range(8) for i in range(3)]
        self.assertEqual(list(range(len(boxes))),sorted(module.reading_order(boxes)))

    def test_nearby_word_fragments_merge_without_crossing_gutter(self):
        boxes=[(5,5,35,17),(40,6,80,19),(200,4,260,16),(10,32,65,44)]
        self.assertEqual([[0,1],[2],[3]],module.group_fragments(boxes))

    def test_empty_no_fabrication(self):
        self.assertEqual([],module.reading_order([]))

class SmallLineTest(unittest.TestCase):
    def test_bounded_enhancement_and_blank_abstention(self):
        from PIL import Image, ImageDraw
        crop = Image.new("RGB", (100, 18), "white")
        self.assertIs(module.enhance_line(crop), crop)
        ImageDraw.Draw(crop).line((8, 3, 82, 15), fill="black", width=2)
        original = crop.tobytes()
        self.assertEqual(module.enhance_line(crop).size, (300, 54))
        self.assertEqual(crop.tobytes(), original)
        large = Image.new("RGB", (8000, 40), "white")
        self.assertIs(module.enhance_line(large), large)

class RuntimeIsolationTest(unittest.TestCase):
    def test_runtime_rejects_external_encoder_before_loading_models(self):
        import contextlib
        import io
        from unittest.mock import patch
        with patch("sys.argv", ["trocr", "--model-dir", ".", "--encoder-onnx", "model.onnx"]):
            with contextlib.redirect_stderr(io.StringIO()) as err, self.assertRaises(SystemExit):
                module.main()
            self.assertIn("unrecognized arguments: --encoder-onnx", err.getvalue())

    def test_runtime_uses_original_pixels(self):
        obj = module.Recognizer.__new__(module.Recognizer)
        pixels = object()
        self.assertEqual({"pixel_values": pixels}, obj._inputs(pixels))
