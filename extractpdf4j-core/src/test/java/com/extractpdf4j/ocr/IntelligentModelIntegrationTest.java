package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class IntelligentModelIntegrationTest {
    @TempDir Path tmp;
    static Box b(double x,double y,double w,double h){return new Box(x,y,w,h);}
    static Word w(String value,double x,double y){return new Word(value,90,b(x,y,15,8),1,1,1,1);}
    static NeuralLayoutEngine.Detection d(String role,Box b){return new NeuralLayoutEngine.Detection(role,.95,b);}
    @Test void mergedTopologyIncludesEachObservedTokenOnce(){
        List<Word> words=List.of(w("a",5,5),w("b",55,5),w("footer",15,30));
        var grid=NeuralLayoutEngine.topology(b(0,0,100,50),List.of(d("table_row",b(0,0,100,25)),d("table_row",b(0,25,100,25)),d("table_column",b(0,0,50,50)),d("table_column",b(50,0,50,50)),d("table_spanning_cell",b(0,25,100,25))),words);
        assertNotNull(grid);assertEquals(3,grid.cells().size());
        assertEquals(2,grid.cells().get(2).columnSpan());assertEquals("footer",grid.cells().get(2).text());
        assertEquals(List.of(0,1,2),grid.cells().stream().flatMap(c->c.tokenIndices().stream()).sorted().toList());
    }
    @Test void trainedRegionsPreserveMissedTokensAndRoles(){
        var image=new BufferedImage(200,150,BufferedImage.TYPE_INT_RGB);
        List<Word> words=List.of(w("Title",5,5),w("outside",100,80),w("body",5,30));
        var engine=new NeuralLayoutEngine(i->List.of(d("title",b(0,0,40,20)),d("text",b(0,25,40,20))),null);
        var result=engine.analyze(image,words);
        assertTrue(result.blocks().stream().anyMatch(block->block.role().equals("title")));
        assertEquals(List.of(0,1,2),result.blocks().stream().flatMap(block->block.tokenIndices().stream()).sorted().toList());
        assertTrue(result.warnings().stream().anyMatch(s->s.contains("requires validation")));
    }
    @Test void unavailableNeuralModelDoesNotEraseEvidence(){
        var image=new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB);
        var words=List.of(w("document",5,5));
        var layout=new NeuralLayoutEngine(i->{throw new java.io.IOException();},null).analyze(image,words);
        assertTrue(layout.blocks().stream().anyMatch(block->block.text().contains("document")));
        assertTrue(layout.warnings().stream().anyMatch(s->s.contains("fallback")));
    }
    @Test void semanticConflictKeepsOriginalAndRequiresReview(){
        var tokens=List.of(new OcrEvidence.Field("$45.00",b(5,5,25,10),90,OcrEvidence.Status.SINGLE_PASS,List.of(),""),
            new OcrEvidence.Field("$95.00",b(40,5,25,10),80,OcrEvidence.Status.SINGLE_PASS,List.of(),""));
        var original=new Field("total","Total","$45.00",b(5,5,25,10),List.of(0),90,false,"label");
        var page=new Page(1,new Classification(Type.RECEIPT,List.of()),"$45.00 $95.00",List.of(original),List.of(),
                new OcrEvidence(1,72,"fake",tokens,List.of(),List.of()));
        var tagger=new OcrMultimodalTagger((image,input)->List.of(new OcrMultimodalTagger.Tag(1,"B-TOTAL",.95)),Map.of("TOTAL","total"));
        var result=tagger.suggest(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),72,page);
        assertEquals(original,result.fields().get(0));assertEquals("$95.00",result.fields().get(1).value());
        assertTrue(result.fields().get(1).requiresReview());assertEquals(List.of(1),result.fields().get(1).tokenIndices());assertEquals(page.text(),result.text());
        var invalid=new OcrMultimodalTagger((image,input)->List.of(new OcrMultimodalTagger.Tag(99,"B-TOTAL",1)),Map.of("TOTAL","total"));
        assertEquals(page.fields(),invalid.suggest(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),72,page).fields());
    }
    @Test void routePoliciesDistinguishUncoveredAndHandwritten(){
        var img=new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB);
        assertEquals(OcrRegionRouter.RegionKind.HANDWRITING,OcrRegionRouter.conservative(img,b(0,0,1,1),List.of(),Content.HANDWRITTEN));
        assertEquals(OcrRegionRouter.RegionKind.UNKNOWN_INK,OcrRegionRouter.conservative(img,b(0,0,1,1),List.of(),Content.PRINTED));
    }
    @Test void workerReusesProcessAndDiscardsMalformedFrames()throws Exception{
        try{org.junit.jupiter.api.Assumptions.assumeTrue(new ProcessBuilder("python3","--version").start().waitFor()==0);}
        catch(java.io.IOException e){org.junit.jupiter.api.Assumptions.assumeTrue(false);}
        Path script=tmp.resolve("worker.py");
        Files.writeString(script,"""
                import sys
                n=0
                for line in sys.stdin:
                    n+=1
                    if n==3:
                        print("invalid",flush=True)
                        continue
                    data=("level\\tpage_num\\tblock_num\\tpar_num\\tline_num\\tword_num\\tleft\\ttop\\twidth\\theight\\tconf\\ttext\\n5\\t1\\t1\\t1\\t1\\t1\\t1\\t1\\t2\\t2\\t90\\t"+str(n)+"\\n").encode()
                    sys.stdout.buffer.write(("OK\\t"+str(len(data))+"\\n").encode()+data)
                    sys.stdout.buffer.flush()
                """);
        var req=new Request(new BufferedImage(10,10,BufferedImage.TYPE_INT_RGB),1,72,"eng",7,Content.PRINTED);
        try(var worker=new PersistentTsvWorker(List.of("python3",script.toString()),Duration.ofSeconds(5))){
            assertEquals("1",worker.recognize("test",req).words().get(0).text());
            assertEquals("2",worker.recognize("test",req).words().get(0).text());
            assertThrows(java.io.IOException.class,()->worker.recognize("test",req));
            assertEquals("1",worker.recognize("test",req).words().get(0).text());
        }
    }
}
