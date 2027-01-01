package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;
import java.math.BigDecimal;
import static com.extractpdf4j.intelligence.Phase4SemanticIntelligenceTest.Fixture;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;
import static com.extractpdf4j.intelligence.SemanticFinancialReconciliation.*;

/** Deterministic developer geometry fixtures; no OCR or external corpus. */
final class BusinessContinuationScenarios {
    private static Fixture bank(int page,String account,String currency,boolean cue,String[][] data){
        var f=new Fixture(page,OcrDocument.Type.BANK_STATEMENT);f.text("Bank statement",20,4);
        f.field("account_number","Account number",account,30,false);f.field("payment_currency","Currency",currency,50,false);
        if(cue)f.text("Statement continued",20,70);
        f.grid(data,OcrLayout.Kind.RULED_TABLE,List.of(),true);return f;
    }
    private static BusinessDocumentResult run(Fixture... fixtures){
        return new OcrDocument(Arrays.stream(fixtures).map(f->f.page(false)).toList()).businessIntelligence();
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
    private static Check find(BusinessDocumentResult r,String text){
        return r.checks().stream().filter(c->c.formula().contains(text)).findFirst().orElseThrow(()->new AssertionError("Missing check "+text+"; "+r.checks()+"; "+r.issues()));
    }
    private static Fixture first(String carried){
        return bank(1,"AC-117","NZD",false,new String[][]{{"Date","Description","Signed amount","Balance"},
            {"2026-12-01","Credit","+50.00","50.00"},{"2026-12-02","Debit","-20.00","30.00"},
            {"","Carried forward","",carried}});
    }
    private static Fixture second(String account,String currency,String brought,boolean cue){
        return bank(2,account,currency,cue,new String[][]{{"Date","Description","Signed amount","Balance"},
            {"","Brought forward","",brought},{"2026-12-03","Reversal","-40.00","-10.00"},
            {"2026-12-04","Credit","+15.00","5.00"}});
    }
    static void signedCarry(){
        var r=run(first("30.00"),second("AC-117","NZD","30.00",true));
        require(r.records().size()==4,"Carry values are not transaction rows");
        require(find(r,"previous page carried forward").status()==Status.RECONCILED,"Carry equality");
        require(find(r,"next page opening/brought forward").status()==Status.RECONCILED,"Boundary check");
        require(r.checks().stream().filter(c->c.status()==Status.RECONCILED).count()>=5,"Signed movements reconcile");
        require(r.records().stream().flatMap(x->x.roles().getOrDefault("signed_amount",List.of()).stream()).anyMatch(c->identity(c).equals("-40.00")),"Reversal sign retained");
        require(find(r,"previous page carried forward").evidenceRefs().stream().map(EvidenceCatalog.Ref::page).distinct().count()==2,"Two-page proof");
    }
    static void mismatchAndWrongIdentity(){
        var r=run(first("31.00"),second("AC-117","NZD","32.00",true));
        var c=find(r,"previous page carried forward");
        require(c.status()==Status.MISMATCH&&c.derived().orElseThrow().value().compareTo(new BigDecimal("31.00"))==0,"Mismatch flagged");
        require(((IntelligenceValue.Observed)c.target().assertion()).observedText().equals("32.00"),"Original remains");
        for(var bad:List.of(second("AC-999","NZD","30.00",true),second("AC-117","AUD","30.00",true))){
            var unresolved=run(first("30.00"),bad);
            require(unresolved.checks().stream().noneMatch(x->x.formula().startsWith("previous page")),"Different identity or currency must abstain");
            require(unresolved.issues().stream().anyMatch(x->x.code().equals("CROSS_PAGE_CONTEXT_UNRESOLVED")),"Review emitted");
        }
    }
    static void signedWithoutCarry(){
        var a=bank(1,"AC-117","NZD",false,new String[][]{{"Date","Description","Signed amount","Balance"},{"2026-12-01","Credit","+30.00","30.00"}});
        var b=bank(2,"AC-117","NZD",true,new String[][]{{"Date","Description","Signed amount","Balance"},{"2026-12-02","Reversal","-40.00","-10.00"}});
        var r=run(a,b);
        require(find(r,"previous balance + signed movement").status()==Status.RECONCILED,"Explicit continuation without carry");
        var noCue=bank(2,"AC-117","NZD",false,new String[][]{{"Date","Description","Signed amount","Balance"},{"2026-12-02","Reversal","-40.00","-10.00"}});
        require(run(a,noCue).checks().isEmpty(),"Adjacent matching accounts alone do not prove continuation");
    }
    static void signedDebitReversal(){
        var f=bank(1,"AC-117","NZD",false,new String[][]{{"Date","Description","Debit","Credit","Balance"},
            {"2026-12-01","Debit","20.00","","80.00"},{"2026-12-02","Debit reversal","-20.00","","100.00"},{"2026-12-03","Credit","","10.00","110.00"},
            {"2026-12-04","Credit reversal","","-10.00","100.00"}});
        f.field("opening_balance","Opening balance","100.00",91,false);
        var r=run(f);require(r.checks().stream().filter(c->c.status()==Status.RECONCILED).count()==4,"Printed negative debit/credit reversals");
    }
    private static Fixture insurance(int page,String claimed,String eligible,String benefit,String carry,boolean later){
        var f=new Fixture(page,OcrDocument.Type.INSURANCE_CLAIM);f.text("Insurance claim",20,4);
        f.field("claim_number","Claim number","CL-117",30,false);f.field("payment_currency","Currency","NZD",50,false);
        if(later)f.text("Claim continued",20,70);
        var h=new String[]{"Service","Claimed","Eligible","Benefit paid","Other payer","Patient share"};
        if(!later)f.grid(new String[][]{h,{"Visit",claimed,eligible,benefit,"20.00","20.00"},{"Carried forward",carry,eligible,benefit,"",""}},OcrLayout.Kind.RULED_TABLE,List.of(),true);
        else f.grid(new String[][]{h,{"Brought forward",carry,"80.00","60.00","",""},{"Treatment",claimed,eligible,benefit,"10.00","10.00"},{"Carried forward","150.00","120.00","90.00","",""}},OcrLayout.Kind.RULED_TABLE,List.of(),true);
        return f;
    }
    static void complexBenefitAndCarry(){
        var r=run(insurance(1,"100.00","80.00","60.00","100.00",false),insurance(2,"50.00","40.00","30.00","100.00",true));
        require(r.records().size()==2,"Insurance benefit records excluding summaries: "+r.records().stream().map(x->x.origins()+":"+x.roles().keySet()).toList()+" issues "+r.issues().stream().map(Issue::code).toList());
        require(r.checks().stream().filter(c->c.operation()==Operation.SUBTRACT_MULTIPLE&&c.status()==Status.RECONCILED).count()==2,"Other payer is a distinct operand");
        require(r.checks().stream().filter(c->c.formula().startsWith("previous page carried forward")&&c.status()==Status.RECONCILED).count()==3,"All three cumulative categories");
        require(r.checks().stream().filter(c->c.formula().contains("brought forward (if observed)")&&c.status()==Status.RECONCILED).count()==6,"Page and cumulative totals");
    }
    static void uncertaintyAndInsuranceReversal(){
        var f=new Fixture(1,OcrDocument.Type.INSURANCE_CLAIM);f.text("Insurance claim",20,4);
        f.field("claim_number","Claim number","CL-551",30,false);f.field("payment_currency","Currency","NZD",50,false);
        f.grid(new String[][]{{"Service","Claimed","Benefit paid","Other payer","Patient share"},
            {"Visit","100.00","60.00","","20.00"},{"Reversal","-100.00","-60.00","-20.00","-20.00"}},
            OcrLayout.Kind.RULED_TABLE,List.of(),true);
        var r=run(f);
        var checks=r.checks().stream().filter(c->c.operation()==Operation.SUBTRACT_MULTIPLE).toList();
        require(checks.size()==2,"Explicit other-payer column must be used on both rows");
        require(checks.stream().filter(c->c.status()==Status.INSUFFICIENT_EVIDENCE).count()==1,"Missing other-payer is not zero");
        require(checks.stream().filter(c->c.status()==Status.RECONCILED).count()==1,"Negative insurance reversal retained");
        require(checks.stream().anyMatch(c->c.derived().isPresent()&&c.derived().orElseThrow().value().compareTo(new BigDecimal("-20.00"))==0),"Exact signed result");
    }
    static void explicitReceiptHeadingAndWeakMoney(){
        // A generic receipt-type heading must establish a scope even when the
        // OCR identifier is unresolved; it does not upgrade that identifier.
        var f=new Fixture(1,OcrDocument.Type.MEDICAL_RECEIPT);f.text("General practitioner receipt",20,4);
        f.field("receipt_number","Receipt number","RC-102",30,false);
        int identifier=f.tokens.size()-1;var idToken=f.tokens.get(identifier);
        f.tokens.set(identifier,new OcrEvidence.Field(idToken.rawText(),idToken.sourceBox(),72,OcrEvidence.Status.SINGLE_PASS,List.of(),"weak identity"));
        f.field("payment_currency","Currency","NZD",50,false);
        f.field("amount_paid","Amount paid","43.25",70,false);
        int last=f.tokens.size()-1;var old=f.tokens.get(last);
        f.tokens.set(last,new OcrEvidence.Field(old.rawText(),old.sourceBox(),85,OcrEvidence.Status.SINGLE_PASS,List.of(),"weak single pass"));
        f.grid(new String[][]{{"Description","Amount"},{"Consultation","43.25"}},OcrLayout.Kind.RULED_TABLE,List.of(),true);
        var r=run(f);
        require(r.scopes().get(0).kind()==DocumentKind.RECEIPT,"Explicit receipt heading determines receipt, not invoice");
        require(r.records().size()==1&&r.records().get(0).kind()==RecordKind.RECEIPT_ITEM,"Receipt records retain true type");
        require(r.scopes().get(0).fields().stream().noneMatch(c->c.role().equals("receipt_number")&&c.assertion() instanceof IntelligenceValue.Observed),"Uncertain identifier remains unasserted");
        require(r.scopes().get(0).fields().stream().noneMatch(c->c.role().equals("amount_paid")&&c.assertion() instanceof IntelligenceValue.Observed),"Moderate single-pass financial value must abstain");
        require(r.source().projection().fields().stream().noneMatch(c->c.key().equals("amount_paid")&&c.value() instanceof IntelligenceValue.Observed),"Nested strict projection must also abstain");
        require(r.records().get(0).roles().get("amount").get(0).assertion() instanceof IntelligenceValue.Observed,"Strong unrelated monetary evidence remains usable");
    }
    public static void main(String[] args){
        signedCarry();mismatchAndWrongIdentity();signedWithoutCarry();signedDebitReversal();complexBenefitAndCarry();uncertaintyAndInsuranceReversal();explicitReceiptHeadingAndWeakMoney();
        System.out.println("7 continuation scenarios passed");
    }
}
