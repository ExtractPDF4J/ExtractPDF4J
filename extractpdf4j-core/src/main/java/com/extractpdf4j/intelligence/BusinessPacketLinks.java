package com.extractpdf4j.intelligence;

import java.util.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;

final class BusinessPacketLinks {
    private static boolean claim(Scope s){return s.kind()==DocumentKind.CLAIM||s.kind()==DocumentKind.BENEFIT_STATEMENT;}
    private static boolean support(Scope s){return Set.of(DocumentKind.MEDICAL_BILL,DocumentKind.INVOICE,DocumentKind.RECEIPT).contains(s.kind());}
    private static List<Claim> equal(Scope a,Scope b,String key){
        var x=observed(a,key);var y=observed(b,key);
        if(x.isEmpty()||y.isEmpty())return List.of();
        String v=identity(x.get());
        return SemanticTables.referenceLiteral(v)&&v.equals(identity(y.get()))?List.of(x.get(),y.get()):List.of();
    }
    private static boolean conflict(Scope a,Scope b,String key){
        var x=unique(a,key);var y=unique(b,key);
        return x.isPresent()&&y.isPresent()&&
            (!(x.get().assertion() instanceof IntelligenceValue.Observed)||!(y.get().assertion() instanceof IntelligenceValue.Observed)||
             !identity(x.get()).equals(identity(y.get())));
    }
    private static Link link(LinkKind kind,Scope from,Scope to,String basis,List<Claim> claims){
        return new Link(kind,from.page(),to.page(),basis,claims.stream().map(Claim::id).toList(),proof(claims));
    }
    static List<Link> analyze(List<Scope> scopes,List<Issue> issues){
        if(scopes.size()>256){issues.add(new Issue(0,"PACKET_BUDGET","Cross-document identity comparison budget exceeded",List.of()));return List.of();}
        var result=new ArrayList<Link>();
        for(var receipt:scopes)if(support(receipt)){
            var candidates=new ArrayList<Link>();
            for(var c:scopes)if(claim(c)){
                if(List.of("claim_number","policy_number","member_number","receipt_number","invoice_number").stream().anyMatch(k->conflict(c,receipt,k)))continue;
                var refs=new ArrayList<Claim>();
                for(String id:List.of("receipt_number","invoice_number"))refs.addAll(equal(c,receipt,id));
                if(!refs.isEmpty())candidates.add(link(LinkKind.SUPPORTS_CLAIM,receipt,c,"Exact explicit supporting-document reference",refs));
                else{
                    var ids=equal(c,receipt,"claim_number");
                    if(!ids.isEmpty())candidates.add(link(LinkKind.SUPPORTS_CLAIM,receipt,c,"Exact explicitly observed claim identifier",ids));
                }
            }
            if(candidates.size()==1)result.add(candidates.get(0));
            else if(!candidates.isEmpty())issues.add(new Issue(receipt.page(),"AMBIGUOUS_CLAIM_LINK","Multiple matching claim pages; no unique supporting relationship established",
                candidates.stream().flatMap(l->l.evidenceRefs().stream()).distinct().toList()));
        }
        for(int i=0;i<scopes.size();i++)for(int j=i+1;j<scopes.size();j++){
            var a=scopes.get(i);var b=scopes.get(j);
            // A repeated identifier on claim pages can simply be a continuation.
            // Duplicate-review candidates are restricted to supporting bills.
            if(!support(a)||!support(b))continue;
            var provider=equal(a,b,"provider_number");if(provider.isEmpty())continue;
            if(conflict(a,b,"claim_number")||conflict(a,b,"receipt_number")||conflict(a,b,"invoice_number"))continue;
            var refs=new ArrayList<>(provider);
            for(String key:List.of("receipt_number","invoice_number"))refs.addAll(equal(a,b,key));
            if(refs.size()>provider.size())result.add(link(LinkKind.POSSIBLE_DUPLICATE,a,b,"Same explicit provider and supporting-document identifier; review only, not deduplicated",refs));
        }
        return List.copyOf(result);
    }
}
