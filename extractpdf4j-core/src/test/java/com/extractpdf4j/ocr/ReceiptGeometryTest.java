package com.extractpdf4j.ocr;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptGeometryTest {
    private final List<OcrEvidence.Field> tokens=new ArrayList<>();

    private void word(String text,double x,double y,double slope,double scale) {
        double width=text.length()*6;
        var box=new OcrEngine.Box(x*scale,(y+slope*(x+width/2))*scale,width*scale,10*scale);
        tokens.add(new OcrEvidence.Field(text,box,95,OcrEvidence.Status.SINGLE_PASS,List.of(),""));
    }

    private OcrDocument.Page analyze(double slope,double scale,String price,String paid) {
        tokens.clear();
        String[][] rows={{"Shop Receipt",""},{"Receipt number:","AB-321"},{"Payment method:","Cash"},
                {"Currency:","AUD"},{"Service","Charge"},{"Bicycle repair","15.20"},{"Chain oil",price},
                {"Wheel alignment","10.10"},{"Total paid:","AUD "+paid}};
        for(int i=0;i<rows.length;i++) {
            int x=20;
            for(String w:rows[i][0].split(" ")) {
                word(w,x,50+30*i,slope,scale);
                x+=w.length()*6+5;
            }
            if(!rows[i][1].isEmpty())word(rows[i][1],240,50+30*i,slope,scale);
        }
        return new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,300,"test",tokens,List.of(),List.of()));
    }

    @Test void variedTiltScaleAndSourceEvidence() {
        for(double slope:new double[]{-.09,0,.11})for(double scale:new double[]{.75,2}) {
            var p=analyze(slope,scale,"12.00","37.30");
            assertEquals(OcrDocument.Type.RECEIPT,p.classification().type());
            assertEquals(3,p.records().size());
            var value=p.records().get(1).values().get("amount");
            assertEquals("12.00",value.text());
            assertEquals(tokens.get(value.tokenIndices().get(0)).sourceBox().x(),value.sourceBox().x(),.001);
            assertTrue(p.records().stream().allMatch(OcrSemanticRecords.Record::requiresReview));
            assertTrue(p.validations().stream().anyMatch(v->v.code().equals("RECEIPT_ITEMS_VS_PAID") &&
                    v.status()==OcrDocument.ValidationStatus.PASSED));
        }
    }

    @Test void ambiguousPriceCannotCreateGrid() {
        assertTrue(analyze(.08,1,"10.00 12.00","37.30").records().isEmpty());
    }

    @Test void mismatchedAmountIsPreserved() {
        var p=analyze(.08,1,"12.00","39.30");
        assertTrue(p.fields().stream().anyMatch(f->f.value().equals("AUD 39.30") && f.requiresReview()));
        assertTrue(p.validations().stream().anyMatch(v->v.code().equals("RECEIPT_ITEMS_VS_PAID") &&
                v.status()==OcrDocument.ValidationStatus.UNVERIFIED));
    }

    @Test void alternateMustAddMissingPaymentWithoutChangingObservedItems() {
        var complete=analyze(.08,1,"12.00","37.30");
        tokens.subList(tokens.size()-3,tokens.size()).clear();
        var missing=page();
        assertTrue(OcrPageRecovery.agreesOnReceipt(missing,complete));
        assertFalse(OcrPageRecovery.agreesOnReceipt(complete,complete));
        assertFalse(OcrPageRecovery.agreesOnReceipt(missing,analyze(.08,1,"14.00","39.30")));
    }

    private OcrDocument.Page page() {
        return new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,300,"test",tokens,List.of(),List.of()));
    }

    @Test void onlyInvalidCurrencyIsNormalizedAndEvidenceSurvives() {
        for(String prefix:List.of("AUX","AMD")) {
            analyze(.08,1,"12.00","37.30");
            word("Balance due:",20,320,.08,1);
            word(prefix+" 4.00",240,320,.08,1);
            var p=page();
            var due=p.fields().stream().filter(f->f.key().equals("amount_due")).findFirst().orElseThrow();
            assertEquals(prefix.equals("AMD")?"AMD 4.00":"AUD 4.00",due.value());
            assertTrue(due.requiresReview());
            assertEquals(prefix+" 4.00",p.evidence().fields().get(tokens.size()-1).rawText());
        }
    }
}
