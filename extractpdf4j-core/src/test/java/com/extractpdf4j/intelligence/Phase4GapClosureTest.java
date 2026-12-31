package com.extractpdf4j.intelligence;
import com.extractpdf4j.ocr.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrLayout.Kind;
import static com.extractpdf4j.ocr.OcrDocument.Type;
import static com.extractpdf4j.intelligence.SemanticConfidence.*;

class Phase4GapClosureTest {
    @Test void literalNovelLabelsAndNegativeDuplicateControl(){
        var f=new Phase4SemanticIntelligenceTest.Fixture(1,Type.FORM);
        f.field("unregistered","Handling grade","Class B",30,false);
        f.field("unregistered","Fixture batch","AX-71",65,false);
        // fixture geometry for this test uses short known labels and long
        // enough gaps; open schema has no canonical key for either label.
        var r=new OcrDocument(List.of(f.page(false))).semanticIntelligence();
        assertEquals(2,r.openSchemaAttributes().size());
        assertEquals(Set.of("Handling grade:","Fixture batch:"),r.openSchemaAttributes().stream().map(a->a.label().observedText()).collect(java.util.stream.Collectors.toSet()));
        for(var a:r.openSchemaAttributes())assertTrue(Collections.disjoint(a.label().evidenceRefs(),a.value().evidenceRefs()));
        var repeated=new Phase4SemanticIntelligenceTest.Fixture(1,Type.FORM);
        repeated.field("unregistered","Option shade","Amber",30,false);
        repeated.field("unregistered","Option shade","Blue",65,false);
        assertTrue(new OcrDocument(List.of(repeated.page(false))).semanticIntelligence().openSchemaAttributes().isEmpty());
    }
    static OcrDocument split(boolean cue,String identity){
        String[] h={"Description","Qty","Unit price","Amount"};
        var a=new Phase4SemanticIntelligenceTest.Fixture(1,Type.INVOICE);
        a.field("invoice_number","Invoice number","INV-804",20,false);
        a.grid(new String[][]{h,{"Bearing","2","10.00","20.00"},{"Cable","3","",""}},Kind.RULED_TABLE,List.of(),true);
        var b=new Phase4SemanticIntelligenceTest.Fixture(2,Type.INVOICE);
        b.field("invoice_number","Invoice number",identity,20,false);if(cue)b.text("Line item continued",20,70);
        b.grid(new String[][]{h,{"","","8.00","24.00"},{"Screw","1","4.00","4.00"}},Kind.RULED_TABLE,List.of(),true);
        return new OcrDocument(List.of(a.page(false),b.page(false)));
    }
    @Test void noIdentifierColumnRequiresUniqueBoundaryAndExplicitCue(){
        var r=split(true,"INV-804").semanticIntelligence();
        assertEquals(1,r.logicalRecords().size());
        var l=r.logicalRecords().get(0);assertTrue(l.complete());assertEquals(2,l.fragmentIds().size());
        assertEquals(Set.of("description","quantity","unit_price","amount"),l.observedRoleClaimIds().keySet());
        assertTrue(l.observedRoleClaimIds().values().stream().flatMap(List::stream).allMatch(r.projection().graph().nodes()::containsKey));
        assertTrue(split(false,"INV-804").semanticIntelligence().logicalRecords().isEmpty());
        assertTrue(split(true,"INV-805").semanticIntelligence().logicalRecords().isEmpty());
    }
    @Test void threePageChainCanRetainOneRoleMiddleFragment(){
        String[] h={"Description","Qty","Unit price","Amount"};
        var a=new Phase4SemanticIntelligenceTest.Fixture(1,Type.INVOICE);
        a.field("invoice_number","Invoice number","CHAIN-22",20,false);
        a.grid(new String[][]{h,{"Bearing","2","10.00","20.00"},{"Cable","3","",""}},Kind.RULED_TABLE,List.of(),true);
        var b=new Phase4SemanticIntelligenceTest.Fixture(2,Type.INVOICE);
        b.field("invoice_number","Invoice number","CHAIN-22",20,false);b.text("Line item continued",20,70);
        b.grid(new String[][]{h,{"","","8.00",""}},Kind.RULED_TABLE,List.of(),true);
        var c=new Phase4SemanticIntelligenceTest.Fixture(3,Type.INVOICE);
        c.field("invoice_number","Invoice number","CHAIN-22",20,false);c.text("Line item continued",20,70);
        c.grid(new String[][]{h,{"","","","24.00"},{"Screw","1","4.00","4.00"}},Kind.RULED_TABLE,List.of(),true);
        var r=new OcrDocument(List.of(a.page(false),b.page(false),c.page(false))).semanticIntelligence();
        assertEquals(2,r.recordContinuations().stream().filter(SemanticRecordContinuation.Link::verified).count());
        var logical=r.logicalRecords().get(0);assertTrue(logical.complete());assertEquals(3,logical.fragmentIds().size());
        assertEquals(Set.of("description","quantity","unit_price","amount"),logical.observedRoleClaimIds().keySet());
    }
    @Test void exactScientificNotationNoGuessedOperatorsOrCurrency(){
        assertEquals(new BigDecimal("1200000000"),SemanticScientificNotation.exact("1.2 × 10^9").orElseThrow());
        assertEquals(new BigDecimal("0.0012"),SemanticScientificNotation.exact("1.2e-3").orElseThrow());
        assertTrue(SemanticScientificNotation.exact("1.2 * 10*9").isEmpty());
        assertTrue(SemanticScientificNotation.exact("1e999").isEmpty());
        assertTrue(SemanticScientificNotation.exact("10^9/L").isEmpty()); // unit expression is not scalar
    }
    @Test void calibrationIsFamilyDisjointAndDoesNotInventMissingDimension(){
        var train=new ArrayList<SemanticCalibration.Example>();
        for(int i=0;i<100;i++)train.add(new SemanticCalibration.Example("train-"+i%5,Dimension.OCR_RECOGNITION,Support.SUPPORTED,85.0,i<80));
        var m=SemanticCalibration.fit(train,10,2);
        var unrepresented=new SemanticCalibration.Example("test",Dimension.ENTITY_CLASSIFICATION,Support.CANDIDATE,null,true);
        assertTrue(m.predict(unrepresented).isEmpty());
        var holdout=new ArrayList<SemanticCalibration.Example>();
        for(int i=0;i<100;i++)holdout.add(new SemanticCalibration.Example("test-"+i%5,Dimension.OCR_RECOGNITION,Support.SUPPORTED,90.0,i<80));
        var report=m.evaluate(holdout);
        assertEquals(1,report.coverage());assertTrue(report.expectedCalibrationError()<.05);
        assertThrows(IllegalArgumentException.class,()->m.evaluate(train));
        assertThrows(IllegalArgumentException.class,()->new SemanticCalibration.Example("a",Dimension.ENTITY_CLASSIFICATION,Support.CANDIDATE,99.0,true));
    }
}
