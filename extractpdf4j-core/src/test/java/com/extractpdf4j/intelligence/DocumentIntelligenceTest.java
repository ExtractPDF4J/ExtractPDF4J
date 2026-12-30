package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.intelligence.IntelligenceValue.*;
import static com.extractpdf4j.intelligence.ValueNormalization.Type.*;

class DocumentIntelligenceTest {
    static Box box(int i){return new Box(20,i*20+10,110,12);}
    static OcrEvidence.Field token(String text,int i){
        return new OcrEvidence.Field(text,box(i),93,OcrEvidence.Status.CONFIRMED,List.of(),"test");
    }
    static OcrDocument.Page page(int n,List<OcrEvidence.Field> tokens,List<OcrDocument.Field> fields,OcrLayout layout){
        return new OcrDocument.Page(n,new OcrDocument.Classification(OcrDocument.Type.INVOICE,List.of()),"",fields,List.of(),
            new OcrEvidence(n,150,"unit-engine",tokens,List.of(),List.of(),layout));
    }
    static OcrDocument document(String...texts){
        var fields=new ArrayList<OcrEvidence.Field>();for(int i=0;i<texts.length;i++)fields.add(token(texts[i],i));
        return new OcrDocument(List.of(page(1,fields,List.of(),OcrLayout.empty())));
    }
    static IntelligenceValue resolve(EvidenceCatalog c,int i,String text,ValueNormalization.Type type){
        return IntelligenceValue.resolve(c,1,List.of(i),box(i),text,"test_association",type,false);
    }
    static void unresolved(IntelligenceValue value,Reason reason){
        var unresolved=assertInstanceOf(Unresolved.class,value);
        assertEquals(reason,unresolved.reason());assertTrue(unresolved.normalized().isEmpty());
    }
    @Test void lastParserResultProjectionDoesNotRecognizeAgain() throws Exception {
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        OcrEngine engine=new OcrEngine(){
            public String id(){return "fixture";}
            public OcrEngine.Result recognize(OcrEngine.Request request){
                calls.incrementAndGet();
                return new OcrEngine.Result(id(),List.of(new Word("Receipt",95,new Box(10,10,75,20),1,1,1,0)));
            }
        };
        var parser=new com.extractpdf4j.parsers.IntelligentOcrParser().dpi(150).ocrEngine(engine)
                .ocrOptions(OcrOptions.defaults()).adaptivePreparation(false,false).pageRecovery(false).visualArtifacts(false);
        var doc=parser.parseDocument(new java.awt.image.BufferedImage(300,200,java.awt.image.BufferedImage.TYPE_INT_RGB),150);
        int recognized=calls.get();assertTrue(recognized>0);
        assertSame(doc,parser.intelligence().legacyDocument());
        assertEquals(doc.intelligence().evidence().observationSetId(),parser.intelligence().evidence().observationSetId());
        assertEquals(recognized,calls.get());
    }
    @Test void stableImmutableIdentityAndSelectedSourceGeometry(){
        var polygon=List.of(new OcrImageOptions.Point(20,10),new OcrImageOptions.Point(130,10),
                new OcrImageOptions.Point(130,22),new OcrImageOptions.Point(20,22));
        var alternative=new OcrEvidence.Observation("unit-engine","CAD 19.50",91,6,ConfidenceScope.LINE);
        var field=new OcrEvidence.Field("CAD 19.50",box(0),91,OcrEvidence.Status.CONFIRMED,List.of(alternative),"line",
            ConfidenceScope.LINE,Granularity.LINE,polygon);
        var evidence=new OcrEvidence(1,150,"unit-engine",List.of(field),List.of(),List.of(),OcrLayout.empty(),List.of(new Box(0,0,12,110)));
        var p=new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.INVOICE,List.of()),"",List.of(),List.of(),evidence);
        var c=EvidenceCatalog.from(new OcrDocument(List.of(p)));
        assertEquals(c.observationSetId(),EvidenceCatalog.from(new OcrDocument(List.of(p))).observationSetId());
        assertNotEquals(c.observationSetId(),document("CAD 19.51").intelligence().evidence().observationSetId());
        var e=c.get(1,0).orElseThrow();assertEquals(box(0),e.sourceBox());assertEquals(polygon,e.sourcePolygon());
        assertEquals(new Box(0,0,12,110),e.analysisBox());assertEquals(alternative,e.alternatives().get(0));
        assertEquals(91,e.confidence());assertEquals(ConfidenceScope.LINE,e.confidenceScope());
        assertThrows(UnsupportedOperationException.class,()->c.entries().clear());
        assertThrows(UnsupportedOperationException.class,()->e.sourcePolygon().clear());
        assertThrows(IllegalArgumentException.class,()->EvidenceCatalog.from(new OcrDocument(List.of(p,p))));
    }
    @Test void exactRawSourceSpanAndSourceGeometry(){
        var c=document("Total paid:  CAD 19.50","repeat repeat","Cafe\u0301  au\u00a0lait").intelligence().evidence();
        var v=assertInstanceOf(Observed.class,resolve(c,0,"CAD 19.50",MONEY));
        assertEquals("CAD 19.50",v.observedText());assertEquals("19.50",v.normalized().orElseThrow().value());
        assertEquals("CAD",v.normalized().orElseThrow().currency());assertEquals(box(0),v.sourceBox());
        assertEquals(13,v.pieces().get(0).startInclusive());assertEquals(22,v.pieces().get(0).endExclusive());
        assertEquals(93,v.minimumRawConfidence());
        unresolved(resolve(c,0,"CAD 19.51",MONEY),Reason.SOURCE_TEXT_MISMATCH);
        unresolved(resolve(c,1,"repeat",TEXT),Reason.AMBIGUOUS_SOURCE_SPAN);
        var accent=assertInstanceOf(Observed.class,resolve(c,2,"Café au lait",TEXT));
        assertEquals("Cafe\u0301  au\u00a0lait",accent.observedText());assertEquals("Café au lait",accent.normalized().orElseThrow().value());
        unresolved(IntelligenceValue.resolve(c,1,List.of(0),box(2),"CAD 19.50","test",MONEY,false),Reason.OUTSIDE_SOURCE_ENVELOPE);
        unresolved(IntelligenceValue.resolve(c,1,List.of(999),box(0),"CAD 19.50","test",MONEY,false),Reason.MISSING_EVIDENCE);
        unresolved(IntelligenceValue.resolve(c,1,List.of(0,0),box(0),"CAD 19.50","test",MONEY,false),Reason.INVALID_EVIDENCE);
        unresolved(IntelligenceValue.resolve(c,1,List.of(0),box(0),"CAD 19.50","test",MONEY,true),Reason.AMBIGUOUS_ASSOCIATION);
    }
    @Test void uncertainAndConflictingEvidenceAbstains(){
        var text="19.50";
        var uncertain=new OcrEvidence.Field(text,box(0),-1,OcrEvidence.Status.SINGLE_PASS,List.of(),"unknown",
            ConfidenceScope.UNKNOWN,Granularity.WORD);
        var conflict=new OcrEvidence.Field(text,box(1),95,OcrEvidence.Status.CONFIRMED,
            List.of(new OcrEvidence.Observation("other","19.80",95,6)),"conflicting");
        var flagged=new OcrEvidence.Field(text,box(2),95,OcrEvidence.Status.REVIEW_REQUIRED,List.of(),"review");
        var c=new OcrDocument(List.of(page(1,List.of(uncertain,conflict,flagged),List.of(),OcrLayout.empty()))).intelligence().evidence();
        for(int i=0;i<3;i++)unresolved(resolve(c,i,text,MONEY),Reason.UNCERTAIN_OBSERVATION);
    }
    @Test void inlineAssociationRejectsCrossLineAssembly(){
        var c=document("First","Second").intelligence().evidence();
        var envelope=new Box(20,10,110,32);
        unresolved(IntelligenceValue.resolve(c,1,List.of(0,1),envelope,"First Second","legacy_field:inline",TEXT,false),
                Reason.AMBIGUOUS_SOURCE_GEOMETRY);
        var f1=token("First",0);
        var f2=new OcrEvidence.Field("Second",new Box(140,10,60,12),93,OcrEvidence.Status.CONFIRMED,List.of(),"test");
        var aligned=new OcrDocument(List.of(page(1,List.of(f1,f2),List.of(),OcrLayout.empty()))).intelligence().evidence();
        assertInstanceOf(Observed.class,IntelligenceValue.resolve(aligned,1,List.of(0,1),new Box(20,10,180,12),
                "First Second","legacy_field:inline",TEXT,false));
    }
    @Test void normalizationDoesNotInventOrRepairValues(){
        assertEquals("1250.00",ValueNormalization.normalize("1,250.00",DECIMAL).orElseThrow().value());
        assertEquals("2024-02-29",ValueNormalization.normalize("2024-02-29",ISO_DATE).orElseThrow().value());
        for(String date:List.of("03/04/2026","2025-02-29","2026-9-1"))assertTrue(ValueNormalization.normalize(date,ISO_DATE).isEmpty());
        for(String amount:List.of("1O.00","$12.00","12,50","1,2,3","USD 1e3","ZZZ 12.00"))assertTrue(ValueNormalization.normalize(amount,MONEY).isEmpty());
        assertNull(ValueNormalization.normalize("10.00",MONEY).orElseThrow().currency());
    }
    @Test void derivesExactlyAndRejectsUnsafeArithmetic(){
        var c=document("USD 0.10","USD 0.20","USD 0.31","CAD 0.10","0.10","2","USD 0.30").intelligence().evidence();
        var a=resolve(c,0,"USD 0.10",MONEY);var b=resolve(c,1,"USD 0.20",MONEY);
        var sum=assertInstanceOf(Derived.class,derive(Operation.SUM,List.of(a,b)));
        assertEquals("0.30",sum.normalized().orElseThrow().value());assertEquals(List.of(a,b),sum.inputs());
        assertEquals("USD",sum.normalized().orElseThrow().currency());
        unresolved(derive(Operation.SUM,List.of(a,a)),Reason.REUSED_EVIDENCE);
        unresolved(derive(Operation.SUM,List.of(a,resolve(c,3,"CAD 0.10",MONEY))),Reason.MIXED_CURRENCY);
        unresolved(derive(Operation.SUM,List.of(a,resolve(c,4,"0.10",MONEY))),Reason.UNKNOWN_CURRENCY);
        unresolved(derive(Operation.SUM,List.of(a,resolve(document("USD 0.20").intelligence().evidence(),0,"USD 0.20",MONEY))),Reason.DIFFERENT_OBSERVATION_SETS);
        var product=derive(Operation.MULTIPLY,List.of(a,resolve(c,5,"2",DECIMAL)));
        assertEquals("0.20",product.normalized().orElseThrow().value());
        assertEquals("-0.10",derive(Operation.SUBTRACT,List.of(a,b)).normalized().orElseThrow().value());
        unresolved(derive(Operation.SUM,List.of(a,sum)),Reason.INVALID_DERIVATION);
        var bad=resolve(c,2,"USD 0.31",MONEY);
        var check=Reconciliation.compare(bad,sum);
        assertEquals(Reconciliation.Status.MISMATCH,check.status());assertEquals("0.01",check.difference().orElseThrow().toPlainString());
        assertSame(bad,check.observed());assertEquals("0.31",bad.normalized().orElseThrow().value());
        assertEquals(Reconciliation.Status.MATCH,Reconciliation.compare(resolve(c,6,"USD 0.30",MONEY),sum).status());
        assertEquals(Reconciliation.Reason.REUSED_EVIDENCE,Reconciliation.compare(a,sum).reason());
        String json=DocumentIntelligenceJson.exportValue(sum);
        assertTrue(json.contains("\"state\":\"DERIVED\""));assertTrue(json.contains("\"inputs\":["));
        assertFalse(json.substring(0,json.indexOf("\"inputs\"")).contains("\"sourceBox\""));
    }
    @Test void recordCannotBypassItsTablesStructuralWarning(){
        var words=List.of("Description","Amount","Repair","19.50");
        var tokens=List.of(new OcrEvidence.Field(words.get(0),new Box(20,10,80,10),93,OcrEvidence.Status.CONFIRMED,List.of(),"test"),
                new OcrEvidence.Field(words.get(1),new Box(120,10,80,10),93,OcrEvidence.Status.CONFIRMED,List.of(),"test"),
                new OcrEvidence.Field(words.get(2),new Box(20,30,80,10),93,OcrEvidence.Status.CONFIRMED,List.of(),"test"),
                new OcrEvidence.Field(words.get(3),new Box(120,30,80,10),93,OcrEvidence.Status.CONFIRMED,List.of(),"test"));
        var cells=new ArrayList<OcrLayout.Cell>();
        for(int i=0;i<4;i++)cells.add(new OcrLayout.Cell(i/2,i%2,1,1,tokens.get(i).sourceBox(),words.get(i),List.of(i)));
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new Box(20,10,180,30),2,2,cells,List.of("ambiguous geometry"));
        var p=page(1,tokens,List.of(),new OcrLayout(List.of(),List.of(grid),List.of()));
        var doc=new OcrDocument(List.of(new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.RECEIPT,List.of()),
                p.text(),p.fields(),p.validations(),p.evidence())));
        assertFalse(doc.pages().get(0).records().isEmpty(),"fixture must actually emit a legacy record");
        assertFalse(doc.pages().get(0).records().get(0).requiresReview(),"warning-only table record must not already be withheld");
        var result=doc.intelligence();assertFalse(result.records().isEmpty());
        for(var r:result.records())for(var v:r.values().values())unresolved(v,Reason.AMBIGUOUS_ASSOCIATION);
    }
    @Test void projectionPreservesLegacyOutputAndAuditsCorrections(){
        var tokens=List.of(token("USD 19.50",0),token("USD 20.00",1),token("USD 21.00",2));
        var fields=List.of(new OcrDocument.Field("total","Total","USD 19.50",box(0),List.of(0),93,false,"same_line"),
            new OcrDocument.Field("subtotal","Subtotal","USD 20.00",box(1),List.of(1),93,false,"numeric_retry"),
            new OcrDocument.Field("amount_paid","Paid","USD 21.01",box(2),List.of(2),93,false,"currency_context"));
        var cell=new OcrLayout.Cell(0,0,1,1,box(0),"USD 19.50",List.of(0));
        var blank=new OcrLayout.Cell(0,1,1,1,new Box(140,10,10,12),"",List.of());
        var layout=new OcrLayout(List.of(new OcrLayout.Block(OcrLayout.Kind.TEXT,box(0),"USD 19.50",List.of(0),0)),
            List.of(new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new Box(20,10,130,12),1,2,List.of(cell,blank),List.of())),List.of());
        var doc=new OcrDocument(List.of(page(1,tokens,fields,layout)));
        var before=OcrDocumentJson.export(doc);var result=doc.intelligence();
        assertEquals(before,OcrDocumentJson.export(doc));assertSame(doc,result.legacyDocument());
        assertInstanceOf(Observed.class,result.fields().get(0).value());
        unresolved(result.fields().get(1).value(),Reason.AMBIGUOUS_ASSOCIATION);
        unresolved(result.fields().get(2).value(),Reason.SOURCE_TEXT_MISMATCH);
        assertEquals(2,result.cells().size());assertInstanceOf(Observed.class,result.cells().get(0).value());
        unresolved(result.cells().get(1).value(),Reason.ABSENT_VALUE);
        assertTrue(result.graph().nodes().containsKey(result.cells().get(0).id()));
        assertEquals(5,result.graph().nodes().size());assertEquals(4,result.graph().edges().size());
        assertTrue(result.requiresReview());assertEquals("USD 21.01",doc.pages().get(0).fields().get(2).value());
        String json=DocumentIntelligenceJson.export(result);
        assertTrue(json.contains("\"candidateNotAsserted\":\"USD 21.01\""));
        assertTrue(json.contains("\"state\":\"UNRESOLVED\""));
    }
}
