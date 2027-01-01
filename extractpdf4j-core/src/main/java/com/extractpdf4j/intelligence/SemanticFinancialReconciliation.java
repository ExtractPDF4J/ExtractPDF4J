package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.OcrSemanticRecords;
import java.math.BigDecimal;
import java.util.*;
import static com.extractpdf4j.intelligence.DocumentIntelligenceResult.*;

/**
 * Non-mutating comparisons of explicitly observed financial operands.
 * Computations are separate derived diagnostics; a mismatch never causes
 * correction or replacement of an extracted value.
 */
public final class SemanticFinancialReconciliation {
    private SemanticFinancialReconciliation(){}
    /** Comparison outcome, not a correction of the document or a payment decision. */
    public enum Status { RECONCILED, MISMATCH, INSUFFICIENT_EVIDENCE, NOT_APPLICABLE }
    public enum Operation { SUM, SUBTRACT, MULTIPLY, ADD_SUBTRACT, IDENTITY, SUBTRACT_MULTIPLE }
    public record Input(String claimId,String role,IntelligenceValue assertion){}
    public record DerivedAmount(String state,String method,BigDecimal value,String currency,List<Input> inputs,
                                List<EvidenceCatalog.Ref> evidenceRefs){
        public DerivedAmount{inputs=List.copyOf(inputs);evidenceRefs=List.copyOf(evidenceRefs);}
    }
    public record Check(String id,int page,Status status,String formula,String reason,Operation operation,List<Input> inputs,Input target,
                        Optional<DerivedAmount> derived,Optional<BigDecimal> difference,List<EvidenceCatalog.Ref> evidenceRefs){
        public Check{inputs=List.copyOf(inputs);evidenceRefs=List.copyOf(evidenceRefs);}
        public List<String> inputClaimIds(){return inputs.stream().map(Input::claimId).distinct().toList();}
    }
    static List<Check> analyze(DocumentIntelligenceResult result,Map<Integer,List<SemanticTables.Model>> models){
        var checks=new ArrayList<Check>();var byPage=new LinkedHashMap<Integer,List<RecordClaim>>();
        result.records().forEach(r->byPage.computeIfAbsent(r.page(),k->new ArrayList<>()).add(r));
        for(var p:result.legacyDocument().pages()){
            int page=p.number();String pid=DocumentGraph.pageId(result.evidence(),page);
            var records=byPage.getOrDefault(page,List.of());var currency=field(result,page,"payment_currency","currency");
            for(var r:records){
                if(Set.of(OcrSemanticRecords.Kind.INVOICE_LINE,OcrSemanticRecords.Kind.RECEIPT_LINE).contains(r.kind())){
                    if(r.values().containsKey("quantity")||r.values().containsKey("unit_price"))
                        checks.add(compare(pid+"/reconcile/line/"+checks.size(),page,Operation.MULTIPLY,"quantity × unit price = line amount",
                                List.of(operand(r,"quantity"),operand(r,"unit_price")),operand(r,"amount"),currency));
                    else checks.add(new Check(pid+"/reconcile/line/"+checks.size(),page,Status.NOT_APPLICABLE,
                            "quantity × unit price = line amount","No observed quantity or unit-price roles",Operation.MULTIPLY,List.of(),operand(r,"amount"),Optional.empty(),Optional.empty(),operand(r,"amount").assertion().evidenceRefs()));
                }
            }
            List<SemanticTables.Model> financial=models.getOrDefault(page,List.of()).stream().filter(m->Set.of(OcrSemanticRecords.Kind.INVOICE_LINE,OcrSemanticRecords.Kind.RECEIPT_LINE).contains(m.kind())).toList();
            if(financial.size()==1){
                var m=financial.get(0);var lineRecords=records.stream().filter(r->r.tableIndex()==m.index()&&r.kind()==m.kind()).toList();
                int expected=0;boolean complete=true;
                for(int i=m.firstDataRow();i<m.grid().rows();i++){
                    var row=SemanticTables.row(m,i);if(!SemanticTables.meaningful(row,m.kind())){complete=false;continue;}
                    expected++;final int ri=i;
                    if(lineRecords.stream().filter(r->r.rowIndex()==ri).count()!=1)complete=false;
                }
                var subtotal=field(result,page,"subtotal");
                if(subtotal!=null){
                    var inputs=lineRecords.stream().map(r->operand(r,"amount")).toList();
                    if(!complete||inputs.size()!=expected||expected<1)
                        checks.add(unavailable(pid+"/reconcile/subtotal",page,Operation.SUM,"sum of line amounts = subtotal",inputs,subtotal,"Table coverage or record ownership unresolved"));
                    else checks.add(compare(pid+"/reconcile/subtotal",page,Operation.SUM,"sum of line amounts = subtotal",inputs,subtotal,currency));
                }
                var total=field(result,page,"total");
                if(subtotal!=null&&total!=null){
                    var operands=new ArrayList<Input>();operands.add(subtotal);
                    addIfPresent(operands,field(result,page,"tax"));addIfPresent(operands,field(result,page,"shipping"));addIfPresent(operands,field(result,page,"discount"));
                    // Compare only the explicitly displayed components.
                    // Missing components are never asserted to equal zero.
                    checks.add(compare(pid+"/reconcile/total",page,Operation.ADD_SUBTRACT,"subtotal + observed tax + observed shipping − observed discount = total",
                            operands,total,currency));
                }
                var paid=field(result,page,"amount_paid");var due=field(result,page,"amount_due");
                if(total!=null&&(paid!=null||due!=null))
                    checks.add(compare(pid+"/reconcile/paid",page,Operation.SUBTRACT,"total − amount paid = outstanding amount",List.of(total,paid==null?missing("amount_paid"):paid),due==null?missing("amount_due"):due,currency));
            }
            var bank=records.stream().filter(r->r.kind()==OcrSemanticRecords.Kind.BANK_TRANSACTION&&r.tableIndex()>=0)
                    .sorted(Comparator.comparingInt(RecordClaim::tableIndex).thenComparingInt(RecordClaim::rowIndex)).toList();
            if(!bank.isEmpty()){
                var opening=field(result,page,"opening_balance");var closing=field(result,page,"closing_balance");
                boolean single=bank.stream().map(RecordClaim::tableIndex).distinct().count()==1;
                if(single&&opening!=null)checks.add(balance(pid+"/reconcile/opening",page,opening,bank.get(0),currency));
                for(int i=1;i<bank.size();i++){
                    var prior=bank.get(i-1);var next=bank.get(i);
                    if(prior.tableIndex()!=next.tableIndex()||next.rowIndex()!=prior.rowIndex()+1)continue;
                    checks.add(balance(pid+"/reconcile/running/"+i,page,operand(prior,"balance"),next,currency));
                }
                if(single&&closing!=null)checks.add(compare(pid+"/reconcile/closing",page,Operation.IDENTITY,"last observed running balance = closing balance",List.of(operand(bank.get(bank.size()-1),"balance")),closing,currency));
            }
            var claimed=field(result,page,"claim_amount","claimed_amount");var reimbursement=field(result,page,"benefit_amount");
            var contribution=field(result,page,"patient_contribution");
            if(claimed!=null&&(reimbursement!=null||contribution!=null))
                checks.add(compare(pid+"/reconcile/claim",page,Operation.SUBTRACT,"claim amount − reimbursement = patient contribution",
                        List.of(claimed,reimbursement==null?missing("benefit_amount"):reimbursement),contribution==null?missing("patient_contribution"):contribution,currency));
        }
        // Only Phase 3 verified links authorize cross-page balance
        // continuation; identical geometry or page order alone is not identity.
        for(var edge:result.graph().edges())if(edge.relation()==DocumentGraph.Relation.CONTINUES_TABLE){
            var from=result.graph().nodes().get(edge.from());var to=result.graph().nodes().get(edge.to());
            if(from==null||to==null||to.page()!=from.page()+1)continue;
            var past=byPage.getOrDefault(from.page(),List.of()).stream().filter(r->r.kind()==OcrSemanticRecords.Kind.BANK_TRANSACTION&&
                    DocumentGraph.tableId(result.evidence(),r.page(),r.tableIndex()).equals(edge.from())).max(Comparator.comparingInt(RecordClaim::rowIndex));
            var next=byPage.getOrDefault(to.page(),List.of()).stream().filter(r->r.kind()==OcrSemanticRecords.Kind.BANK_TRANSACTION&&
                    DocumentGraph.tableId(result.evidence(),r.page(),r.tableIndex()).equals(edge.to())).min(Comparator.comparingInt(RecordClaim::rowIndex));
            if(past.isPresent()&&next.isPresent()){
                Input cur=field(result,to.page(),"payment_currency","currency"),previousCur=field(result,from.page(),"payment_currency","currency");
                // Never inherit a currency across page boundaries without
                // two matching explicit currency observations.
                if(cur!=null&&previousCur!=null&&cur.assertion().normalized().isPresent()&&previousCur.assertion().normalized().isPresent()
                        &&cur.assertion().normalized().get().equals(previousCur.assertion().normalized().get()))
                    checks.add(balance(DocumentGraph.pageId(result.evidence(),to.page())+"/reconcile/cross-page/"+checks.size(),to.page(),operand(past.get(),"balance"),next.get(),cur));
                else checks.add(unavailable(DocumentGraph.pageId(result.evidence(),to.page())+"/reconcile/cross-page/"+checks.size(),to.page(),Operation.ADD_SUBTRACT,
                        "previous page balance ± transaction = next page balance",List.of(operand(past.get(),"balance")),operand(next.get(),"balance"),"Cross-page currency context unresolved"));
            }
        }
        return List.copyOf(checks);
    }
    private static Check balance(String id,int page,Input previous,RecordClaim r,Input currency){
        boolean debit=r.values().containsKey("debit"),credit=r.values().containsKey("credit");
        if(debit==credit)return unavailable(id,page,Operation.ADD_SUBTRACT,"previous balance ± transaction = running balance",
                List.of(previous,operand(r,"debit"),operand(r,"credit")),operand(r,"balance"),"Exactly one observed debit or credit role required; absent amount is not zero");
        return compare(id,page,debit?Operation.SUBTRACT:Operation.SUM,
                debit?"previous balance − debit = running balance":"previous balance + credit = running balance",
                List.of(previous,operand(r,debit?"debit":"credit")),operand(r,"balance"),currency);
    }
    private static void addIfPresent(List<Input> target,Input input){if(input!=null)target.add(input);}
    private static Input operand(RecordClaim record,String role){return new Input(record.id()+"/value/"+role,role,record.values().getOrDefault(role,missing(role).assertion()));}
    private static Input missing(String role){return new Input("unresolved/"+role,role,IntelligenceValue.unresolved(IntelligenceValue.Reason.ABSENT_VALUE,null,"semantic_reconciliation",List.of()));}
    private static Input field(DocumentIntelligenceResult result,int page,String... keys){
        var names=Set.of(keys);var fields=result.fields().stream().filter(f->f.page()==page&&names.contains(f.key())).toList();
        if(fields.size()!=1)return fields.isEmpty()?null:missing(String.join("/",keys));
        var f=fields.get(0);return new Input(f.id(),f.key(),f.value());
    }
    private static List<EvidenceCatalog.Ref> refs(List<Input> inputs,Input target){
        var refs=new ArrayList<EvidenceCatalog.Ref>();inputs.forEach(i->refs.addAll(i.assertion().evidenceRefs()));if(target!=null)refs.addAll(target.assertion().evidenceRefs());
        return refs.stream().distinct().toList();
    }
    private static Check unavailable(String id,int page,Operation operation,String formula,List<Input> inputs,Input target,String reason){
        return new Check(id,page,Status.INSUFFICIENT_EVIDENCE,formula,reason,operation,inputs,target,Optional.empty(),Optional.empty(),refs(inputs,target));
    }
    /** Compare exact decimal inputs only. A separate explicit currency
     * observation can establish units for bare amounts in a verified scope;
     * it does not change any observed value or its normalization. */
    public static Check compare(String id,int page,Operation operation,String formula,List<Input> inputs,Input target,Input currency){
        Objects.requireNonNull(id);Objects.requireNonNull(operation);Objects.requireNonNull(formula);inputs=List.copyOf(inputs);
        if(inputs.isEmpty()||inputs.size()>100||target==null||!(target.assertion() instanceof IntelligenceValue.Observed)||
                inputs.stream().anyMatch(i->!(i.assertion() instanceof IntelligenceValue.Observed)))
            return unavailable(id,page,operation,formula,inputs,target,"Required observed inputs or target missing");
        if((operation==Operation.MULTIPLY||operation==Operation.SUBTRACT)&&inputs.size()!=2||operation==Operation.IDENTITY&&inputs.size()!=1||operation==Operation.SUBTRACT_MULTIPLE&&inputs.size()<3)
            return unavailable(id,page,operation,formula,inputs,target,"Invalid number of operands");
        long quantities=inputs.stream().filter(i->i.role().equals("quantity")).count();
        if(target.role().equals("quantity")||(operation==Operation.MULTIPLY?quantities!=1:quantities!=0))
            return unavailable(id,page,operation,formula,inputs,target,"Incompatible arithmetic operand roles");
        if(operation==Operation.ADD_SUBTRACT&&(inputs.stream().filter(i->i.role().equals("subtotal")).count()!=1||
                inputs.stream().anyMatch(i->!Set.of("subtotal","tax","shipping","discount").contains(i.role()))||
                inputs.stream().map(Input::role).distinct().count()!=inputs.size()))
            return unavailable(id,page,operation,formula,inputs,target,"Ambiguous total components");
        var all=new ArrayList<>(inputs);all.add(target);var codes=new HashSet<String>();boolean unknown=false;
        for(var input:all){
            var n=input.assertion().normalized().orElseThrow();
            if(n.decimal().isEmpty())return unavailable(id,page,operation,formula,inputs,target,"Non-numeric or ambiguous operand");
            boolean quantity=input.role().equals("quantity");
            if(quantity){if(n.type()!=ValueNormalization.Type.DECIMAL)return unavailable(id,page,operation,formula,inputs,target,"Quantity not an exact decimal");}
            else{
                if(n.type()!=ValueNormalization.Type.MONEY)return unavailable(id,page,operation,formula,inputs,target,"Money role without exact money normalization");
                if(n.currency()==null)unknown=true;else codes.add(n.currency());
            }
        }
        var proof=new ArrayList<>(inputs);boolean currencyUsed=false;
        if(unknown){
            if(currency==null||!(currency.assertion() instanceof IntelligenceValue.Observed)||currency.assertion().normalized().orElseThrow().type()!=ValueNormalization.Type.CURRENCY_CODE)
                return unavailable(id,page,operation,formula,inputs,target,"No explicit currency for bare amounts");
            codes.add(currency.assertion().normalized().orElseThrow().value());proof.add(currency);currencyUsed=true;
        }else if(currency!=null&&currency.assertion() instanceof IntelligenceValue.Observed&&currency.assertion().normalized().orElseThrow().type()==ValueNormalization.Type.CURRENCY_CODE)
            codes.add(currency.assertion().normalized().orElseThrow().value());
        if(codes.size()!=1||codes.contains("XXX")||codes.contains("XTS"))
            return unavailable(id,page,operation,formula,proof,target,"Unknown or conflicting currency; no conversion assumed");
        var accumulated=new ArrayList<EvidenceCatalog.Ref>();proof.forEach(i->accumulated.addAll(i.assertion().evidenceRefs()));accumulated.addAll(target.assertion().evidenceRefs());
        if(new HashSet<>(accumulated).size()!=accumulated.size()||accumulated.stream().map(EvidenceCatalog.Ref::observationSetId).distinct().count()!=1)
            return unavailable(id,page,operation,formula,proof,target,"Reused or foreign source evidence");
        var nums=inputs.stream().map(i->i.assertion().normalized().orElseThrow().decimal().orElseThrow()).toList();
        BigDecimal calculated=switch(operation){
            case SUM -> nums.stream().reduce(BigDecimal.ZERO,BigDecimal::add);
            case SUBTRACT -> nums.get(0).subtract(nums.get(1));
            case SUBTRACT_MULTIPLE -> nums.get(0).subtract(nums.subList(1,nums.size()).stream().reduce(BigDecimal.ZERO,BigDecimal::add));
            case MULTIPLY -> nums.get(0).multiply(nums.get(1));
            case IDENTITY -> nums.get(0);
            case ADD_SUBTRACT -> {
                BigDecimal value=BigDecimal.ZERO;
                for(int i=0;i<nums.size();i++)value=inputs.get(i).role().equals("discount")?value.subtract(nums.get(i)):value.add(nums.get(i));
                yield value;
            }
        };
        var expected=target.assertion().normalized().orElseThrow().decimal().orElseThrow();
        var delta=expected.subtract(calculated);
        var derived=new DerivedAmount("DERIVED","semantic-exact-decimal-v1",calculated,codes.iterator().next(),proof,refs(proof,null));
        String reason=(delta.signum()==0?"Exact comparison of observed operands":"Observed value differs from calculated amount; retained unchanged")+
                (currencyUsed?"; explicitly observed currency context":"")+(operation==Operation.ADD_SUBTRACT?"; displayed components only, no missing value assumed zero":"");
        return new Check(id,page,delta.signum()==0?Status.RECONCILED:Status.MISMATCH,formula,reason,operation,proof,target,Optional.of(derived),Optional.of(delta),refs(proof,target));
    }
}
