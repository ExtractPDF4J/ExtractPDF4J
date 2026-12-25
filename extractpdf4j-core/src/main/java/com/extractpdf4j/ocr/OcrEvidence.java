package com.extractpdf4j.ocr;

import java.util.List;

/** Raw OCR evidence. Page boxes use top-left rendered-page points (72 points/inch). */
public record OcrEvidence(int page, double dpi, String engine, List<Field> fields,
                          List<OcrEngine.Box> tableRegions, List<String> warnings, OcrLayout layout) {
    public OcrEvidence(int page,double dpi,String engine,List<Field> fields,List<OcrEngine.Box> tableRegions,List<String> warnings) {
        this(page,dpi,engine,fields,tableRegions,warnings,OcrLayout.empty());
    }
    public OcrEvidence {
        fields = List.copyOf(fields); tableRegions = List.copyOf(tableRegions); warnings = List.copyOf(warnings);
    }
    public enum Status { SINGLE_PASS, CONFIRMED, REVIEW_REQUIRED }
    public record Observation(String engine, String text, double confidence, int psm, OcrEngine.ConfidenceScope confidenceScope) {
        public Observation(String engine, String text, double confidence, int psm) {
            this(engine,text,confidence,psm,OcrEngine.ConfidenceScope.WORD);
        }
    }
    public record Field(String rawText, OcrEngine.Box sourceBox, double confidence,
                        Status status, List<Observation> observations, String reason,
                        OcrEngine.ConfidenceScope confidenceScope, OcrEngine.Granularity granularity, List<OcrImageOptions.Point> sourcePolygon) {
        public Field(String rawText,OcrEngine.Box sourceBox,double confidence,Status status,List<Observation> observations,String reason,OcrEngine.ConfidenceScope confidenceScope,OcrEngine.Granularity granularity) {
            this(rawText,sourceBox,confidence,status,observations,reason,confidenceScope,granularity,List.of());
        }
        public Field(String rawText, OcrEngine.Box sourceBox, double confidence, Status status, List<Observation> observations, String reason) {
            this(rawText,sourceBox,confidence,status,observations,reason,OcrEngine.ConfidenceScope.WORD,OcrEngine.Granularity.WORD);
        }
        public Field { observations = List.copyOf(observations);sourcePolygon=List.copyOf(sourcePolygon); }
    }
    public boolean requiresReview() { return fields.stream().anyMatch(f -> f.status() == Status.REVIEW_REQUIRED) || !warnings.isEmpty(); }
}
