package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Ocr;
import java.io.IOException;
import java.nio.file.Files;
import javax.imageio.ImageIO;

/** Optional built-in provider; applications may inject a different engine. */
public final class TesseractOcrEngine implements OcrEngine {
    public String id() { return "tesseract"; }
    public Result recognize(Request request) throws IOException {
        if (!supportedContent().contains(request.content())) throw new IOException("Tesseract provider does not declare handwriting support");
        var file = Files.createTempFile("extractpdf4j-ocr-", ".png");
        try {
            if (!ImageIO.write(request.image(), "png", file.toFile())) throw new IOException("PNG encoder unavailable");
            var words = Ocr.ocrTsv(file.toString(), request.language(), String.valueOf(request.psm()));
            return new Result(id(), words.stream().map(w -> new Word(w.text, w.confidence,
                    new Box(w.left, w.top, w.width, w.height), w.block, w.par, w.line, w.word)).toList());
        } finally { Files.deleteIfExists(file); }
    }
}
