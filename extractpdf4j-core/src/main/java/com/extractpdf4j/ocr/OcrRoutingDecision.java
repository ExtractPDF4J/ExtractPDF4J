package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.ParserSelection;
import java.util.List;

/** Per-page Hybrid routing is an explicit decision, not an OCR accuracy estimate. */
public record OcrRoutingDecision(int page,ParserSelection parser,String reason,List<String> warnings,List<Candidate> alternatives) {
    public record Candidate(ParserSelection parser,String rawCsv) {}
    public OcrRoutingDecision(int page,ParserSelection parser,String reason,List<String> warnings){this(page,parser,reason,warnings,List.of());}
    public OcrRoutingDecision {warnings=List.copyOf(warnings);alternatives=List.copyOf(alternatives);}
}
