package com.extractpdf4j.ocr;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceLoader;

/** Register providers through META-INF/services/com.extractpdf4j.ocr.OcrEngine, or inject directly. */
public final class OcrEngines {
    private OcrEngines() {}
    public static Map<String, OcrEngine> discover() {
        Map<String, OcrEngine> engines = new LinkedHashMap<>();
        engines.put("tesseract", new TesseractOcrEngine());
        engines.put("paddleocr", new PaddleOcrEngine());
        engines.put("trocr", new TrocrOcrEngine());
        for (OcrEngine engine : ServiceLoader.load(OcrEngine.class)) {
            if (engines.putIfAbsent(engine.id(), engine) != null)
                throw new IllegalArgumentException("Duplicate OCR engine: " + engine.id());
        }
        return Map.copyOf(engines);
    }
    /** Route by declared content capability when no provider was explicitly configured. */
    public static OcrEngine forContent(OcrEngine.Content content) {
        String configured=System.getProperty("extractpdf4j.ocr.engine");
        if(configured!=null&&!configured.isBlank())return configured();
        var engines=discover();
        String id=content==OcrEngine.Content.PRINTED?"tesseract":
                content==OcrEngine.Content.HANDWRITTEN&&TrocrOcrEngine.provisioned()?"trocr":"paddleocr";
        return engines.get(id);
    }
    public static OcrEngine configured() {
        String id = System.getProperty("extractpdf4j.ocr.engine", "tesseract");
        OcrEngine engine = discover().get(id);
        if (engine == null) throw new IllegalArgumentException("OCR engine is not installed: " + id);
        return engine;
    }
}
