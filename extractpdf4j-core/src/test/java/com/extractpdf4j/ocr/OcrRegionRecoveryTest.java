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
}
