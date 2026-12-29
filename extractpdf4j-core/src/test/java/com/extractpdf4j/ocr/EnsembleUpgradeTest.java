package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class EnsembleUpgradeTest {
    private final List<OcrPageRecovery.Attempt> attempts=new ArrayList<>();
    private final List<String> calls=new ArrayList<>();
    private OcrRegionRouter.Route route(String name,String text){
        return new OcrRegionRouter.Route(new OcrEngine(){
            public String id(){return name;}
            public Result recognize(Request r)throws IOException{
                calls.add(name);
                if(text==null)throw new IOException("timeout");
                return new Result(name,List.of(new Word(text,95,new Box(20,20,12,8),1,1,1,1)));
            }
        },Content.PRINTED,7);
    }
    private OcrPageRecovery.Attempt vote(OcrRegionRouter.Route... routes)throws IOException{
        return RegionConsensus.read(List.of(routes),new BufferedImage(180,40,1),new Box(50,50,180,40),
                1,72,"eng",new OcrDocumentAnalyzer(),()->{},attempts,new ArrayList<>());
    }
    @Test void stopsAfterAgreementAndTranslatesEvidence()throws Exception{
        var agreed=vote(route("a","221"),route("b","221"),route("c","222"));
        assertEquals(List.of("a","b"),calls);
        var field=agreed.evidence().fields().get(0);
        assertEquals(70,field.sourceBox().x(),.01);
        assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,field.status());
    }
    @Test void requiresIndependentExactVotes()throws Exception{
        assertNull(vote(route("A","1.00"),route("a","1.00"),route("b","100")));
        assertEquals(2,attempts.size());
        assertNull(vote(route("c",null),route("d","100")));
        assertEquals("f",vote(route("e","10"),route("f","11"),route("g","11")).evidence().engine());
    }
    @Test void overlapRetainsPrimary()throws Exception{
        var field=new OcrEvidence.Field("weak",new Box(120,90,80,20),43,OcrEvidence.Status.REVIEW_REQUIRED,List.of(),"weak");
        var analyzer=new OcrDocumentAnalyzer();
        var page=analyzer.analyze(new OcrEvidence(1,72,"primary",List.of(field),List.of(),List.of()));
        var kind=OcrRegionRouter.RegionKind.WEAK_PRINTED;
        var router=new OcrRegionRouter(Map.of(kind,List.of(route("a","12"),route("b","12"))),(i,b,f,c)->kind,1);
        String key="extractpdf4j.ocr.ensemble",old=System.setProperty(key,"true");
        try{
            var result=router.recover(new BufferedImage(500,400,1),72,page,Content.PRINTED,"eng",analyzer,()->{});
            assertEquals(List.of(field),result.evidence().fields());
            assertEquals(2,result.recoveryAttempts().size());
            assertFalse(result.recoveryAttempts().get(0).selected());
        }finally{if(old==null)System.clearProperty(key);else System.setProperty(key,old);}
    }
}
