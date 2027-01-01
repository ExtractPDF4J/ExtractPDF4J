package com.extractpdf4j.intelligence;

import java.util.*;
import com.extractpdf4j.ocr.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;
import static com.extractpdf4j.intelligence.SemanticFinancialReconciliation.*;

final class BusinessReconciliation {
    private static Input input(Claim c){return new Input(c.id(),c.role(),c.assertion());}
    private static Input missing(String r){return new Input("unresolved/"+r,r,IntelligenceValue.unresolved(IntelligenceValue.Reason.ABSENT_VALUE,null,"business_reconciliation",List.of()));}
    private static Input field(Scope s,String r){
        var claims=s.fields().stream().filter(c->c.role().equals(r)).toList();
        return claims.size()==1?input(claims.get(0)):claims.isEmpty()?null:missing(r);
    }
    private static Input row(BusinessDocumentResult.Record r,String k){
        var values=r.roles().getOrDefault(k,List.of());
        return values.size()==1?input(values.get(0)):(!values.isEmpty()||r.unresolvedRoles().contains(k))?missing(k):null; // never choose a repeated operand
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
            if(amount.assertion().normalized().flatMap(ValueNormalization.Normalized::decimal).isPresent()){
                check(out,s,debit==null?"previous balance + credit = running balance":"previous balance − debit = running balance",
                    debit==null?Operation.SUM:Operation.SUBTRACT,target,prior,amount);return;
            }
        }
        check(out,s,"previous balance ± movement = running balance (direction unresolved)",Operation.SUM,target,prior,missing("transaction_direction"));
    }
    private static void patientShare(List<Check> out,Scope s,Input target,Input claimed,Input benefit,Input otherPayer,Input adjustment){
        if(adjustment!=null){
            // A generic adjustment can affect several insurance components;
            // do not guess its meaning or sign in patient responsibility.
            check(out,s,"patient contribution with adjustment (allocation unresolved)",Operation.SUBTRACT,target,claimed,missing("adjustment_allocation"));
        }else if(otherPayer!=null)check(out,s,"claimed amount − insurer benefit − other payer contribution = patient contribution",
                Operation.SUBTRACT_MULTIPLE,target,claimed,benefit,otherPayer);
        else check(out,s,"claimed amount − insurer benefit = patient contribution",Operation.SUBTRACT,target,claimed,benefit);
    }
    private static void claimCarry(List<Check> out,Scope s,List<BusinessDocumentResult.Record> rows,BusinessDomainTables.Coverage cover,boolean full){
        for(String role:List.of("claimed_amount","eligible_amount","benefit_amount")){
            var brought=field(s,"brought_forward_"+role);
            for(String targetRole:List.of("carried_forward_"+role,"cumulative_"+role)){
                var target=field(s,targetRole);if(target==null)continue;
                var operands=new ArrayList<Input>();
                if(brought!=null)operands.add(brought);
                else if(s.page()!=1)operands.add(missing("initial_cumulative_balance"));
                for(var r:rows)operands.add(row(r,role));
                if(!full||!cover.headerRoles().contains(role)||operands.isEmpty())operands.add(missing("complete_table_coverage"));
                check(out,s,"brought forward (if observed) + page "+role+" = "+targetRole,Operation.SUM,target,operands.toArray(Input[]::new));
            }
        }
    }
    private static boolean observed(Input a){return a!=null&&a.assertion() instanceof IntelligenceValue.Observed;}
    private static boolean sameObserved(Input a,Input b){
        return a!=null&&b!=null&&a.assertion() instanceof IntelligenceValue.Observed&&b.assertion() instanceof IntelligenceValue.Observed&&
            a.assertion().normalized().isPresent()&&a.assertion().normalized().equals(b.assertion().normalized());
    }
    private static List<EvidenceCatalog.Ref> cue(SemanticDocumentResult source,int page){
        var p=source.projection().legacyDocument().pages().stream().filter(x->x.number()==page).findFirst().orElse(null);
        if(p==null)return List.of();
        for(var block:p.evidence().layout().blocks())if(block.kind()==OcrLayout.Kind.TEXT&&
            Set.of("continued","continued from previous page","statement continued","transactions continued","claim continued","benefit statement continued","claim expenses continued").contains(SemanticTables.norm(block.text()))){
            var v=IntelligenceValue.resolveCorroborated(source.projection().evidence(),page,block.tokenIndices(),block.box(),block.text(),"business_continuation_cue",ValueNormalization.Type.TEXT,false);
            if(v instanceof IntelligenceValue.Observed)return v.evidenceRefs();
        }
        return List.of();
    }
    private static List<BusinessDocumentResult.Record> coveredRows(BusinessDomainTables.Coverage c,List<BusinessDocumentResult.Record> records){
        if(!c.complete())return List.of();
        var rows=records.stream().filter(r->r.complete()&&r.origins().size()==1&&c.recordIds().contains(r.id())).sorted(Comparator.comparingInt(r->r.origins().get(0).rowIndex())).toList();
        return rows.size()==c.recordIds().size()?rows:List.of();
    }
    private static void withProof(List<Check> out,int start,Collection<EvidenceCatalog.Ref> evidence){
        for(int i=start;i<out.size();i++){
            var c=out.get(i);var refs=new LinkedHashSet<>(c.evidenceRefs());refs.addAll(evidence);
            out.set(i,new Check(c.id(),c.page(),c.status(),c.formula(),c.reason(),c.operation(),c.inputs(),c.target(),c.derived(),c.difference(),List.copyOf(refs)));
        }
    }
    /** Adjacent pages alone, equal values, or similar geometry never establish
     * continuity. Require explicit same identity, compatible independently
     * verified schemas and a continuation cue or explicit carry pair. */
    private static void reconcileContinuations(List<Check> out,List<Scope> scopes,List<BusinessDocumentResult.Record> records,
                                               List<BusinessDomainTables.Coverage> coverage,List<Issue> issues,SemanticDocumentResult source){
        var sorted=scopes.stream().sorted(Comparator.comparingInt(Scope::page)).toList();
        for(int i=1;i<sorted.size();i++){
            var a=sorted.get(i-1);var b=sorted.get(i);
            if(b.page()!=a.page()+1||a.kind()!=b.kind()||!Set.of(DocumentKind.BANK_STATEMENT,DocumentKind.CLAIM,DocumentKind.BENEFIT_STATEMENT).contains(a.kind()))continue;
            boolean bank=a.kind()==DocumentKind.BANK_STATEMENT;
            var roles=bank?List.of("balance"):List.of("claimed_amount","eligible_amount","benefit_amount");
            var proof=new LinkedHashSet<EvidenceCatalog.Ref>(cue(source,b.page()));
            boolean pair=roles.stream().anyMatch(r->observed(field(a,"carried_forward_"+r))&&observed(field(b,"brought_forward_"+r)));
            if(proof.isEmpty()&&!pair)continue;
            String identity=bank?"account_number":"claim_number";
            var ida=field(a,identity);var idb=field(b,identity);
            var ca=currency(a);var cb=currency(b);
            var first=coverage.stream().filter(c->c.page()==a.page()).toList();var second=coverage.stream().filter(c->c.page()==b.page()).toList();
            boolean conflicts=List.of("member_number","policy_number","statement_start_date","statement_end_date","billing_period").stream()
                .anyMatch(k->field(a,k)!=null&&field(b,k)!=null&&!sameObserved(field(a,k),field(b,k)));
            if(!sameObserved(ida,idb)||!sameObserved(ca,cb)||conflicts||first.size()!=1||second.size()!=1||
                !first.get(0).headerRoles().equals(second.get(0).headerRoles())){
                issues.add(new Issue(b.page(),"CROSS_PAGE_CONTEXT_UNRESOLVED","Continuation lacks matching verified identity, currency, or compatible table scope",List.copyOf(proof)));continue;
            }
            var left=coveredRows(first.get(0),records);var right=coveredRows(second.get(0),records);
            if(left.isEmpty()||right.isEmpty()){
                issues.add(new Issue(b.page(),"CROSS_PAGE_COVERAGE_UNRESOLVED","Both adjoining tables require complete, unambiguous record coverage",List.copyOf(proof)));continue;
            }
            for(var v:List.of(ida,idb,ca,cb))proof.addAll(v.assertion().evidenceRefs());
            for(var r:List.of(left.get(left.size()-1),right.get(0)))proof.addAll(r.evidenceRefs());
            int start=out.size();
            for(String role:roles){
                var carried=field(a,"carried_forward_"+role);var brought=field(b,"brought_forward_"+role);
                if(carried!=null&&brought!=null){
                    check(out,b,"previous page carried forward "+role+" = brought forward "+role,Operation.IDENTITY,brought,carried);
                    proof.addAll(carried.assertion().evidenceRefs());proof.addAll(brought.assertion().evidenceRefs());
                    unique(a,"carried_forward_"+role).ifPresent(c->proof.addAll(c.labelEvidence()));
                    unique(b,"brought_forward_"+role).ifPresent(c->proof.addAll(c.labelEvidence()));
                }
            }
            if(bank){
                var previous=row(left.get(left.size()-1),"balance");
                var opened=field(b,"brought_forward_balance");
                if(opened==null)opened=field(b,"opening_balance");
                if(opened!=null)check(out,b,"previous page last running balance = next page opening/brought forward balance",Operation.IDENTITY,opened,previous);
                else balance(out,b,previous,right.get(0));
            }
            withProof(out,start,proof);
        }
    }
    static List<Check> analyze(List<Scope> scopes,List<BusinessDocumentResult.Record> records,List<BusinessDomainTables.Coverage> coverage,List<Link> links,List<Issue> issues,SemanticDocumentResult source){
        var out=new ArrayList<Check>();
        for(var s:scopes){
            var k=s.kind();if(k==DocumentKind.OTHER||k==DocumentKind.UNRESOLVED)continue;
            var local=records.stream().filter(r->r.origins().size()==1&&r.origins().get(0).page()==s.page()).toList();
            if(k==DocumentKind.CLAIM||k==DocumentKind.BENEFIT_STATEMENT){
                patientShare(out,s,field(s,"patient_contribution"),field(s,"claim_amount"),field(s,"benefit_amount"),field(s,"other_payer_amount"),field(s,"adjustment_amount"));
                check(out,s,"claimed amount − eligible amount = noncovered amount",Operation.SUBTRACT,field(s,"noncovered_amount"),field(s,"claim_amount"),field(s,"eligible_amount"));
                for(var r:local)if(r.kind()==RecordKind.CLAIM_EXPENSE){
                    patientShare(out,s,row(r,"patient_contribution"),row(r,"claimed_amount"),row(r,"benefit_amount"),row(r,"other_payer_amount"),row(r,"adjustment_amount"));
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
                    if(full){
                        var opening=field(s,"opening_balance");var brought=field(s,"brought_forward_balance");
                        balance(out,s,brought!=null?brought:opening,rows.get(0));
                        if(opening!=null&&brought!=null)check(out,s,"explicit opening balance = brought forward balance",Operation.IDENTITY,brought,opening);
                    }
                    for(int i=1;i<rows.size();i++)if(rows.get(i-1).origins().get(0).rowIndex()+1==rows.get(i).origins().get(0).rowIndex())
                        balance(out,s,row(rows.get(i-1),"balance"),rows.get(i));
                    if(full){
                        check(out,s,"last running balance = closing balance",Operation.IDENTITY,field(s,"closing_balance"),row(rows.get(rows.size()-1),"balance"));
                        check(out,s,"last running balance = carried forward balance",Operation.IDENTITY,field(s,"carried_forward_balance"),row(rows.get(rows.size()-1),"balance"));
                    }
                }
                var aggregates=switch(c.kind()){
                    case BANK_TRANSACTION->Map.of("debit","total_debits","credit","total_credits","signed_amount","total_signed_amount");
                    case CLAIM_EXPENSE->Map.of("claimed_amount","claim_amount","eligible_amount","eligible_amount","benefit_amount","benefit_amount","patient_contribution","patient_contribution","other_payer_amount","other_payer_amount","adjustment_amount","adjustment_amount");
                    default->Map.of("amount","subtotal");
                };
                for(var e:aggregates.entrySet()){
                    if(!c.headerRoles().contains(e.getKey())||field(s,e.getValue())==null)continue;
                    // A cumulative marker changes the meaning of a page total.
                    // Do not compare page-only rows to a possibly cumulative field.
                    if(c.kind()==RecordKind.CLAIM_EXPENSE&&(field(s,"brought_forward_"+e.getKey())!=null||field(s,"carried_forward_"+e.getKey())!=null))continue;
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
                if(c.kind()==RecordKind.CLAIM_EXPENSE)claimCarry(out,s,rows,c,full);
            }else if(tables.size()>1)issues.add(new Issue(s.page(),"MULTIPLE_FINANCIAL_TABLES","Page-level aggregate ownership is unresolved",List.of()));
        }
        reconcileContinuations(out,scopes,records,coverage,issues,source);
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
