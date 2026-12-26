package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.List;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Replace geometric layout analysis with a locally installed trained layout provider if desired. */
@FunctionalInterface
public interface OcrLayoutEngine {
    OcrLayout analyze(BufferedImage image, List<Word> words);
    /** Provider-aware analysis; existing custom layout lambdas keep their contract. */
    default OcrLayout analyze(BufferedImage image,Result result){return analyze(image,result.words());}
}
