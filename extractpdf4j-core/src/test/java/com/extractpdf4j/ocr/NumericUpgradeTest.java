package com.extractpdf4j.ocr;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NumericUpgradeTest {
    private static OcrDocument.Page page(String label,String text,String... readings) {
        var observations=new ArrayList<OcrEvidence.Observation>();
        observations.add(new OcrEvidence.Observation("fixture",text,46,3));
        for(String reading:readings)observations.add(new OcrEvidence.Observation("fixture",reading,93,7));
        var a=new OcrEvidence.Field(label+":",new OcrEngine.Box(5,2,60,12),95,
                OcrEvidence.Status.SINGLE_PASS,List.of(),"");
        var b=new OcrEvidence.Field(text,new OcrEngine.Box(70,2,40,12),46,
                OcrEvidence.Status.REVIEW_REQUIRED,observations,"");
        return new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",List.of(a,b),List.of(),List.of()));
    }

    @Test void correctionIsTraceableAndCannotInheritRawCalibration() {
        var profile=new OcrConfidenceProfile("development","fixture","1","test",
                List.of(new OcrConfidenceProfile.Bin(0,101,80,77)));
        for(String text:List.of("1O.50","I0.50","10.S0")) {
            var p=page("Total",text,"10.50");
            var f=p.fields().get(0);
            assertEquals("10.50",f.value());
            assertTrue(f.requiresReview());
            assertEquals(text,p.evidence().fields().get(1).rawText());
            assertTrue(profile.estimate(p,f).isEmpty());
            assertEquals("NUMERIC_RETRY",p.validations().get(0).code());
        }
    }

    @Test void noGuessingOrIdentifierMutation() {
        assertEquals("1O.50",page("Total","1O.50").fields().get(0).value());
        assertEquals("1O.50",page("Total","1O.50","10.50","18.50").fields().get(0).value());
        assertEquals("IO.50",page("Total","IO.50","10.50").fields().get(0).value());
        assertEquals("1O.50",page("Invoice number","1O.50","10.50").fields().get(0).value());
    }
}
