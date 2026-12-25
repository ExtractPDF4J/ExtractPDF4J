package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/** Engine-neutral OCR contract. Coordinates are pixels of the supplied image. */
public interface OcrEngine {
    String id();
    default Set<Content> supportedContent() { return Set.of(Content.PRINTED); }
    Result recognize(Request request) throws IOException;

    enum Content { PRINTED, HANDWRITTEN, MIXED }
    enum ConfidenceScope { WORD, LINE, UNKNOWN }
    enum Granularity { WORD, LINE }
    record Box(double x, double y, double width, double height) {
        public Box {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width)
                    || !Double.isFinite(height) || !Double.isFinite(x+width) || !Double.isFinite(y+height) || width < 0 || height < 0)
                throw new IllegalArgumentException("Invalid OCR box");
        }
        public boolean contains(double px, double py) {
            return px >= x && py >= y && px <= x + width && py <= y + height;
        }
    }
    record Request(BufferedImage image, int page, double dpi, String language, int psm, Content content) {
        public Request {
            if (image == null || page < 1 || !Double.isFinite(dpi) || dpi <= 0
                    || language == null || content == null || psm < 0 || psm > 13)
                throw new IllegalArgumentException("Invalid OCR request");
        }
    }
    /** Confidence is engine-specific 0..100, or -1 when unavailable, not a probability. */
    record Word(String text, double confidence, Box box, int block, int paragraph, int line, int index,
                ConfidenceScope confidenceScope, Granularity granularity) {
        public Word(String text, double confidence, Box box, int block, int paragraph, int line, int index) {
            this(text, confidence, box, block, paragraph, line, index, ConfidenceScope.WORD, Granularity.WORD);
        }
        public Word {
            if (text == null || box == null || confidenceScope == null || granularity == null || !Double.isFinite(confidence)
                    || (confidence != -1 && (confidence < 0 || confidence > 100)))
                throw new IllegalArgumentException("Invalid OCR word");
        }
    }
    record Result(String engine, List<Word> words) {
        public Result {
            if (engine == null || engine.isBlank() || words == null) throw new IllegalArgumentException("Invalid OCR result");
            words = List.copyOf(words);
        }
    }
}
