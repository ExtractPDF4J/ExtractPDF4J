/**
 * Additive evidence-first document intelligence for unified OCR.
 *
 * <p>Start with {@link com.extractpdf4j.ocr.OcrDocument#intelligence()},
 * {@link com.extractpdf4j.ocr.OcrDocument#semanticIntelligence()} or
 * {@link com.extractpdf4j.ocr.OcrDocument#businessIntelligence()} after a
 * single parse. These projections retain original source observations, their
 * page coordinates and separate recognition/association evidence.</p>
 *
 * <p>{@link com.extractpdf4j.intelligence.IntelligenceValue} distinguishes
 * observed, derived and unresolved values. Derived amounts retain their
 * inputs; ambiguous or missing values are not guessed. Reconciliation is a
 * comparison, not a balancing correction. Semantic confidence scores do not
 * certify recognition accuracy, and business links do not adjudicate claims.</p>
 *
 * <p>Use {@link com.extractpdf4j.intelligence.DocumentIntelligenceJson} to
 * export versioned strict, semantic or business JSON. The legacy OCR and
 * table schemas remain available separately.</p>
 */
package com.extractpdf4j.intelligence;
