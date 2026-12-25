package com.extractpdf4j.ocr;

import java.util.List;

/** Explicit domain validation. Findings request review; validators never rewrite recognized text. */
@FunctionalInterface
public interface OcrTableValidator {
    record Issue(int row,int column,String code,String message) {public Issue {if(row< -1||column< -1||code==null||message==null)throw new IllegalArgumentException("Invalid table validation issue");}}
    List<Issue> validate(OcrLayout.Grid table);
}
