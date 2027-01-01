package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;
import static com.extractpdf4j.intelligence.SemanticFinancialReconciliation.Status.*;
import static com.extractpdf4j.intelligence.Phase4SemanticIntelligenceTest.Fixture;
import static com.extractpdf4j.ocr.OcrDocument.Type;
import static com.extractpdf4j.ocr.OcrLayout.Kind;

class Phase5BusinessIntelligenceTest {
    private static Fixture claim(int page,String title){
        var f=new Fixture(page,Type.INSURANCE_CLAIM);f.text(title,20,4);
        f.field("claim_number","Claim number","CL-1234",30,false);
        f.field("payment_currency","Currency","NZD",50,false);
        return f;
    }
    private static Fixture receipt(int page,String claim,String number){
        var f=new Fixture(page,Type.RECEIPT);f.text("Medical receipt",20,4);
        f.field("claim_number","Claim number",claim,30,false);
        f.field("receipt_number","Receipt number",number,50,false);
        f.field("provider_number","Provider number","PR-908",70,false);
        f.field("total","Total","NZD 100.00",90,false);return f;
    }
    private static BusinessDocumentResult extract(Fixture... f){
        return new OcrDocument(Arrays.stream(f).map(x->x.page(false)).toList()).businessIntelligence();
    }
    private static String value(BusinessDocumentResult.Record r,String role){
        return ((IntelligenceValue.Observed)r.roles().get(role).get(0).assertion()).observedText();
    }
    private static final String[][] BENEFITS={{"Service","Claimed","Eligible","Benefit paid","Patient share"},
        {"Consultation","100.00","80.00","60.00","40.00"},{"Treatment","200.00","150.00","120.00","80.00"}};
    @Test void insurerPaymentAndEligibilityHaveDifferentRolesAndArithmetic(){
        var f=claim(1,"Explanation of benefits");
        f.grid(BENEFITS,Kind.RULED_TABLE,List.of(),true);
        var b=extract(f);
        assertEquals(DocumentKind.BENEFIT_STATEMENT,b.scopes().get(0).kind());
        assertEquals(2,b.records().size());assertTrue(b.records().stream().allMatch(BusinessDocumentResult.Record::complete));
        var r=b.records().get(0);assertEquals("80.00",value(r,"eligible_amount"));assertEquals("60.00",value(r,"benefit_amount"));
        assertEquals(2,b.checks().stream().filter(c->c.status()==RECONCILED).count());
        assertTrue(b.checks().stream().allMatch(c->c.inputs().stream().noneMatch(i->i.role().equals("eligible_amount"))));
        for(var c:r.roles().values().stream().flatMap(List::stream).toList()){
            assertFalse(c.labelEvidence().isEmpty());assertFalse(c.assertion().evidenceRefs().isEmpty());
            assertTrue(Collections.disjoint(c.labelEvidence(),c.assertion().evidenceRefs()));
            assertTrue(c.assertion().evidenceRefs().stream().allMatch(x->b.source().projection().evidence().get(x).isPresent()));
        }
    }
    @Test void totalsAndMismatchRetainOriginalValue(){
        var f=claim(1,"Insurance claim");
        f.field("claim_amount","Total claimed","NZD 300.00",70,false);
        f.field("benefit_amount","Total benefit","NZD 180.00",90,false);
        f.field("patient_contribution","Patient share","NZD 121.00",110,false);
        f.grid(BENEFITS,Kind.RULED_TABLE,List.of(),true);var b=extract(f);
        var mismatch=b.checks().stream().filter(c->c.status()==MISMATCH&&c.target().role().equals("patient_contribution")).findFirst().orElseThrow();
        assertEquals("NZD 121.00",((IntelligenceValue.Observed)mismatch.target().assertion()).observedText());
        assertEquals(0,new BigDecimal("120").compareTo(mismatch.derived().orElseThrow().value()));
        assertTrue(b.requiresReview());
        assertTrue(b.checks().stream().anyMatch(c->c.status()==RECONCILED&&c.formula().contains("sum of observed claimed_amount")));
    }
    @Test void explicitReferenceLinksButConflictingIdentityDoesNot(){
        var c=claim(1,"Insurance claim");c.field("receipt_number","Receipt reference","RC-839",80,false);
        var b=extract(c,receipt(2,"CL-1234","RC-839"),receipt(3,"CL-6789","RC-839"));
        assertEquals(1,b.links().stream().filter(l->l.kind()==LinkKind.SUPPORTS_CLAIM).count());
        var link=b.links().stream().filter(l->l.kind()==LinkKind.SUPPORTS_CLAIM).findFirst().orElseThrow();
        assertEquals(2,link.fromPage());assertEquals(1,link.toPage());assertTrue(link.evidenceRefs().stream().map(EvidenceCatalog.Ref::page).distinct().count()==2);
    }
    @Test void duplicateReviewRequiresProviderAndIdentifierNotMerelyAmount(){
        var b=extract(receipt(1,"CL-1234","RC-839"),receipt(2,"CL-1234","RC-839"),receipt(3,"CL-1234","RC-840"));
        assertEquals(1,b.links().stream().filter(l->l.kind()==LinkKind.POSSIBLE_DUPLICATE).count());assertEquals(3,b.scopes().size());
    }
    @Test void ambiguousClaimIdentityDoesNotChooseFirstPage(){
        var b=extract(claim(1,"Insurance claim"),claim(2,"Insurance claim"),receipt(3,"CL-1234","RC-839"));
        assertTrue(b.links().isEmpty());assertTrue(b.issues().stream().anyMatch(i->i.code().equals("AMBIGUOUS_CLAIM_LINK")));
    }
    @Test void signedTransactionsPreserveSignsAndRunningBalance(){
        var f=new Fixture(1,Type.BANK_STATEMENT);f.text("Bank statement",20,4);
        f.field("account_number","Account number","AC-1234",30,false);f.field("payment_currency","Currency","NZD",50,false);
        f.field("opening_balance","Opening balance","100.00",70,false);f.field("closing_balance","Closing balance","115.00",90,false);
        f.grid(new String[][]{{"Date","Description","Signed amount","Balance"},{"2026-12-01","Cash","-10.00","90.00"},{"2026-12-02","Deposit","+25.00","115.00"}},Kind.RULED_TABLE,List.of(),true);
        var b=extract(f);assertEquals(2,b.records().size());assertEquals("-10.00",value(b.records().get(0),"signed_amount"));
        assertEquals(3,b.checks().stream().filter(c->c.status()==RECONCILED).count());
    }
    @Test void arbitraryUnsignedAmountDoesNotImplyDebitOrCredit(){
        var f=new Fixture(1,Type.BANK_STATEMENT);f.text("Bank statement",20,4);
        f.grid(new String[][]{{"Date","Description","Amount","Balance"},{"2026-12-01","Cash","10.00","90.00"}},Kind.RULED_TABLE,List.of(),true);
        assertTrue(extract(f).records().isEmpty());
    }
    @Test void incompleteCoverageCannotPretendToReconcileSum(){
        var f=claim(1,"Insurance claim");f.field("claim_amount","Total claimed","100.00",80,false);
        f.grid(new String[][]{{"Service","Claimed"},{"Consultation","100.00"},{"Treatment","unreadable"}},Kind.RULED_TABLE,List.of(),true);
        var b=extract(f);assertEquals(2,b.records().size());assertTrue(b.records().stream().anyMatch(r->!r.complete()));
        assertTrue(b.checks().stream().anyMatch(c->c.status()==INSUFFICIENT_EVIDENCE));assertFalse(b.checks().stream().anyMatch(c->c.status()==RECONCILED));
    }
    @Test void mixedCurrencyAndProvisionalGeometryAbstain(){
        var f=claim(1,"Insurance claim");
        f.grid(new String[][]{{"Service","Claimed","Benefit paid","Patient share"},{"Consultation","NZD 100.00","AUD 60.00","NZD 40.00"}},Kind.RULED_TABLE,List.of(),true);
        var b=extract(f);assertTrue(b.checks().stream().anyMatch(c->c.status()==INSUFFICIENT_EVIDENCE&&c.derived().isEmpty()));
        var provisional=new OcrDocument(List.of(f.page(true))).businessIntelligence();
        assertEquals(DocumentKind.UNRESOLVED,provisional.scopes().get(0).kind());assertTrue(provisional.records().isEmpty());
    }
    @Test void eligibleAmountAloneNeverBecomesInsurerBenefit(){
        var f=claim(1,"Insurance claim");
        f.field("claim_amount","Claim amount","100.00",70,false);
        f.field("eligible_amount","Eligible amount","80.00",90,false);
        f.field("patient_contribution","Patient contribution","20.00",110,false);
        var b=extract(f);
        assertTrue(b.checks().stream().noneMatch(c->c.status()==RECONCILED));
        assertTrue(b.source().reconciliations().stream().noneMatch(c->c.status()==RECONCILED));
    }
    @Test void packetChargeComparisonRequiresExplicitReferenceAndCurrencyOnBothPages(){
        var c=claim(1,"Insurance claim");c.field("receipt_number","Receipt reference","RC-839",80,false);
        c.field("claim_amount","Claim amount","NZD 90.00",100,false);
        var r=receipt(2,"CL-1234","RC-839");r.field("payment_currency","Currency","NZD",110,false);
        var b=extract(c,r);
        assertTrue(b.checks().stream().anyMatch(x->x.status()==MISMATCH&&x.formula().startsWith("Supporting document total")));
        var noCurrency=extract(c,receipt(2,"CL-1234","RC-839"));
        assertTrue(noCurrency.checks().stream().noneMatch(x->x.formula().startsWith("Supporting document total")));
    }
    @Test void logicalInvoiceKeepsEveryOriginAndDoesNotDuplicateFragments(){
        var result=Phase4GapClosureTest.split(true,"INV-804").businessIntelligence();
        assertEquals(3,result.records().size());
        var merged=result.records().stream().filter(r->r.origins().size()==2).findFirst().orElseThrow();
        assertTrue(merged.complete());assertEquals("Cable",value(merged,"description"));assertEquals("24.00",value(merged,"amount"));
        assertEquals(2,merged.evidenceRefs().stream().map(EvidenceCatalog.Ref::page).distinct().count());
        assertTrue(Phase4GapClosureTest.split(false,"INV-804").businessIntelligence().records().stream().noneMatch(r->r.origins().size()>1));
    }
    @Test void additiveJsonAndLegacyProjectionRemainIdentical(){
        var f=claim(1,"Insurance claim");f.grid(BENEFITS,Kind.RULED_TABLE,List.of(),true);
        var doc=new OcrDocument(List.of(f.page(false)));var sem=doc.semanticIntelligence();String before=DocumentIntelligenceJson.export(sem);
        var result=sem.businessIntelligence();assertSame(sem,result.source());assertEquals(before,DocumentIntelligenceJson.export(sem));
        String json=DocumentIntelligenceJson.export(result);assertTrue(json.contains("\"source\":"+before));
        assertTrue(json.contains("\"minimumRawConfidence\""));assertTrue(json.contains("\"state\":\"DERIVED\""));assertTrue(json.contains("\"labelEvidence\""));
    }
}
