package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class OcrRegionRecoveryTest {
    @Test void retainsPrimaryAndMapsIndependentCropEvidence()throws Exception{
        var image=new BufferedImage(500,400,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,500,400);g.dispose();
        var field=new OcrEvidence.Field("unreliable",new Box(120,90,80,20),43,OcrEvidence.Status.REVIEW_REQUIRED,List.of(),"weak");
        var evidence=new OcrEvidence(1,72,"primary",List.of(field),List.of(),List.of());
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(evidence);
        var provider=new OcrEngine(){
            public String id(){return "test-neural";}
            public Set<Content> supportedContent(){return Set.of(Content.MIXED);}
            public Result recognize(Request r){
                assertEquals(Content.MIXED,r.content());assertTrue(r.image().getWidth()<500);
                return new Result(id(),List.of(new Word("Recovered",97,new Box(20,20,50,15),1,1,1,1)));
            }
        };
        var result=OcrRegionRecovery.recover(image,72,page,provider,"eng",analyzer,()->{});
        assertEquals("unreliable",result.evidence().fields().get(0).rawText());
        assertEquals(1,result.recoveryAttempts().size());
        var attempt=result.recoveryAttempts().get(0);assertFalse(attempt.selected());
        assertEquals("Recovered",attempt.evidence().fields().get(0).rawText());
        assertEquals(124,attempt.evidence().fields().get(0).sourceBox().x(),.01);
        assertEquals(94,attempt.evidence().fields().get(0).sourceBox().y(),.01);
        assertTrue(result.requiresReview());
    }
    @Test void paleInkWithShortStrokeBreaksIsReviewedWithoutInventingPrimaryText()throws Exception{
        var image=new BufferedImage(500,400,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(new java.awt.Color(244,244,244));g.fillRect(0,0,500,400);
        // Faint blue-grey glyph-like strokes; all brighter than the old global cutoff.
        g.setColor(new java.awt.Color(173,185,205));
        for(int x=80;x<=200;x+=20){
            g.fillRect(x,100,4,5);g.fillRect(x+2,107,4,5);
        }
        g.dispose();
        var evidence=new OcrEvidence(1,72,"primary",List.of(),List.of(),List.of());
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(evidence);
        var provider=new OcrEngine(){
            public String id(){return "review-fixture";}
            public Set<Content> supportedContent(){return Set.of(Content.MIXED);}
            public Result recognize(Request r){
                assertTrue(r.image().getWidth()<500);
                return new Result(id(),List.of(new Word("Candidate",80,new Box(10,3,40,8),1,1,1,1)));
            }
        };
        var result=OcrRegionRecovery.recover(image,72,page,provider,"eng",analyzer,()->{});
        assertTrue(result.evidence().fields().isEmpty());
        assertEquals(1,result.recoveryAttempts().size());
        assertFalse(result.recoveryAttempts().get(0).selected());
        assertTrue(result.requiresReview());
    }

    @Test void separatesUncoveredInkAcrossColumnGutter()throws Exception{
        var image=new BufferedImage(600,360,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,600,360);
        g.setColor(new java.awt.Color(173,185,205));
        for(int origin:new int[]{50,400})for(int x=origin;x<origin+90;x+=15){
            g.fillRect(x,100,4,5);g.fillRect(x+2,107,4,5);
        }
        g.dispose();
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(new OcrEvidence(1,72,"primary",List.of(),List.of(),List.of()));
        var provider=new OcrEngine(){
            public String id(){return "fixture-neural";}
            public Set<Content> supportedContent(){return Set.of(Content.MIXED);}
            public Result recognize(Request r){
                assertTrue(r.image().getWidth()<120,"A gutter must not be included in a handwriting crop");
                return new Result(id(),List.of(new Word("observed",90,new Box(5,4,35,8),1,1,1,1)));
            }
        };
        var recovered=OcrRegionRecovery.recover(image,72,page,provider,"eng",analyzer,()->{});
        assertEquals(2,recovered.recoveryAttempts().size());
        var x=recovered.recoveryAttempts().stream().map(a->a.evidence().fields().get(0).sourceBox().x()).toList();
        assertTrue(x.get(1)-x.get(0)>300);assertTrue(recovered.evidence().fields().isEmpty());
        assertTrue(recovered.recoveryAttempts().stream().noneMatch(OcrPageRecovery.Attempt::selected));
    }
    @Test void weakAdjacentCellCannotMergeWithNeighbouringValue()throws Exception{
        var image=new BufferedImage(300,200,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,300,200);g.dispose();
        var left=new Box(20,40,90,60);var right=new Box(110,40,90,60);
        var weak=new OcrEvidence.Field("weak",new Box(80,55,24,20),30,OcrEvidence.Status.REVIEW_REQUIRED,List.of(),"weak");
        var other=new OcrEvidence.Field("99.00",new Box(116,55,50,20),99,OcrEvidence.Status.SINGLE_PASS,List.of(),"strong");
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new Box(20,40,180,60),1,2,
                List.of(new OcrLayout.Cell(0,0,1,1,left,"weak",List.of(0)),new OcrLayout.Cell(0,1,1,1,right,"99.00",List.of(1))),List.of());
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(new OcrEvidence(1,72,"primary",List.of(weak,other),List.of(grid.box()),List.of(),new OcrLayout(List.of(),List.of(grid),List.of())));
        var provider=new OcrEngine(){
            public String id(){return "fixture-neural";}
            public Set<Content> supportedContent(){return Set.of(Content.MIXED);}
            public Result recognize(Request r){
                assertTrue(r.image().getWidth()<=44);
                return new Result(id(),List.of(new Word("review",90,new Box(10,10,20,12),1,1,1,1)));
            }
        };
        var recovered=OcrRegionRecovery.recover(image,72,page,provider,"eng",analyzer,()->{});
        assertEquals(1,recovered.recoveryAttempts().size());
        var box=recovered.recoveryAttempts().get(0).evidence().fields().get(0).sourceBox();
        assertTrue(box.x()+box.width()<110,"review observation must remain in the weak cell");
        assertEquals("99.00",recovered.evidence().fields().get(1).rawText());
    }
    @Test void spanningHandwrittenLineIsRetriedAsIndependentCellObservations()throws Exception{
        var image=new BufferedImage(300,180,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,300,180);g.dispose();
        var line=new OcrEvidence.Field("Item 99.00",new Box(30,55,150,25),90,
                OcrEvidence.Status.REVIEW_REQUIRED,List.of(),"line-level",ConfidenceScope.LINE,Granularity.LINE);
        var left=new Box(20,40,90,60);var right=new Box(110,40,90,60);
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new Box(20,40,180,60),1,2,
                List.of(new OcrLayout.Cell(0,0,1,1,left,"",List.of()),new OcrLayout.Cell(0,1,1,1,right,"",List.of())),List.of());
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(new OcrEvidence(1,72,"primary",List.of(line),List.of(grid.box()),List.of(),new OcrLayout(List.of(),List.of(grid),List.of())));
        var provider=new OcrEngine(){
            public String id(){return "fixture-neural";}
            public Set<Content> supportedContent(){return Set.of(Content.MIXED);}
            public Result recognize(Request r){
                assertTrue(r.image().getWidth()<90);
                return new Result(id(),List.of(new Word("Candidate",90,new Box(10,4,40,10),1,1,1,1)));
            }
        };
        var recovered=OcrRegionRecovery.recover(image,72,page,provider,"eng",analyzer,()->{});
        assertEquals(2,recovered.recoveryAttempts().size());
        var boxes=recovered.recoveryAttempts().stream().map(a->a.evidence().fields().get(0).sourceBox()).toList();
        assertTrue(boxes.get(0).x()+boxes.get(0).width()<110);assertTrue(boxes.get(1).x()>110);
        assertEquals("Item 99.00",recovered.evidence().fields().get(0).rawText());
        assertTrue(recovered.recoveryAttempts().stream().noneMatch(OcrPageRecovery.Attempt::selected));
    }
}
