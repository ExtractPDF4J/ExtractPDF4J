package com.extractpdf4j.intelligence;

import java.util.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;
import static com.extractpdf4j.intelligence.SemanticFinancialReconciliation.*;

final class BusinessReconciliation {
    private static Input input(Claim c){return new Input(c.id(),c.role(),c.assertion());}
    private static Input missing(String r){return new Input("unresolved/"+r,r,IntelligenceValue.unresolved(IntelligenceValue.Reason.ABSENT_VALUE,null,"business_reconciliation",List.of()));}
    private static Input field(Scope s,String r){return unique(s,r).map(BusinessReconciliation::input).orElse(null);}
    private static Input row(BusinessDocumentResult.Record r,String k){
        var values=r.roles().getOrDefault(k,List.of());
        return values.size()==1?input(values.get(0)):null; // never choose a repeated operand
    }
    private static Input currency(Scope s){
        var a=field(s,"currency");var b=field(s,"payment_currency");
        if(a==null)return b;if(b==null)return a;
        return a.assertion().normalized().isPresent()&&a.assertion().normalized().equals(b.assertion().normalized())?a:missing("currency");
    }
    private static void check(List<Check> out,Scope s,String formula,Operation operation,Input target,Input... operands){
        if(target==null)return;
        var ins=Arrays.stream(operands).map(i->i==null?missing("operand"):i).toList();
        out.add(compare(target.claimId()+"/check/"+out.size(),s.page(),operation,formula,ins,target,currency(s)));
    }
    private static void balance(List<Check> out,Scope s,Input prior,BusinessDocumentResult.Record next){
        if(prior==null)return;
        var target=row(next,"balance");var signed=row(next,"signed_amount");var debit=row(next,"debit");var credit=row(next,"credit");
        if(target==null)return;
        if(signed!=null&&debit==null&&credit==null){check(out,s,"previous balance + signed movement = running balance",Operation.SUM,target,prior,signed);return;}
        if(signed==null&&(debit==null)!=(credit==null)){
            var amount=debit==null?credit:debit;
            if(amount.assertion().normalized().flatMap(ValueNormalization.Normalized::decimal).filter(d->d.signum()>=0).isPresent()){
                check(out,s,debit==null?"previous balance + credit = running balance":"previous balance − debit = running balance",
                    debit==null?Operation.SUM:Operation.SUBTRACT,target,prior,amount);return;
            }
        }
        check(out,s,"previous balance ± movement = running balance (direction unresolved)",Operation.SUM,target,prior,missing("transaction_direction"));
    }
    static List<Check> analyze(List<Scope> scopes,List<BusinessDocumentResult.Record> records,List<BusinessDomainTables.Coverage> coverage,List<Link> links,List<Issue> issues){
        var out=new ArrayList<Check>();
        for(var s:scopes){
            var k=s.kind();if(k==DocumentKind.OTHER||k==DocumentKind.UNRESOLVED)continue;
            var local=records.stream().filter(r->r.origins().size()==1&&r.origins().get(0).page()==s.page()).toList();
            if(k==DocumentKind.CLAIM||k==DocumentKind.BENEFIT_STATEMENT){
                check(out,s,"claimed amount − insurer benefit = patient contribution",Operation.SUBTRACT,field(s,"patient_contribution"),field(s,"claim_amount"),field(s,"benefit_amount"));
                check(out,s,"claimed amount − eligible amount = noncovered amount",Operation.SUBTRACT,field(s,"noncovered_amount"),field(s,"claim_amount"),field(s,"eligible_amount"));
                for(var r:local)if(r.kind()==RecordKind.CLAIM_EXPENSE){
                    check(out,s,"expense claimed − insurer benefit = patient contribution",Operation.SUBTRACT,row(r,"patient_contribution"),row(r,"claimed_amount"),row(r,"benefit_amount"));
                    check(out,s,"expense claimed − eligible = noncovered amount",Operation.SUBTRACT,row(r,"noncovered_amount"),row(r,"claimed_amount"),row(r,"eligible_amount"));
                }
            }else if(k!=DocumentKind.BANK_STATEMENT){
                for(var r:local)if(row(r,"quantity")!=null||row(r,"unit_price")!=null)
                    check(out,s,"quantity × unit price = line amount",Operation.MULTIPLY,row(r,"amount"),row(r,"quantity"),row(r,"unit_price"));
                var subtotal=field(s,"subtotal");
                if(subtotal!=null){
                    var operands=new ArrayList<Input>();operands.add(subtotal);
                    for(String role:List.of("tax","shipping","discount")){var f=field(s,role);if(f!=null)operands.add(f);}
                    check(out,s,"subtotal + explicitly displayed tax/shipping − discount = total",Operation.ADD_SUBTRACT,field(s,"total"),operands.toArray(Input[]::new));
                }
                if(field(s,"amount_paid")!=null)check(out,s,"total − amount paid = amount due",Operation.SUBTRACT,field(s,"amount_due"),field(s,"total"),field(s,"amount_paid"));
            }
            var tables=coverage.stream().filter(c->c.page()==s.page()).toList();
            if(tables.size()==1){
                var c=tables.get(0);
                var rows=local.stream().filter(r->c.recordIds().contains(r.id())).sorted(Comparator.comparingInt(r->r.origins().get(0).rowIndex())).toList();
                boolean full=c.complete()&&!rows.isEmpty()&&rows.size()==c.recordIds().size();
                if(c.kind()==RecordKind.BANK_TRANSACTION){
                    if(full)balance(out,s,field(s,"opening_balance"),rows.get(0));
                    for(int i=1;i<rows.size();i++)if(rows.get(i-1).origins().get(0).rowIndex()+1==rows.get(i).origins().get(0).rowIndex())
                        balance(out,s,row(rows.get(i-1),"balance"),rows.get(i));
                    if(full)check(out,s,"last running balance = closing balance",Operation.IDENTITY,field(s,"closing_balance"),row(rows.get(rows.size()-1),"balance"));
                }
                var aggregates=switch(c.kind()){
                    case BANK_TRANSACTION->Map.of("debit","total_debits","credit","total_credits");
                    case CLAIM_EXPENSE->Map.of("claimed_amount","claim_amount","eligible_amount","eligible_amount","benefit_amount","benefit_amount","patient_contribution","patient_contribution");
                    default->Map.of("amount","subtotal");
                };
                for(var e:aggregates.entrySet()){
                    if(!c.headerRoles().contains(e.getKey())||field(s,e.getValue())==null)continue;
                    var operands=new ArrayList<Input>();
                    for(var r:rows){
                        var v=row(r,e.getKey());
                        // A blank debit/credit in an otherwise verified row is
                        // an absence, not a fabricated zero.
                        if(v!=null||c.kind()!=RecordKind.BANK_TRANSACTION)operands.add(v);
                    }
                    if(!full||operands.isEmpty())operands.add(missing("complete_table_coverage"));
                    check(out,s,"sum of observed "+e.getKey()+" = "+e.getValue(),Operation.SUM,field(s,e.getValue()),operands.toArray(Input[]::new));
                }
            }else if(tables.size()>1)issues.add(new Issue(s.page(),"MULTIPLE_FINANCIAL_TABLES","Page-level aggregate ownership is unresolved",List.of()));
        }
        // A single explicitly referenced bill may corroborate the claimed
        // charge, but it cannot establish eligibility or reimbursement.
        // Multiple attachments or duplicate candidates make ownership unclear.
        for(var link:links)if(link.kind()==LinkKind.SUPPORTS_CLAIM&&link.basis().equals("Exact explicit supporting-document reference")){
            if(links.stream().filter(l->l.kind()==LinkKind.SUPPORTS_CLAIM&&l.toPage()==link.toPage()).count()!=1||
                links.stream().anyMatch(l->l.kind()==LinkKind.POSSIBLE_DUPLICATE&&(l.fromPage()==link.fromPage()||l.toPage()==link.fromPage())))continue;
            var claim=scopes.stream().filter(s->s.page()==link.toPage()).findFirst().orElseThrow();
            var bill=scopes.stream().filter(s->s.page()==link.fromPage()).findFirst().orElseThrow();
            var billed=field(bill,"total");var claimed=field(claim,"claim_amount");
            if(billed==null||claimed==null)continue;
            var currClaim=currency(claim);var currBill=currency(bill);
            if(currClaim==null||currBill==null||currClaim.assertion().normalized().isEmpty()||
                !currClaim.assertion().normalized().equals(currBill.assertion().normalized())){
                issues.add(new Issue(claim.page(),"PACKET_CURRENCY_UNRESOLVED","Supporting charge and claim currency not independently established on both pages",link.evidenceRefs()));continue;
            }
            var check=compare(claimed.claimId()+"/packet-charge",claim.page(),Operation.IDENTITY,
                "Supporting document total compared with claimed charge; partial claims can legitimately differ",
                List.of(billed),claimed,currClaim);
            var refs=new LinkedHashSet<>(check.evidenceRefs());refs.addAll(link.evidenceRefs());refs.addAll(currClaim.assertion().evidenceRefs());refs.addAll(currBill.assertion().evidenceRefs());
            out.add(new Check(check.id(),check.page(),check.status(),check.formula(),check.reason(),check.operation(),check.inputs(),check.target(),check.derived(),check.difference(),List.copyOf(refs)));
        }
        return List.copyOf(out);
    }
}
