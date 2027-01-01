package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;

final class BusinessDomainFields {
    private BusinessDomainFields(){}
    static final Set<String> MONEY=Set.of("total","subtotal","tax","discount","shipping","amount_paid","amount_due","claim_amount","claimed_amount",
            "benefit_amount","eligible_amount","patient_contribution","deductible","noncovered_amount","coinsurance_amount","copay_amount",
            "opening_balance","closing_balance","total_debits","total_credits","refund_amount","settlement_amount",
            "carried_forward_balance","brought_forward_balance","total_signed_amount","other_payer_amount","adjustment_amount",
            "carried_forward_claimed_amount","brought_forward_claimed_amount","cumulative_claimed_amount",
            "carried_forward_benefit_amount","brought_forward_benefit_amount","cumulative_benefit_amount",
            "carried_forward_eligible_amount","brought_forward_eligible_amount","cumulative_eligible_amount");
    static final Set<String> IDS=Set.of("claim_number","policy_number","member_number","invoice_number","receipt_number","account_number","provider_number","payment_reference","reference_number");
    private static final Set<String> TEXT=Set.of("patient_name","insured_name","customer_name","organisation","provider","facility","insurance_provider",
            "patient_identifier","provider_registration","claim_status","claim_type","payment_method","billing_period","payment_currency","currency",
            "consultation_date","claim_date","invoice_date","transaction_date","service_date","receipt_date","settlement_date","date","statement_start_date","statement_end_date","payment_date","incident_date",
            "service_code","tax_identifier","bank_identifier","swift_code");
    private static final Map<String,String> ALIASES=Map.ofEntries(
            Map.entry("claim reference","claim_number"),Map.entry("claim id","claim_number"),Map.entry("claim identifier","claim_number"),
            Map.entry("claimed amount","claim_amount"),Map.entry("total claimed","claim_amount"),Map.entry("total claim amount","claim_amount"),Map.entry("total claimed amount","claim_amount"),
            Map.entry("eligible charge","eligible_amount"),Map.entry("eligible charges","eligible_amount"),Map.entry("total eligible","eligible_amount"),
            Map.entry("approved amount","eligible_amount"),Map.entry("allowed amount","eligible_amount"),Map.entry("total eligible amount","eligible_amount"),
            Map.entry("total benefit","benefit_amount"),Map.entry("total benefits","benefit_amount"),Map.entry("benefit paid","benefit_amount"),Map.entry("insurer paid","benefit_amount"),
            Map.entry("non covered amount","noncovered_amount"),Map.entry("noncovered amount","noncovered_amount"),Map.entry("not covered","noncovered_amount"),
            Map.entry("total noncovered","noncovered_amount"),Map.entry("total patient contribution","patient_contribution"),Map.entry("patient share","patient_contribution"),
            Map.entry("total deductible","deductible"),Map.entry("deductible applied","deductible"),Map.entry("coinsurance amount","coinsurance_amount"),
            Map.entry("copay amount","copay_amount"),Map.entry("claim status","claim_status"),Map.entry("claim type","claim_type"),Map.entry("claim received date","claim_date"),
            Map.entry("incident date","incident_date"),Map.entry("settlement date","settlement_date"),Map.entry("settlement amount","settlement_amount"),
            Map.entry("payment reference","payment_reference"),Map.entry("payment date","payment_date"),Map.entry("receipt reference","receipt_number"),
            Map.entry("receipt date","receipt_date"),Map.entry("statement start date","statement_start_date"),Map.entry("statement end date","statement_end_date"),
            Map.entry("total debits","total_debits"),Map.entry("total withdrawals","total_debits"),Map.entry("total credits","total_credits"),
            Map.entry("total deposits","total_credits"),Map.entry("refund amount","refund_amount"),
            Map.entry("balance carried forward","carried_forward_balance"),Map.entry("carried forward balance","carried_forward_balance"),
            Map.entry("balance brought forward","brought_forward_balance"),Map.entry("brought forward balance","brought_forward_balance"),
            Map.entry("total signed movement","total_signed_amount"),Map.entry("total signed amount","total_signed_amount"),
            Map.entry("other insurer paid","other_payer_amount"),Map.entry("other payer amount","other_payer_amount"),
            Map.entry("other insurance payment","other_payer_amount"),Map.entry("adjustment amount","adjustment_amount"),
            Map.entry("claimed carried forward","carried_forward_claimed_amount"),Map.entry("claimed amount carried forward","carried_forward_claimed_amount"),
            Map.entry("claimed brought forward","brought_forward_claimed_amount"),Map.entry("claimed amount brought forward","brought_forward_claimed_amount"),
            Map.entry("cumulative claimed","cumulative_claimed_amount"),Map.entry("cumulative claimed amount","cumulative_claimed_amount"),
            Map.entry("benefit carried forward","carried_forward_benefit_amount"),Map.entry("benefit brought forward","brought_forward_benefit_amount"),
            Map.entry("cumulative benefit","cumulative_benefit_amount"),Map.entry("eligible carried forward","carried_forward_eligible_amount"),
            Map.entry("eligible brought forward","brought_forward_eligible_amount"),Map.entry("cumulative eligible","cumulative_eligible_amount"));
    private static final Map<String,DocumentKind> HEADINGS=Map.ofEntries(
            Map.entry("insurance claim",DocumentKind.CLAIM),Map.entry("claim form",DocumentKind.CLAIM),Map.entry("medical claim",DocumentKind.CLAIM),
            Map.entry("health insurance claim",DocumentKind.CLAIM),Map.entry("claim statement",DocumentKind.CLAIM),
            Map.entry("explanation of benefits",DocumentKind.BENEFIT_STATEMENT),Map.entry("benefit statement",DocumentKind.BENEFIT_STATEMENT),Map.entry("claim settlement",DocumentKind.BENEFIT_STATEMENT),
            Map.entry("payment advice",DocumentKind.BENEFIT_STATEMENT),Map.entry("medical receipt",DocumentKind.MEDICAL_BILL),
            Map.entry("medical invoice",DocumentKind.MEDICAL_BILL),Map.entry("hospital bill",DocumentKind.MEDICAL_BILL),
            Map.entry("tax invoice",DocumentKind.INVOICE),Map.entry("invoice",DocumentKind.INVOICE),Map.entry("receipt",DocumentKind.RECEIPT),
            // Exact observed document-type headings; never an issuer or layout rule.
            Map.entry("gp receipt",DocumentKind.RECEIPT),Map.entry("general practice receipt",DocumentKind.RECEIPT),
            Map.entry("general practitioner receipt",DocumentKind.RECEIPT),Map.entry("clinic receipt",DocumentKind.RECEIPT),
            Map.entry("hospital receipt",DocumentKind.RECEIPT),Map.entry("consultation receipt",DocumentKind.RECEIPT),
            Map.entry("bank statement",DocumentKind.BANK_STATEMENT),Map.entry("account statement",DocumentKind.BANK_STATEMENT),Map.entry("card statement",DocumentKind.BANK_STATEMENT),
            Map.entry("credit card statement",DocumentKind.BANK_STATEMENT));
    static Scope scope(OcrDocument.Page page,EvidenceCatalog cat,List<Issue> issues){
        int n=page.number();String prefix=cat.observationSetId()+"/business/"+n;
        if(SpatialSemanticAssociations.provisional(page)||page.evidence().fields().size()>4000||page.evidence().layout().tables().size()>32){
            issues.add(new Issue(n,"SCOPE_UNRESOLVED","Provisional orientation or semantic budget exceeded",List.of()));
            return new Scope(n,DocumentKind.UNRESOLVED,"Unverified page geometry or budget",List.of(),List.of());
        }
        var fields=new ArrayList<Claim>();
        for(var link:SemanticFields.analyze(page,cat,SemanticTables.analyze(page,cat),ALIASES,MONEY)){
            if(!MONEY.contains(link.key())&&!IDS.contains(link.key())&&!TEXT.contains(link.key()))continue;
            fields.add(new Claim(prefix+"/field/"+link.key(),link.key(),link.value(),link.labelRefs()));
        }
        // Do not use a title's text unless its entire observed standalone
        // block has source support. Competing document headings abstain.
        var headings=new LinkedHashMap<DocumentKind,List<EvidenceCatalog.Ref>>();
        for(var b:page.evidence().layout().blocks()){
            if(b.kind()!=OcrLayout.Kind.TEXT||b.text().contains("\n")||b.role().startsWith("LOCAL_ORIENTATION_CW_"))continue;
            var kind=HEADINGS.get(SemanticTables.norm(b.text()));if(kind==null)continue;
            var v=IntelligenceValue.resolveCorroborated(cat,n,b.tokenIndices(),b.box(),b.text(),"business_document_heading",ValueNormalization.Type.TEXT,false);
            if(v instanceof IntelligenceValue.Observed o&&o.source().stream().allMatch(SemanticTables::reliable))
                headings.computeIfAbsent(kind,k->new ArrayList<>()).addAll(o.evidenceRefs());
        }
        if(headings.size()>1){
            var refs=headings.values().stream().flatMap(List::stream).distinct().toList();
            issues.add(new Issue(n,"CONFLICTING_DOCUMENT_HEADINGS","Multiple incompatible document headings; page not assigned to one document",refs));
            return new Scope(n,DocumentKind.UNRESOLVED,"Conflicting observed headings",refs,List.of());
        }
        if(headings.size()==1){
            var e=headings.entrySet().iterator().next();
            return new Scope(n,e.getKey(),"Explicit observed standalone document heading",e.getValue(),fields);
        }
        // Classification is a candidate, only reinforced by explicitly
        // associated identity or domain-specific fields, never amount alone.
        var type=SemanticTables.context(page);String key=switch(type){
            case INSURANCE_CLAIM -> "claim_number";
            case INVOICE -> "invoice_number";
            case RECEIPT,MEDICAL_RECEIPT -> "receipt_number";
            case BANK_STATEMENT -> "account_number";
            default -> "";
        };
        var id=fields.stream().filter(f->f.role().equals(key)&&f.assertion() instanceof IntelligenceValue.Observed).toList();
        if(id.size()==1){
            var kind=switch(type){
                case INSURANCE_CLAIM -> DocumentKind.CLAIM;
                case INVOICE -> DocumentKind.INVOICE;
                case RECEIPT -> DocumentKind.RECEIPT;
                case MEDICAL_RECEIPT -> DocumentKind.MEDICAL_BILL;
                case BANK_STATEMENT -> DocumentKind.BANK_STATEMENT;
                default -> DocumentKind.OTHER;
            };
            // A medical invoice often has invoice rather than receipt ID;
            // without a corroborating heading it is intentionally not inferred.
            return new Scope(n,kind,"Semantic type supported by explicitly associated document identifier",proof(id),fields);
        }
        return new Scope(n,DocumentKind.OTHER,"No independently supported business document scope",List.of(),List.of());
    }
}
