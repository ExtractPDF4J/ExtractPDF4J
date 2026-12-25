package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class OcrTrainedFieldTaggerTest {
    static OcrEvidence evidence(String... words){
        var tokens=new ArrayList<OcrEvidence.Field>();
        for(int i=0;i<words.length;i++)tokens.add(new OcrEvidence.Field(words[i],new OcrEngine.Box(i*70,10,65,12),94,OcrEvidence.Status.SINGLE_PASS,List.of(),"observed"));
        return new OcrEvidence(1,72,"fixture",tokens,List.of(),List.of());
    }
    @Test void learnsNewContextAndAbstainsFromUnrelatedValues(){
        var tagger=OcrTrainedFieldTagger.train(List.of(
          new OcrTrainedFieldTagger.Example(evidence("Reference","ABC123","confirmed"),Map.of(1,"custom_reference")),
          new OcrTrainedFieldTagger.Example(evidence("Reference","XYZ456","confirmed"),Map.of(1,"custom_reference"))),.65,.15);
        var e=evidence("Reference","MNO987","confirmed");
        var page=new Page(1,new Classification(Type.UNKNOWN,List.of()),"Reference MNO987 confirmed",List.of(),List.of(),e);
        var result=tagger.suggest(page);
        assertEquals(1,result.fields().size());var f=result.fields().get(0);
        assertEquals("custom_reference",f.key());assertEquals("MNO987",f.value());assertEquals(List.of(1),f.tokenIndices());assertTrue(f.requiresReview());assertSame(e,result.evidence());
        assertSame(result,tagger.suggest(result));
        var unknown=evidence("Room","QRS123","closed");
        var other=new Page(1,new Classification(Type.UNKNOWN,List.of()),"Room QRS123 closed",List.of(),List.of(),unknown);
        assertSame(other,tagger.suggest(other));
    }
}
