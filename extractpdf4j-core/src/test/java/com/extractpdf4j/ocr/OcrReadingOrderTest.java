package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class OcrReadingOrderTest {
    private static Word line(String value,int x,int y,int w,int h){
        return new Word(value,-1,new Box(x,y,w,h),1,1,1,1,ConfidenceScope.UNKNOWN,Granularity.LINE);
    }
    private static String words(List<List<Integer>> regions,List<Word> words){
        return regions.stream().flatMap(List::stream).map(i->words.get(i).text()).collect(java.util.stream.Collectors.joining("|"));
    }
    private static List<Integer> ids(List<Word> w){return java.util.stream.IntStream.range(0,w.size()).boxed().toList();}
    @Test void spanningHeaderAndFooterKeepStaggeredColumnsTogether(){
        var w=List.of(line("R2",235,57,100,12),line("F",10,94,330,12),
                line("L2",10,62,115,12),line("H",10,10,330,12),
                line("R1",235,37,110,12),line("L1",10,42,120,12));
        assertEquals("H|L1|L2|R1|R2|F",words(OcrReadingOrder.regions(ids(w),w,12),w));
    }
    @Test void unrelatedTopRightAndBottomLeftAreNotAColumn(){
        var w=List.of(line("bottom",5,60,65,12),line("top",200,15,80,12));
        assertEquals("top|bottom",words(OcrReadingOrder.regions(ids(w),w,12),w));
    }
    @Test void sameRowLabelValueStaysLeftToRight(){
        var w=List.of(line("$15.00",200,17,65,12),line("Claimed",5,15,70,12));
        assertEquals("Claimed|$15.00",words(OcrReadingOrder.regions(ids(w),w,12),w));
    }
    @Test void repeatedExplicitLabelsStayPairedAcrossWideGutters(){
        var w=List.of(line("Patient:",10,20,90,12),line("SAMPLE PERSON",210,20,90,12),
                line("Visit date:",10,45,90,12),line("29/12/2026",210,45,90,12),
                line("Currency:",10,70,90,12),line("NZD",210,70,50,12));
        assertEquals("Patient:|SAMPLE PERSON|Visit date:|29/12/2026|Currency:|NZD",
                words(OcrReadingOrder.regions(ids(w),w,12),w));
    }
    @Test void directionOfSustainedRtlColumns(){
        var w=List.of(line("يمين أول",200,20,90,12),line("يسار أول",10,22,90,12),
                line("يسار ثان",10,42,90,12),line("يمين ثان",200,40,90,12));
        assertEquals("يمين أول|يمين ثان|يسار أول|يسار ثان",words(OcrReadingOrder.regions(ids(w),w,12),w));
    }
    @Test void everyTokenPreservedExactlyOnceRegardlessOfInputOrder(){
        List<Word> w=new ArrayList<>();
        for(int y=0;y<30;y++)for(int x=0;x<4;x++)w.add(line("id-"+x+"-"+y,x*90,y*16,50,12));
        Collections.shuffle(w,new Random(17));
        var out=OcrReadingOrder.regions(ids(w),w,12).stream().flatMap(List::stream).toList();
        assertEquals(w.size(),out.size());assertEquals(new HashSet<>(ids(w)),new HashSet<>(out));
    }
    @Test void rotatedHandwritingOrderUsesProviderLineSequenceAndNeverInfersCells() throws Exception{
        List<Word> w=List.of(line("First",80,10,12,70),line("Second",50,5,12,70),line("Third",20,15,12,70));
        var engine=new OcrEngine(){
            public String id(){return "trocr";}
            public Set<Content> supportedContent(){return Set.of(Content.HANDWRITTEN);}
            public Result recognize(Request request){return new Result(id(),w);}
        };
        var opts=new OcrOptions(false,false,true,75,4,7,100_000,Content.HANDWRITTEN);
        var output=new OcrPipeline(engine,List.of(),opts,new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false)
                .recognize(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),1,72,"eng",6);
        assertEquals(List.of("First","Second","Third"),output.layout().blocks().stream().map(OcrLayout.Block::text).toList());
        assertTrue(output.layout().tables().isEmpty());
        assertTrue(output.evidence().fields().stream().allMatch(f->f.status()==OcrEvidence.Status.REVIEW_REQUIRED&&f.observations().size()==1));
        assertEquals("First\nSecond\nThird",new OcrDocumentAnalyzer().analyze(output.evidence()).text());
    }
    @Test void handwrittenSourceDoesNotGuessSpatialValueFromAnotherLine(){
        var words=List.of(line("Patient:",70,10,12,40),line("Unrelated",30,12,12,45),line("Total: $25.00",10,10,12,70));
        var fields=words.stream().map(w->new OcrEvidence.Field(w.text(),w.box(),-1,OcrEvidence.Status.REVIEW_REQUIRED,
                List.of(new OcrEvidence.Observation("trocr",w.text(),-1,6,ConfidenceScope.UNKNOWN)),"review",
                ConfidenceScope.UNKNOWN,Granularity.LINE,List.of())).toList();
        var layout=new GeometricLayoutEngine().analyze(new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB),new Result("trocr",words));
        var evidence=new OcrEvidence(1,72,"trocr",fields,List.of(),List.of(),layout);
        var page=new OcrDocumentAnalyzer().analyze(evidence);
        assertFalse(page.fields().stream().anyMatch(f->f.key().equals("patient_name")));
        assertTrue(page.fields().stream().allMatch(f->f.requiresReview()));
    }
    @Test void handwrittenProviderFailsClosedWithoutLocalModels() throws Exception{
        var provider=new TrocrOcrEngine();
        assertEquals(Set.of(Content.HANDWRITTEN),provider.supportedContent());
        var image=new BufferedImage(20,20,BufferedImage.TYPE_INT_RGB);
        assertThrows(java.io.IOException.class,()->provider.recognize(new Request(image,1,72,"eng",6,Content.PRINTED)));
        assertThrows(java.io.IOException.class,()->provider.recognize(new Request(image,1,72,"hin",6,Content.HANDWRITTEN)));
        String model=System.getProperty("extractpdf4j.trocr.model");
        try{System.setProperty("extractpdf4j.trocr.model","/nonexistent-extractpdf4j-model");
            assertThrows(java.io.IOException.class,()->provider.recognize(new Request(image,1,72,"eng",6,Content.HANDWRITTEN)));
        }finally{if(model==null)System.clearProperty("extractpdf4j.trocr.model");else System.setProperty("extractpdf4j.trocr.model",model);}
    }
}
