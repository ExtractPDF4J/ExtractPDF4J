package com.extractpdf4j.ocr;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpatialBusinessRecordsTest {
    private static final class Fixture {
        final List<OcrEvidence.Field> tokens=new ArrayList<>();
        final List<OcrEngine.Box> upright=new ArrayList<>();
        final double scale, slope;
        Fixture(double scale,double slope){this.scale=scale;this.slope=slope;}
        void text(String text,double x,double y) {
            for(String word:text.split(" ")) {
                double width=word.length()*5.0*scale;
                var box=new OcrEngine.Box(x*scale,y*scale,width,10*scale);
                upright.add(box);
                var source=new OcrEngine.Box(box.x(),box.y()+slope*box.x(),box.width(),box.height());
                tokens.add(new OcrEvidence.Field(word,source,95,OcrEvidence.Status.SINGLE_PASS,List.of(),""));
                x+=word.length()*5.0+4;
            }
        }
        void row(String left,String right,double y,double rightEdge){
            text(left,20,y);
            double width=Arrays.stream(right.split(" ")).mapToDouble(w->w.length()*5+4).sum()-4;
            text(right,rightEdge-width,y);
        }
        OcrDocument.Page page(){
            return new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,300,"test",tokens,List.of(),List.of(),OcrLayout.empty(),upright));
        }
    }

    @Test void distortedMedicalReceiptWithUnrecognisedHeaderRecoversObservedItems() {
        Fixture f=new Fixture(1,.10);
        f.text("FICTIONAL HARBOUR CLINIC",20,15);
        f.text("Medical receipt",20,35);
        f.row("Receipt number:","TEST-GP-1042",60,260);
        f.row("Patient:","SAMPLE PATIENT",80,260);
        f.row("Visit date:","29/12/2026",100,260);
        f.row("Currency:","NZD",120,260);
        f.row("Payment method:","CARD",140,260);
        f.row("Descnption","Am0unt",170,260);
        f.row("GP consultation","50.00",190,260);
        f.row("Administration","7.50",210,260);
        f.row("Total paid:","NZD 57.50",245,260);
        f.row("Balance due:","NZD 0.00",265,260);
        var p=f.page();
        assertEquals(OcrDocument.Type.MEDICAL_RECEIPT,p.classification().type());
        assertTrue(p.evidence().layout().tables().isEmpty());
        assertEquals(2,p.records().size());
        assertEquals("GP consultation",p.records().get(0).values().get("description").text());
        assertEquals("7.50",p.records().get(1).values().get("amount").text());
        var a=p.records().get(1).values().get("amount");
        assertEquals(f.tokens.get(a.tokenIndices().get(0)).sourceBox(),a.sourceBox());
        assertTrue(p.records().stream().allMatch(OcrSemanticRecords.Record::requiresReview));
        assertEquals("FICTIONAL HARBOUR CLINIC",p.fields().stream().filter(v->v.key().equals("provider")).findFirst().orElseThrow().value());
        assertTrue(p.validations().stream().anyMatch(v->v.code().equals("ITEM_SUM_VS_AMOUNT_PAID")&&v.status()==OcrDocument.ValidationStatus.PASSED));
        String json=OcrDocumentJson.export(new OcrDocument(List.of(p)));
        assertTrue(json.contains("\"provenance\":\"spatial_line_item\""));
        assertTrue(json.contains("\"observedText\":\"7.50\""));
        assertTrue(json.contains("\"normalizedValue\":\"7.50\""));
    }

    @Test void headerlessRowsWithRightAlignedAmountsAndIndependentCurrencies() {
        for(double scale:new double[]{.75,2})for(String currency:List.of("AUD","EUR","CAD")) {
            Fixture f=new Fixture(scale,-.07);
            f.text("Receipt",20,10);
            f.row("Currency:",currency,40,250);
            f.row("Replacement filter","124.00",80,250);
            f.row("Installation labour","8.50",100,250);
            f.row("Total paid:",currency+" 132.50",135,250);
            var p=f.page();
            assertEquals(2,p.records().size(),currency+" "+scale);
            assertEquals("124.00",p.records().get(0).values().get("amount").text());
            assertEquals(-1,p.records().get(0).tableIndex());
        }
    }

    @Test void ambiguityAndMismatchPreventUnsupportedHeaderlessRecords(){
        for(String amount:List.of("9.00","4.00 5.00","USD 8.00")) {
            Fixture f=new Fixture(1,0);
            f.text("Receipt",20,10);
            f.row("Currency:","AUD",40,250);
            f.row("Filter","12.00",80,250);
            f.row("Labour",amount,100,250);
            f.row("Total paid:","AUD 20.00",135,250);
            assertTrue(f.page().records().isEmpty(),amount);
        }
    }

    @Test void dateAndOtherDocumentTypesAreNotLineItems(){
        Fixture f=new Fixture(1,0);
        f.text("Clinical notes",20,10);
        f.row("Patient:","SAMPLE PERSON",40,250);
        f.row("Temperature","37.00",80,250);
        f.row("Pulse","80.00",100,250);
        assertTrue(f.page().records().isEmpty());
    }

    @Test void headerlessInvoiceRequiresObservedSubtotalAndRetainsCurrency(){
        Fixture f=new Fixture(1,0);
        f.text("Invoice",20,10);
        f.row("Invoice number:","INV-784",35,250);
        f.row("Currency:","EUR",55,250);
        f.row("Consulting","84.00",85,250);
        f.row("Travel expenses","12.50",105,250);
        f.row("Subtotal:","EUR 96.50",140,250);
        f.row("Tax:","EUR 9.65",160,250);
        f.row("Total:","EUR 106.15",180,250);
        var p=f.page();
        assertEquals(OcrDocument.Type.INVOICE,p.classification().type());
        assertEquals(2,p.records().size());
        assertTrue(p.records().stream().allMatch(v->v.kind()==OcrSemanticRecords.Kind.INVOICE_LINE));
        assertTrue(p.validations().stream().anyMatch(v->v.code().equals("ITEM_SUM_VS_SUBTOTAL")&&v.status()==OcrDocument.ValidationStatus.PASSED));
    }

    @Test void entityGroupingUsesUprightGeometryButPreservesOriginalBoxes(){
        Fixture f=new Fixture(1,.25);
        f.text("NZD 42.00",20,30);
        var p=f.page();
        var entity=p.entities().stream().filter(e->e.kind()==OcrEntityExtractor.Kind.CURRENCY_AMOUNT).findFirst().orElseThrow();
        assertEquals("NZD 42.00",entity.observedText());
        assertEquals(List.of(0,1),entity.tokenIndices());
        assertEquals(f.tokens.get(0).sourceBox().y(),entity.sourceBox().y(),.0001);
    }

    @Test void constrainedCurrencyCorrectionPreservesOriginalAndFlagsUnverifiedValues(){
        for(String observed:List.of("N2D 0.00","ZZQ 0.00","USD 0.00")){
            Fixture f=new Fixture(1,0);
            f.text("Receipt",20,10);
            f.row("Currency:","NZD",40,250);
            f.row("Total paid:","NZD 12.00",80,250);
            f.row("Balance due:",observed,100,250);
            var p=f.page();
            var value=p.fields().stream().filter(v->v.key().equals("amount_due")).findFirst().orElseThrow();
            assertEquals(observed.startsWith("N2D")?"NZD 0.00":observed,value.value());
            assertTrue(value.requiresReview());
            assertTrue(p.validations().stream().anyMatch(v->v.code().equals(observed.startsWith("N2D")?"CURRENCY_CONTEXT":
                    observed.startsWith("USD")?"FINANCIAL_CURRENCY_MISMATCH":"FINANCIAL_FORMAT_UNVERIFIED")));
            assertTrue(OcrDocumentJson.export(new OcrDocument(List.of(p))).contains(observed));
        }
    }

    @Test void typedDistantCurrencyAndExplicitSummaryCanGroundUnmarkedAmounts(){
        for(boolean declaration:List.of(true,false)){
            Fixture f=new Fixture(1,0);
            f.text("Receipt",20,10);
            if(declaration)f.row("Currency:","CAD",40,550);
            f.row("Cable","23.50",80,550);
            f.row("Adapter","14.25",100,550);
            f.row("Total paid:","CAD 37.75",135,550);
            var p=f.page();
            if(declaration)assertEquals("CAD",p.fields().stream().filter(v->v.key().equals("payment_currency")).findFirst().orElseThrow().value());
            assertEquals(2,p.records().size());
        }
    }
}
