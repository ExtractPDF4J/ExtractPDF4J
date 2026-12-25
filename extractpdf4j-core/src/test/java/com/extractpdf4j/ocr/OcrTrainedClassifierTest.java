package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.util.List;
import static com.extractpdf4j.ocr.OcrDocument.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrTrainedClassifierTest {
    @Test void trainsOnLabeledExamplesAndRejectsUnknownAndAmbiguous(){
        var m=OcrTrainedDocumentClassifier.train(List.of(
          new OcrTrainedDocumentClassifier.Example(MEDICAL_RECORD,"clinical encounter patient symptoms treatment diagnosis"),
          new OcrTrainedDocumentClassifier.Example(MEDICAL_RECORD,"patient clinical assessment encounter treatment symptoms"),
          new OcrTrainedDocumentClassifier.Example(LEGAL_DOCUMENT,"agreement contractual obligations parties confidentiality"),
          new OcrTrainedDocumentClassifier.Example(LEGAL_DOCUMENT,"contractual agreement parties confidentiality termination")), .36,.15);
        assertEquals(MEDICAL_RECORD,m.predict("clinical patient encounter treatment assessment").orElseThrow().type());
        assertEquals(LEGAL_DOCUMENT,m.predict("contractual agreement confidentiality obligations parties").orElseThrow().type());
        assertTrue(m.predict("mountain polar astronomy galaxy sunshine").isEmpty());
        assertTrue(m.predict("clinical patient encounter treatment contractual agreement parties confidentiality").isEmpty());
        var evidence=new OcrEvidence(1,72,"fictional",List.of(),List.of(),List.of());
        var page=new OcrDocument.Page(1,new OcrDocument.Classification(UNKNOWN,List.of()),"clinical patient encounter treatment assessment",List.of(),List.of(),evidence);
        var predicted=m.suggest(page);
        assertEquals(MEDICAL_RECORD,predicted.classification().type());assertTrue(predicted.requiresReview());
        assertSame(evidence,predicted.evidence());
        var rule=new OcrDocument.Page(1,new OcrDocument.Classification(PASSPORT,List.of()),page.text(),List.of(),List.of(),evidence);
        assertSame(rule,m.suggest(rule));
    }
}
