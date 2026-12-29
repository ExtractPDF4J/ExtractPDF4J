package com.extractpdf4j.ocr;

import com.extractpdf4j.annotations.*;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class OcrDocumentTest {
    private static final BufferedImage IMAGE=new BufferedImage(700,600,BufferedImage.TYPE_BYTE_GRAY);
    static {
        var g=IMAGE.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,700,600);g.dispose();
    }
    private static OcrEvidence evidence(String... lines) {
        List<OcrEvidence.Field> fields=new ArrayList<>();
        for(int i=0;i<lines.length;i++) fields.add(new OcrEvidence.Field(lines[i],new Box(30,20+i*25,350,12),95,
                OcrEvidence.Status.SINGLE_PASS,List.of(),"Synthetic"));
        return new OcrEvidence(1,72,"fixture",fields,List.of(),List.of());
    }
    private static Field get(Page page,String key) {
        return page.fields().stream().filter(f->f.key().equals(key)).findFirst().orElseThrow();
    }
    @Test void recognizesMedicalReceiptAndRetainsUnknownFields() {
        Page p=new OcrDocumentAnalyzer().analyze(evidence("GP receipt","Name of Patient: Test Patient",
                "Practitioner: Test Doctor","Consultation date: 25/12/2026",
                "Subtotal: $50.00","GST: $7.50","Total amount: $57.50","Amount received: $57.50",
                "Custom visit reference: Z-001","Custom visit reference: Z-002"));
        assertEquals(Type.MEDICAL_RECEIPT,p.classification().type());
        assertEquals("Test Patient",get(p,"patient_name").value());
        assertEquals("Test Doctor",get(p,"provider").value());
        assertEquals("$57.50",get(p,"amount_paid").value());
        assertEquals(2,p.fields().stream().filter(f->f.key().equals("custom_visit_reference")).count());
        assertEquals(ValidationStatus.PASSED,p.validations().get(0).status());
        assertTrue(p.evidence().layout().tables().isEmpty());
        assertTrue(p.text().contains("Custom visit reference: Z-002"));
        assertEquals(List.of(1),get(p,"patient_name").tokenIndices());
    }
    @Test void keepsUnlabelledNarrativeAndDoesNotInventClinicalFacts() {
        Page p=new OcrDocumentAnalyzer().analyze(evidence("A note about a routine appointment.","No additional information was supplied."));
        assertEquals(Type.UNKNOWN,p.classification().type());
        assertTrue(p.fields().isEmpty());
        assertTrue(p.text().contains("routine appointment"));
    }
    @Test void discoversMultipleKnownFieldsOnOneLineAndFlagsAmbiguousDates() {
        Page p=new OcrDocumentAnalyzer().analyze(evidence("Patient: TEST PERSON Date of birth: 01/02/1990"));
        assertEquals("TEST PERSON",get(p,"patient_name").value());
        assertEquals("01/02/1990",get(p,"date_of_birth").value());
        assertTrue(p.validations().stream().anyMatch(v->v.code().equals("DATE_FORMAT") && v.status()==ValidationStatus.UNVERIFIED));
        assertTrue(get(p,"date_of_birth").requiresReview());
    }
    @Test void flagsArithmeticDisagreementAndKeepsRawAmounts() {
        Page p=new OcrDocumentAnalyzer().analyze(evidence("Tax invoice","Subtotal: $10.00","Tax: $2.00","Total: $13.00"));
        assertEquals(ValidationStatus.FAILED,p.validations().get(0).status());
        assertTrue(p.requiresReview());
        assertEquals("$13.00",get(p,"total").value());
    }
    @Test void noReconciliationAcrossDifferentCurrencies() {
        Page p=new OcrDocumentAnalyzer().analyze(evidence("Subtotal: NZD 10.00","Tax: AUD 2.00","Total: NZD 12.00"));
        assertTrue(p.validations().isEmpty());
    }
    @Test void supportsCustomAliasesAndPreservesOriginalLabel() {
        Page p=new OcrDocumentAnalyzer(Map.of("visit ref","encounter_id")).analyze(evidence("Visit Ref: SYNTHETIC-12"));
        assertEquals("Visit Ref",get(p,"encounter_id").label());
        assertEquals("SYNTHETIC-12",get(p,"encounter_id").value());
    }
    @Test void spatialAssociationsRequireReviewAndMissingValuesRemainMissing() {
        var f=new ArrayList<OcrEvidence.Field>();
        f.add(token("Surname",30,20,55));
        f.add(token("EXAMPLE",30,36,65));
        f.add(token("Date of birth",30,90,90));
        Page p=new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",f,List.of(),List.of()));
        assertEquals("EXAMPLE",get(p,"surname").value());
        assertTrue(get(p,"surname").requiresReview());
        assertFalse(p.fields().stream().anyMatch(x->x.key().equals("date_of_birth")));
    }
    private static OcrEvidence.Field token(String text,int x,int y,int w) {
        return new OcrEvidence.Field(text,new Box(x,y,w,12),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"Synthetic");
    }
    @Test void formLikeAlignedGridIsNotPublishedAsTable() {
        var tokens=List.of(token("Surname",30,20,60),token("EXAMPLE",240,20,90),
                token("Given names",30,45,80),token("TEST",240,45,70),
                token("Nationality",30,70,70),token("ZZZ",240,70,60));
        List<OcrLayout.Cell> cells=new ArrayList<>();
        for(int i=0;i<tokens.size();i++)cells.add(new OcrLayout.Cell(i/2,i%2,1,1,tokens.get(i).sourceBox(),tokens.get(i).rawText(),List.of(i)));
        var box=new Box(30,20,300,62);
        var grid=new OcrLayout.Grid(OcrLayout.Kind.BORDERLESS_TABLE,box,3,2,cells,List.of());
        var layout=new OcrLayout(List.of(new OcrLayout.Block(OcrLayout.Kind.BORDERLESS_TABLE,box,"Surname\tEXAMPLE\nGiven names\tTEST\nNationality\tZZZ",List.of(0,1,2,3,4,5),0)),List.of(grid),List.of());
        Page p=new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",tokens,List.of(box),List.of(),layout));
        assertTrue(p.evidence().layout().tables().isEmpty());
        assertEquals("EXAMPLE",get(p,"surname").value());
        assertEquals(6,p.evidence().fields().size());
    }
    @Test void validatesSyntheticTd3AndRetainsFailure() {
        String a="P<ZZZEXAMPLE<<TEST"+"<".repeat(26);
        assertEquals(44,a.length());
        String doc="ZZ0000001", birth="900101", expiry="350101", optional="<".repeat(14);
        String b=doc+digit(doc)+"ZZZ"+birth+digit(birth)+"X"+expiry+digit(expiry)+optional+digit(optional);
        b+=digit(b.substring(0,10)+b.substring(13,20)+b.substring(21,43));
        var analyzer=new OcrDocumentAnalyzer();
        Page valid=analyzer.analyze(evidence("Passport no: "+doc,a,b));
        assertEquals(Type.PASSPORT,valid.classification().type());
        assertEquals(doc,get(valid,"mrz_document_number").value());
        assertEquals(ValidationStatus.PASSED,valid.validations().get(0).status());
        Page invalid=analyzer.analyze(evidence(a,b.substring(0,43)+(b.endsWith("0")?"1":"0")));
        assertEquals(ValidationStatus.FAILED,invalid.validations().get(0).status());
        assertTrue(get(invalid,"mrz_document_number").requiresReview());
    }
    private static int digit(String s) {
        int sum=0;int[] w={7,3,1};
        for(int i=0;i<s.length();i++){char c=s.charAt(i);sum+=(c=='<'?0:Character.isDigit(c)?c-'0':c-'A'+10)*w[i%3];}
        return sum%10;
    }
    private static OcrEngine fakeEngine() {
        return new OcrEngine() {
            public String id(){return "fixture";}
            public Result recognize(Request r) {
                return new Result(id(),List.of(new Word("Patient: Fictional Patient",96,new Box(30,20,200,12),1,1,1,1),
                        new Word("Visit reference: SYN-"+r.page(),96,new Box(30,50,180,12),1,1,2,1)));
            }
        };
    }
    @Test void unifiedParserWorksForImagesAndMultiplePdfPages() throws IOException {
        var parser=new IntelligentOcrParser().dpi(72).ocrEngine(fakeEngine());
        var image=parser.parseDocument(IMAGE,72);
        assertTrue(image.tables().isEmpty());
        assertEquals("Fictional Patient",get(image.pages().get(0),"patient_name").value());
        assertTrue(OcrDocumentJson.export(image).contains("\"mode\":\"OCR\""));
        try(PDDocument pdf=new PDDocument()){
            pdf.addPage(new PDPage());pdf.addPage(new PDPage());
            var document=parser.parseDocument(pdf);
            assertEquals(2,document.pages().size());
            assertEquals("SYN-2",get(document.pages().get(1),"visit_reference").value());
            assertTrue(parser.pages("1").parse(pdf).isEmpty());
            assertEquals(1,parser.document().pages().size());
            assertThrows(IOException.class,()->parser.pages("1-2147483647").parseDocument(pdf));
            assertTrue(parser.document().pages().isEmpty());
        }
    }
    @Test void subsamplingOptionPreservesPageGeometryAndEvidence() throws IOException {
        try(PDDocument pdf=new PDDocument()){
            var page=new PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(360,240));
            pdf.addPage(page);
            var raster=new BufferedImage(1800,1200,BufferedImage.TYPE_INT_RGB);
            var graphics=raster.createGraphics();
            try {
                graphics.setColor(java.awt.Color.WHITE);
                graphics.fillRect(0,0,1800,1200);
                graphics.setColor(java.awt.Color.BLACK);
                graphics.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,60));
                graphics.drawString("Patient: Fictional Patient",150,150);
            } finally {graphics.dispose();}
            var embedded=org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(pdf,raster);
            try(var content=new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf,page)){
                content.drawImage(embedded,0,0,360,240);
            } finally {raster.flush();}
            OcrEngine geometryCheckingEngine=new OcrEngine(){
                @Override public String id(){return "fixture";}
                @Override public Result recognize(Request request) throws IOException {
                    assertEquals(360,request.image().getWidth());
                    assertEquals(240,request.image().getHeight());
                    return fakeEngine().recognize(request);
                }
            };
            for(boolean enabled:List.of(true,false)){
                var doc=new IntelligentOcrParser().dpi(72).renderSubsampling(enabled)
                    .ocrEngine(geometryCheckingEngine).ocrOptions(OcrOptions.defaults())
                    .pageRecovery(false).visualArtifacts(false).parseDocument(pdf);
                assertEquals(1,doc.pages().size());
                assertEquals("Fictional Patient",get(doc.pages().get(0),"patient_name").value());
            }
        }
    }
    @Test void respectsPixelBudgetBeforeRecognition() {
        var parser=new IntelligentOcrParser().ocrEngine(fakeEngine())
                .ocrOptions(new OcrOptions(false,false,true,75,0,7,1000,Content.PRINTED));
        assertThrows(IOException.class,()->parser.parseDocument(IMAGE,72));
    }
    @ExtractPdfConfig(parser=ParserMode.OCR)
    private static class Config {}
    @Test void annotationSupportsUnifiedModeWithoutChangingLegacyEnum() {
        assertInstanceOf(IntelligentOcrParser.class,ExtractPdfAnnotations.parserFrom(Config.class));
        assertEquals(ParserMode.OCRSTREAM,ParserMode.valueOf("OCRSTREAM"));
    }
}
