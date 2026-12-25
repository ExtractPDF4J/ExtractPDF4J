package com.extractpdf4j.ocr;

/** Opt-in quality controls. Budgets are per page; defaults do not add OCR passes. */
public record OcrOptions(boolean deskew, boolean binarize, boolean tableRegions,
                         double minimumConfidence, int maxRetryRegions, int retryPsm, long maxPixels,
                         OcrEngine.Content content) {
    public OcrOptions {
        if (!Double.isFinite(minimumConfidence) || minimumConfidence < 0 || minimumConfidence > 100
                || maxRetryRegions < 0 || maxRetryRegions > 100 || retryPsm < 0 || retryPsm > 13
                || maxPixels < 1 || content == null) throw new IllegalArgumentException("Invalid OCR options");
    }
    public static OcrOptions defaults() { return new OcrOptions(false, false, false, 70, 0, 7, 40_000_000, OcrEngine.Content.PRINTED); }
    public static OcrOptions quality() { return new OcrOptions(true, false, true, 75, 8, 7, 40_000_000, OcrEngine.Content.PRINTED); }
    public OcrOptions withContent(OcrEngine.Content value) {
        return new OcrOptions(deskew, binarize, tableRegions, minimumConfidence, maxRetryRegions, retryPsm, maxPixels, value);
    }
}
