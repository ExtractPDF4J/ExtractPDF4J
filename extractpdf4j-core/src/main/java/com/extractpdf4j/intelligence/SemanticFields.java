package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;
import java.util.stream.Collectors;
import static com.extractpdf4j.intelligence.ValueNormalization.Type;

/** Bounded source-first field candidate scoring. Scores describe support,
 * not calibrated probabilities. A competing interpretation abstains. */
final class SemanticFields {
    private SemanticFields(){}
    record Link(String key,String label,List<EvidenceCatalog.Ref> labelRefs,Box labelBox,
                IntelligenceValue value,int support,List<String> reasons){
        Link{labelRefs=List.copyOf(labelRefs);reasons=List.copyOf(reasons);}
    }
    private record Span(List<EvidenceCatalog.Entry> tokens,String text,Box box,boolean delimiter){}
    private record Candidate(Span label,IntelligenceValue.Observed value,int score,List<String> reasons){}
    private static final Map<String,String> ALIASES=Map.ofEntries(
            Map.entry("invoice number","invoice_number"),Map.entry("invoice no","invoice_number"),
            Map.entry("receipt number","receipt_number"),Map.entry("receipt no","receipt_number"),
            Map.entry("claim number","claim_number"),Map.entry("claim reference","claim_number"),
            Map.entry("account number","account_number"),Map.entry("account no","account_number"),
            Map.entry("currency","payment_currency"),Map.entry("transaction currency","payment_currency"),
            Map.entry("billing currency","payment_currency"),Map.entry("payment currency","payment_currency"),
            Map.entry("subtotal","subtotal"),Map.entry("sub total","subtotal"),
            Map.entry("total","total"),Map.entry("grand total","total"),Map.entry("invoice total","total"),
            Map.entry("total paid","amount_paid"),Map.entry("amount paid","amount_paid"),
            Map.entry("amount due","amount_due"),Map.entry("balance due","amount_due"),Map.entry("outstanding amount","amount_due"),
            Map.entry("tax","tax"),Map.entry("gst","tax"),Map.entry("vat","tax"),Map.entry("total tax","tax"),
            Map.entry("discount","discount"),Map.entry("total discount","discount"),
            Map.entry("shipping","shipping"),Map.entry("shipping charge","shipping"),
            Map.entry("opening balance","opening_balance"),Map.entry("beginning balance","opening_balance"),
            Map.entry("closing balance","closing_balance"),Map.entry("ending balance","closing_balance"),
            Map.entry("claim amount","claim_amount"),Map.entry("claimed amount","claimed_amount"),
            Map.entry("reimbursement amount","benefit_amount"),Map.entry("benefit amount","benefit_amount"));
    private static final Set<String> MONEY=Set.of("amount","unit_price","total","subtotal","amount_paid","amount_due","tax","discount","shipping",
            "benefit_amount","claim_amount","claimed_amount","eligible_amount","patient_contribution","debit","credit","balance","opening_balance","closing_balance","paid","benefit");
    static Type type(String key,String value){
        if(MONEY.contains(key))return Type.MONEY;
        if(key.equals("payment_currency")||key.equals("currency"))return Type.CURRENCY_CODE;
        if(key.equals("quantity"))return Type.DECIMAL;
        if(key.equals("date")||key.endsWith("_date"))return ValueNormalization.normalize(value,Type.ISO_DATE).isPresent()?Type.ISO_DATE:Type.TEXT;
        return Type.TEXT;
    }
    private static boolean known(String label,String key){return key.equals(ALIASES.get(SemanticTables.norm(label)))||OcrDocumentAnalyzer.exactDefaultAlias(label.strip().replaceFirst(":$",""),key);}
    private static boolean reliable(EvidenceCatalog.Entry e){
        return SemanticTables.reliable(e);
    }
    static List<Link> analyze(OcrDocument.Page page,EvidenceCatalog cat,Collection<SemanticTables.Model> models){
        return analyze(page,cat,models,Map.of(),Set.of());
    }
    /** Optional domain vocabulary and exact money types; legacy callers retain
     * the original vocabulary and type semantics. */
    static List<Link> analyze(OcrDocument.Page page,EvidenceCatalog cat,Collection<SemanticTables.Model> models,
                              Map<String,String> domainAliases,Set<String> domainMoney){
        if(SpatialSemanticAssociations.provisional(page)||page.evidence().fields().size()>4000)return List.of();
        var tableTokens=new HashSet<Integer>();
        page.evidence().layout().tables().forEach(t->t.cells().forEach(c->tableTokens.addAll(c.tokenIndices())));
        models.forEach(m->m.grid().cells().forEach(c->tableTokens.addAll(c.tokenIndices())));
        var pageWords=cat.entries().values().stream().filter(e->e.ref().page()==page.number()).toList();
        var words=pageWords.stream().filter(e->!tableTokens.contains(e.ref().tokenIndex())&&
                !SpatialSemanticAssociations.localOrientation(page,List.of(e.ref().tokenIndex()))).toList();
        if(words.isEmpty())return List.of();
        // Use only the verified common page analysis frame. Source boxes
        // remain original and a provisional alternate is never promoted.
        boolean transformed=pageWords.stream().anyMatch(e->e.analysisBox()!=null&&!e.analysisBox().equals(e.sourceBox()));
        if(transformed&&(pageWords.stream().anyMatch(e->e.analysisBox()==null)||
                page.preparation().stream().noneMatch(t->t.startsWith("Spatial orientation: analysis rotated "))))return List.of();
        var lines=lines(words);var spans=new ArrayList<Span>();
        // Explicitly observed labels only. Enumerate bounded contiguous
        // phrases, using generic semantic vocabulary and recognized aliases.
        var vocabulary=new LinkedHashMap<String,Set<String>>();
        ALIASES.forEach((label,key)->vocabulary.computeIfAbsent(label,k->new LinkedHashSet<>()).add(key));
        for(var f:page.fields())if(f.label()!=null&&known(f.label(),f.key()))
            vocabulary.computeIfAbsent(SemanticTables.norm(f.label()),k->new LinkedHashSet<>()).add(f.key());
        domainAliases.forEach((label,key)->vocabulary.put(label,new LinkedHashSet<>(Set.of(key))));
        if(vocabulary.size()>256)return List.of();
        var labelKeys=new LinkedHashMap<Span,Set<String>>();
        for(var line:lines)for(int start=0;start<line.size();start++)for(int len=1;len<=5&&start+len<=line.size();len++){
            var ts=line.subList(start,start+len);if(ts.stream().anyMatch(e->!reliable(e)))break;
            if(len>1){
                var a=frame(ts.get(len-2));var b=frame(ts.get(len-1));
                if(b.x()-a.x()-a.width()>1.8*Math.min(a.height(),b.height()))break;
            }
            String text=raw(ts);boolean colon=text.endsWith(":");String label=text.replaceFirst(":$","");
            var keys=vocabulary.get(SemanticTables.norm(label));
            if(keys==null)keys=OcrDocumentAnalyzer.canonicalDefaultAlias(label).map(Set::of).orElse(null);
            if(keys==null||keys.size()!=1)continue;
            // Do not let "total" consume the prefix of "total tax", or
            // "account" the prefix of a longer explicitly observed label.
            Span span=new Span(List.copyOf(ts),label,frameBox(ts),colon);
            labelKeys.put(span,keys);
        }
        for(var entry:labelKeys.entrySet()){
            Span span=entry.getKey();
            boolean prefix=labelKeys.keySet().stream().anyMatch(s->s.tokens().size()>span.tokens().size()&&s.tokens().containsAll(span.tokens()));
            if(!prefix)spans.add(span);
        }
        if(spans.size()>256)return List.of();
        var candidates=new LinkedHashMap<String,List<Candidate>>();
        // First validate legacy suggestions using independently found label
        // tokens, exact source text and unambiguous geometry.
        for(var f:page.fields()){
            if(f.value()==null||f.value().isBlank()||("numeric_retry".equals(f.association())||"currency_context".equals(f.association())))continue;
            var val=literal(cat,page,f.key(),f.tokenIndices(),f.sourceBox(),f.value(),domainMoney);
            if(val==null||!words.containsAll(val.source()))continue;
            for(var s:spans)if(labelKeys.get(s).contains(f.key()))add(candidates,f.key(),s,val,pageWords,spans,page);
        }
        // Extract new explicit labels without depending on legacy field
        // candidates. Only deterministic datatype/geometry-compatible
        // value runs qualify. Unknown free prose is not promoted.
        for(var span:spans){
            String key=labelKeys.get(span).iterator().next();
            if(!span.delimiter())continue;
            for(var line:lines){
                Box lineBox=frameBox(line);
                if(Math.abs(SemanticTables.cy(lineBox)-SemanticTables.cy(span.box()))>4*Math.max(span.box().height(),lineBox.height()))continue;
                var runs=runs(line);
                for(var run:runs){
                    Box rb=frameBox(run);
                    if(Math.abs(SemanticTables.cx(rb)-SemanticTables.cx(span.box()))>64*Math.max(span.box().height(),rb.height()))continue;
                    if(run.stream().anyMatch(span.tokens()::contains))continue;
                    // For same-line label:value, a contiguous run may
                    // contain the label; select the precisely following
                    // observed words instead of dividing any OCR token.
                    var value=literal(cat,page,key,run.stream().map(e->e.ref().tokenIndex()).toList(),box(run),raw(run),domainMoney);
                    if(value!=null)add(candidates,key,span,value,pageWords,spans,page);
                }
            }
            for(var line:lines)if(line.containsAll(span.tokens())){
                int end=line.indexOf(span.tokens().get(span.tokens().size()-1))+1;
                if(end>0&&end<line.size()){
                    var rest=line.subList(end,line.size());
                    var run=runs(rest).get(0);
                    var value=literal(cat,page,key,run.stream().map(e->e.ref().tokenIndex()).toList(),box(run),raw(run),domainMoney);
                    if(value!=null)add(candidates,key,span,value,pageWords,spans,page);
                }
            }
        }
        var result=new ArrayList<Link>();
        for(var entry:candidates.entrySet()){
            String key=entry.getKey();var ranked=entry.getValue().stream().distinct().sorted(Comparator.comparingInt(Candidate::score).reversed()).toList();
            if(ranked.isEmpty())continue;
            Candidate best=ranked.get(0);boolean conflict=ranked.stream().skip(1).anyMatch(c->
                    (!c.value().evidenceRefs().equals(best.value().evidenceRefs())||!c.label().tokens().equals(best.label().tokens()))&&best.score()-c.score()<25);
            // Even a strongly ranked candidate may not override a second
            // explicitly observed value for the same semantic key.
            if(page.fields().stream().filter(f->key.equals(f.key())).map(OcrDocument.Field::value).distinct().count()>1)conflict=true;
            IntelligenceValue assertion=conflict?IntelligenceValue.unresolved(IntelligenceValue.Reason.AMBIGUOUS_ASSOCIATION,
                    best.value().observedText(),"semantic_competing_fields",ranked.stream().flatMap(c->c.value().evidenceRefs().stream()).distinct().toList()):best.value();
            var reasons=new ArrayList<>(best.reasons());if(conflict)reasons.add("Competing label/value candidates; no assertion");
            result.add(new Link(key,best.label().text(),best.label().tokens().stream().map(EvidenceCatalog.Entry::ref).toList(),
                    box(best.label().tokens()),assertion,best.score(),reasons));
        }
        return List.copyOf(result);
    }
    private static IntelligenceValue.Observed literal(EvidenceCatalog cat,OcrDocument.Page page,String key,List<Integer> ids,Box box,String value,Set<String> domainMoney){
        if(key.endsWith("_number")&&(!value.matches(".*[0-9].*")||!value.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}/._-]{1,63}")))return null;
        if((key.equals("date")||key.endsWith("_date"))&&!SemanticTables.dateLiteral(value))return null;
        var resolved=IntelligenceValue.resolveCorroborated(cat,page.number(),ids,box,value,"semantic_literal_field",domainMoney.contains(key)?Type.MONEY:type(key,value),false);
        if(!(resolved instanceof IntelligenceValue.Observed o)||o.source().stream().anyMatch(e->!reliable(e)))return null;
        if(SpatialSemanticAssociations.localOrientation(page,o.source().stream().map(e->e.ref().tokenIndex()).toList()))return null;
        // Incorrectly normalized or corrected values cannot reach this method.
        return o;
    }
    private static void add(Map<String,List<Candidate>> map,String key,Span s,IntelligenceValue.Observed value,List<EvidenceCatalog.Entry> words,List<Span> spans,OcrDocument.Page page){
        if(s.tokens().stream().anyMatch(e->value.evidenceRefs().contains(e.ref())))return;
        Box a=s.box(),b=frameBox(value.source());double h=Math.min(a.height(),b.height());if(h<=0)return;
        double yOverlap=Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y());
        double xOverlap=Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x());
        double dx=b.x()-a.x()-a.width(),dy=b.y()-a.y()-a.height();
        var reasons=new ArrayList<String>();int support=35;
        reasons.add("Exact semantic label with independent source tokens");
        if(s.delimiter()){support+=20;reasons.add("Explicit observed delimiter");}
        Box corridor;boolean horizontal=false;
        boolean completeBand=s.delimiter()&&words.stream().filter(e->{
            Box q=frame(e);return Math.min(q.y()+q.height(),Math.min(a.y()+a.height(),b.y()+b.height()))-
                    Math.max(q.y(),Math.max(a.y(),b.y()))>=.55*Math.min(h,q.height());
        }).allMatch(e->s.tokens().contains(e)||value.source().contains(e));
        if(dx>=0&&dx<=64*h&&yOverlap>=.55*h&&(dx<=12*h||s.delimiter()&&yOverlap>=.80*h&&(dx<=24*h||completeBand))){
            horizontal=true;support+=dx<=12*h?35:25;reasons.add(dx<=12*h?"Same-band value after label":"Distant same-band, explicit label and clear corridor");
            corridor=new Box(a.x()+a.width(),Math.max(a.y(),b.y()),Math.max(dx,.001),Math.max(yOverlap,.001));
        }else if(s.delimiter()&&dy>=0&&dy<=2.5*h&&xOverlap>=.65*Math.min(a.width(),b.width())&&Math.abs(a.x()-b.x())<1.5*h){
            support+=25;reasons.add("Aligned value immediately below label");
            corridor=new Box(Math.max(a.x(),b.x()),a.y()+a.height(),Math.max(xOverlap,.001),Math.max(dy,.001));
        }else if(s.delimiter()&&a.y()-b.y()-b.height()>=0&&a.y()-b.y()-b.height()<=1.8*h&&xOverlap>=.8*Math.min(a.width(),b.width())){
            support+=20;reasons.add("Aligned value immediately above label");
            corridor=new Box(Math.max(a.x(),b.x()),b.y()+b.height(),Math.max(xOverlap,.001),Math.max(a.y()-b.y()-b.height(),.001));
        }else return;
        if(!s.delimiter()&&(!horizontal||dx>2*h||value.normalized().orElseThrow().type()==Type.TEXT))return;
        if(value.normalized().orElseThrow().type()!=Type.TEXT){support+=10;reasons.add("Value satisfies exact semantic datatype");}
        if(support<80)return;
        // No other observed token, label, grid or region intervenes. Reject
        // a closer competing label even if its datatype happens to match.
        var refs=new HashSet<>(value.evidenceRefs());s.tokens().forEach(e->refs.add(e.ref()));
        if(words.stream().anyMatch(e->!refs.contains(e.ref())&&corridor.contains(SemanticTables.cx(frame(e)),SemanticTables.cy(frame(e)))))return;
        if(spans.stream().anyMatch(t->t!=s&&!Collections.disjoint(t.tokens(),value.source())))return;
        if(page.validations().stream().anyMatch(v->v.status()!=OcrDocument.ValidationStatus.PASSED&&!arithmeticDiagnostic(v.code())&&v.tokenIndices().stream().anyMatch(i->refs.stream().anyMatch(r->r.tokenIndex()==i))))return;
        map.computeIfAbsent(key,k->new ArrayList<>()).add(new Candidate(s,value,Math.min(100,support),reasons));
    }
    // An arithmetic mismatch is not evidence that an independently verified
    // literal or its spatial association is wrong. Keep it for reconciliation;
    // format, currency, OCR and other non-arithmetic conflicts still block.
    private static boolean arithmeticDiagnostic(String code){
        return Set.of("SUBTOTAL_PLUS_TAX","ADJUSTED_INVOICE_TOTAL","LINE_TOTAL","RECEIPT_ITEMS_VS_PAID",
                "ITEM_SUM_VS_SUBTOTAL","ITEM_SUM_VS_TOTAL","SPATIAL_ITEMS_VS_SUBTOTAL","SPATIAL_ITEMS_VS_TOTAL").contains(code);
    }
    private static List<List<EvidenceCatalog.Entry>> lines(List<EvidenceCatalog.Entry> words){
        var out=new ArrayList<List<EvidenceCatalog.Entry>>();
        for(var e:words.stream().sorted(Comparator.comparingDouble(w->SemanticTables.cy(frame(w)))).toList()){
            var line=out.isEmpty()?null:out.get(out.size()-1);
            if(line==null||Math.abs(SemanticTables.cy(frame(line.get(0)))-SemanticTables.cy(frame(e)))>.6*Math.min(frame(line.get(0)).height(),frame(e).height())){
                line=new ArrayList<>();out.add(line);
            }line.add(e);
        }
        out.forEach(l->l.sort(Comparator.comparingDouble(e->frame(e).x())));return out;
    }
    private static List<List<EvidenceCatalog.Entry>> runs(List<EvidenceCatalog.Entry> line){
        var out=new ArrayList<List<EvidenceCatalog.Entry>>();
        for(var e:line){
            var run=out.isEmpty()?null:out.get(out.size()-1);
            if(run==null||frame(e).x()-frameBox(run).x()-frameBox(run).width()>2.1*frame(e).height()){
                run=new ArrayList<>();out.add(run);
            }run.add(e);
        }
        return out;
    }
    private static String raw(List<EvidenceCatalog.Entry> entries){return entries.stream().map(EvidenceCatalog.Entry::rawText).collect(Collectors.joining(" "));}
    private static Box frame(EvidenceCatalog.Entry e){return e.analysisBox()==null?e.sourceBox():e.analysisBox();}
    private static Box frameBox(List<EvidenceCatalog.Entry> entries){return SemanticTables.union(entries.stream().map(SemanticFields::frame).toList());}
    private static Box box(List<EvidenceCatalog.Entry> entries){return SemanticTables.union(entries.stream().map(EvidenceCatalog.Entry::sourceBox).toList());}
}
