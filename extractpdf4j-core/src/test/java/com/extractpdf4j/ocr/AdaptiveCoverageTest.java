package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrDocument.Type.*;

class AdaptiveCoverageTest {
    @Test void borderlessShadowIsCorrectedWithoutMovingEvidence() {
        var image=new BufferedImage(640,360,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<360;y++)for(int x=0;x<640;x++)
            image.setRGB(x,y,(145+x/6)*0x010101);
        var decision=OcrAdaptivePreparation.propose(image,OcrImageOptions.none(),true,false);
        assertTrue(decision.options().normalizeIllumination());
        assertTrue(decision.options().documentCorners().isEmpty());
        var prepared=OcrPreprocessor.prepare(image,72,OcrOptions.defaults(),decision.options());
        var box=new OcrEngine.Box(100,50,30,20);
        assertEquals(box,prepared.sourceBox(box));
        assertTrue((prepared.image().getRGB(80,120)&255)>235);
        assertEquals(158,image.getRGB(80,120)&255);
        assertFalse(OcrAdaptivePreparation.propose(image,OcrImageOptions.none(),false,false)
                .options().normalizeIllumination());
    }

    @Test void uniformPaperAndColorAreLeftAlone() {
        var image=new BufferedImage(200,200,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<200;y++)for(int x=0;x<200;x++)image.setRGB(x,y,0xffffff);
        assertFalse(OcrAdaptivePreparation.unevenPaper(image));
        assertEquals(0,OcrPreprocessor.estimateSkew(image));
        for(int y=0;y<200;y++)for(int x=0;x<100;x++)image.setRGB(x,y,0xff8844);
        assertFalse(OcrAdaptivePreparation.unevenPaper(image));
    }

    @Test void defaultPhotographProbeOnlyActsOnSupportedBoundary() throws Exception {
        var photo=new BufferedImage(500,650,BufferedImage.TYPE_BYTE_GRAY);
        var polygon=new java.awt.Polygon(new int[]{55,455,430,30},new int[]{40,66,603,558},4);
        for(int y=0;y<photo.getHeight();y++)for(int x=0;x<photo.getWidth();x++)
            photo.getRaster().setSample(x,y,0,polygon.contains(x,y)?240:105);
        var decision=OcrAdaptivePreparation.proposePhotograph(photo,OcrImageOptions.none());
        assertEquals(4,decision.options().documentCorners().size());
        assertTrue(decision.options().normalizeIllumination());
        assertTrue(OcrAdaptivePreparation.proposePhotograph(photo,new OcrImageOptions(1,false,List.of())).options().documentCorners().isEmpty());
        var engine=new OcrEngine(){
            public String id(){return "fixture";}
            public java.util.Set<Content> supportedContent(){return java.util.Set.of(Content.PRINTED);}
            public Result recognize(Request request){
                return new Result(id(),List.of(new Word("Receipt",95,new Box(10,10,50,10),0,0,0,0)));
            }
        };
        var parser=new com.extractpdf4j.parsers.IntelligentOcrParser().ocrEngine(engine).pageRecovery(false).visualArtifacts(false);
        var page=parser.parseDocument(photo,150).pages().get(0);
        assertTrue(page.preparation().stream().anyMatch(n->n.contains("perspective correction")));
        var optOut=parser.adaptivePreparation(false,false).parseDocument(photo,150).pages().get(0);
        assertTrue(optOut.preparation().isEmpty());
        for(int y=0;y<photo.getHeight();y++)for(int x=0;x<photo.getWidth();x++)
            photo.getRaster().setSample(x,y,0,220+x/25);
        assertTrue(OcrAdaptivePreparation.proposePhotograph(photo,OcrImageOptions.none()).options().documentCorners().isEmpty());
    }

    private static List<OcrSemanticRecords.Record> rows(OcrDocument.Type type,String[] headers,String... values) {
        var cells=new ArrayList<OcrLayout.Cell>();
        var tokens=new ArrayList<OcrEvidence.Field>();
        for(int r=0;r<2;r++)for(int c=0;c<headers.length;c++) {
            var box=new OcrEngine.Box(100*c,20*r,90,15);
            String text=r==0?headers[c]:values[c];
            cells.add(new OcrLayout.Cell(r,c,1,1,box,text,List.of(tokens.size())));
            tokens.add(new OcrEvidence.Field(text,box,95,OcrEvidence.Status.SINGLE_PASS,List.of(),""));
        }
        var box=new OcrEngine.Box(0,0,headers.length*100,40);
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,box,2,headers.length,cells,List.of());
        var layout=new OcrLayout(List.of(),List.of(grid),List.of());
        var evidence=new OcrEvidence(1,72,"test",tokens,List.of(box),List.of(),layout);
        return new OcrDocument.Page(1,new OcrDocument.Classification(type,List.of()),"",
                List.of(),List.of(),evidence).records();
    }

    @Test void invoiceRetainsObservedAmountWithoutInventingUnitPrice() {
        String[] header={"Description","Qty","Amount"};
        var line=rows(INVOICE,header,"Parts","2","$73.11").get(0);
        assertEquals(OcrSemanticRecords.Kind.INVOICE_LINE,line.kind());
        assertTrue(line.requiresReview());
        assertFalse(line.values().containsKey("unit_price"));
        assertTrue(rows(UNKNOWN,header,"Parts","2","$73.11").isEmpty());
        assertTrue(rows(INVOICE,header,"Total","","$73.11").isEmpty());
    }

    @Test void bankNeedsExactlyOneObservedMovementWhenBalanceIsUnavailable() {
        String[] header={"Date","Description","Debit","Credit"};
        var row=rows(BANK_STATEMENT,header,"2026-09-01","Rent","25.00","").get(0);
        assertTrue(row.requiresReview());
        assertFalse(row.values().containsKey("balance"));
        assertEquals("25.00",row.values().get("debit").text());
        assertTrue(rows(BANK_STATEMENT,header,"2026-09-01","Rent","25.00","15.00").isEmpty());
        assertTrue(rows(UNKNOWN,header,"2026-09-01","Rent","25.00","").isEmpty());
    }

    @Test void moderateRotationNeedsUprightConfirmation() {
        String sideways="Rotate: 270\nOrientation confidence: 6.2";
        String upright="Rotate: 0\nOrientation confidence: 4.1";
        assertEquals(3,OcrAdaptivePreparation.selectOrientation(sideways,t->{
            assertEquals(3,t);
            return upright;
        }).orElseThrow());
        assertTrue(OcrAdaptivePreparation.selectOrientation(sideways,t->sideways).isEmpty());
        assertTrue(OcrAdaptivePreparation.selectOrientation(sideways,t->"").isEmpty());
        assertTrue(OcrAdaptivePreparation.selectOrientation(sideways,t->upright.replace("4.1","1.0")).isEmpty());
        assertTrue(OcrAdaptivePreparation.selectOrientation("Rotate: 35\nOrientation confidence: 14",
                t->fail("Malformed rotation must not trigger another probe")).isEmpty());
        assertEquals(3,OcrAdaptivePreparation.selectOrientation(sideways.replace("6.2","12"),
                t->fail("Strong orientation should use a single probe")).orElseThrow());
    }

    @Test void transactionHeaderNeedsSupportingStatementEvidence() {
        var tokens=new ArrayList<OcrEvidence.Field>();
        for(String row:List.of("Monthly statement","Date Particulars Credit Debit Balance","Opening balance 30.00")) {
            tokens.add(new OcrEvidence.Field(row,new OcrEngine.Box(0,tokens.size()*30,220,14),
                    95,OcrEvidence.Status.SINGLE_PASS,List.of(),""));
        }
        var analyzer=new OcrDocumentAnalyzer();
        assertEquals(BANK_STATEMENT,analyzer.analyze(new OcrEvidence(1,72,"test",tokens,
                List.of(),List.of())).classification().type());
        tokens.remove(2);
        assertNotEquals(BANK_STATEMENT,analyzer.analyze(new OcrEvidence(1,72,"test",tokens,
                List.of(),List.of())).classification().type());
    }
}
