package com.extractpdf4j.ocr;

import java.util.List;

/** Raw OCR evidence. Page boxes use top-left rendered-page points (72 points/inch). */
public record OcrEvidence(int page, double dpi, String engine, List<Field> fields,
                          List<OcrEngine.Box> tableRegions, List<String> warnings) {
    public OcrEvidence {
        fields = List.copyOf(fields); tableRegions = List.copyOf(tableRegions); warnings = List.copyOf(warnings);
    }
    public enum Status { SINGLE_PASS, CONFIRMED, REVIEW_REQUIRED }
    public record Observation(String engine, String text, double confidence, int psm) {}
    public record Field(String rawText, OcrEngine.Box sourceBox, double confidence,
                        Status status, List<Observation> observations, String reason) {
        public Field { observations = List.copyOf(observations); }
    }
    public boolean requiresReview() { return fields.stream().anyMatch(f -> f.status() == Status.REVIEW_REQUIRED) || !warnings.isEmpty(); }
}
