package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/** Optional local PP-OCRv5 adapter; no Python/ML dependencies are installed by the Java library. */
public final class PaddleOcrEngine implements OcrEngine {
    public String id() { return "paddleocr"; }
    public Set<Content> supportedContent() { return Set.of(Content.PRINTED, Content.HANDWRITTEN, Content.MIXED); }
    public Result recognize(Request request) throws IOException {
        Path adapter=Path.of(System.getProperty("extractpdf4j.paddle.adapter", "tools/ocr_adapters/paddleocr_tsv.py"));
        if (!Files.isRegularFile(adapter)) throw new IOException("Install the local PaddleOCR adapter and set extractpdf4j.paddle.adapter");
        var command=List.of(System.getProperty("extractpdf4j.paddle.python", "python3"), adapter.toAbsolutePath().toString(),
                "--image", "{image}", "--language", "{language}");
        return new TsvCommandEngine(id(),command,supportedContent(),Duration.ofSeconds(120)).recognize(request);
    }
}
