package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;
import static com.extractpdf4j.intelligence.BusinessDocumentResult.*;
import static com.extractpdf4j.intelligence.ValueNormalization.Type;

/** Domain roles are established by literal column headers, independently of
 * the document's file name, provider, order of columns or absolute positions. */
final class BusinessDomainTables {
    record Coverage(int page,int tableIndex,RecordKind kind,Set<String> headerRoles,boolean complete,List<String> recordIds){}
    record Result(List<BusinessDocumentResult.Record> records,List<Coverage> coverage,List<Claim> summaries){}
    private static final Map<String,String> CLAIM_HEADERS=Map.ofEntries(
        Map.entry("service","description"),Map.entry("treatment","description"),Map.entry("procedure","description"),
        Map.entry("item","description"),Map.entry("service date","service_date"),Map.entry("procedure code","service_code"),
        Map.entry("service code","service_code"),Map.entry("receipt number","receipt_number"),Map.entry("receipt reference","receipt_number"),
        Map.entry("invoice number","invoice_number"),Map.entry("claimed","claimed_amount"),Map.entry("claimed amount","claimed_amount"),
        Map.entry("billed amount","claimed_amount"),Map.entry("charge","claimed_amount"),Map.entry("charges","claimed_amount"),
        Map.entry("eligible","eligible_amount"),Map.entry("eligible amount","eligible_amount"),Map.entry("allowed amount","eligible_amount"),
        Map.entry("approved amount","eligible_amount"),Map.entry("benefit","benefit_amount"),Map.entry("benefit paid","benefit_amount"),
        Map.entry("insurer payment","benefit_amount"),Map.entry("patient share","patient_contribution"),
        Map.entry("patient contribution","patient_contribution"),Map.entry("deductible","deductible"),
        Map.entry("noncovered amount","noncovered_amount"),Map.entry("non covered amount","noncovered_amount"),
        Map.entry("copay","copay_amount"),Map.entry("coinsurance","coinsurance_amount"),
        Map.entry("other payer","other_payer_amount"),Map.entry("other insurer paid","other_payer_amount"),
        Map.entry("other payer amount","other_payer_amount"),Map.entry("adjustment","adjustment_amount"),
        Map.entry("adjustment amount","adjustment_amount"),Map.entry("benefit category","benefit_category"),
        Map.entry("coverage type","coverage_type"),Map.entry("member number","member_number"),
        Map.entry("policy number","policy_number"),Map.entry("reversal reference","reversal_reference"));
    private static final Set<String> SUMMARY=Set.of("total","subtotal","sub total","grand total","total claimed","total benefit","total eligible",
        "opening balance","closing balance","balance brought forward","balance carried forward","brought forward","carried forward","tax","gst","vat","discount","amount due","amount paid");
    private static final Set<String> NUMERIC=Set.of("claimed_amount","eligible_amount","benefit_amount","patient_contribution","deductible","noncovered_amount",
        "copay_amount","coinsurance_amount","other_payer_amount","adjustment_amount","amount","unit_price","debit","credit","balance","signed_amount","tax","discount");
    private static RecordKind kind(DocumentKind kind){return switch(kind){
        case CLAIM,BENEFIT_STATEMENT -> RecordKind.CLAIM_EXPENSE;
        case MEDICAL_BILL,INVOICE -> RecordKind.INVOICE_ITEM;
        case RECEIPT -> RecordKind.RECEIPT_ITEM;
        case BANK_STATEMENT -> RecordKind.BANK_TRANSACTION;
        default -> null;
    };}
    private static String role(String raw,RecordKind kind){
        String text=SemanticTables.norm(raw);
        if(kind==RecordKind.CLAIM_EXPENSE&&CLAIM_HEADERS.containsKey(text))return CLAIM_HEADERS.get(text);
        if(kind==RecordKind.BANK_TRANSACTION&&Set.of("signed amount","net movement","signed transaction amount").contains(text))return "signed_amount";
        var type=switch(kind){case CLAIM_EXPENSE->OcrDocument.Type.INSURANCE_CLAIM;case BANK_TRANSACTION->OcrDocument.Type.BANK_STATEMENT;
            case INVOICE_ITEM->OcrDocument.Type.INVOICE;case RECEIPT_ITEM->OcrDocument.Type.RECEIPT;};
        String r=SemanticTables.role(raw,type).orElse("");
        if(r.equals("item"))r="description";
        if(kind==RecordKind.CLAIM_EXPENSE&&r.equals("benefit"))r="benefit_amount";
        var allowed=switch(kind){
            case CLAIM_EXPENSE->Set.of("description","claimed_amount","benefit_amount","record_reference","service_date","date","service_code","receipt_number","invoice_number");
            case BANK_TRANSACTION->Set.of("description","date","debit","credit","balance","record_reference");
            default->Set.of("description","quantity","unit_price","amount","tax","discount","record_reference");
        };
        return allowed.contains(r)?r:null;
    }
    private static boolean requiredHeaders(Set<String> keys,RecordKind kind){
        return switch(kind){
            case CLAIM_EXPENSE -> keys.containsAll(Set.of("description","claimed_amount"));
            case INVOICE_ITEM,RECEIPT_ITEM -> keys.containsAll(Set.of("description","amount"));
            case BANK_TRANSACTION -> keys.containsAll(Set.of("date","description","balance"))&&
                (keys.contains("signed_amount")&&!keys.contains("debit")&&!keys.contains("credit")||
                 !keys.contains("signed_amount")&&(keys.contains("debit")||keys.contains("credit")));
        };
    }
    private static List<String> unresolved(Map<String,List<Claim>> roles,RecordKind kind){
        var missing=new LinkedHashSet<String>();
        var required=switch(kind){case CLAIM_EXPENSE->Set.of("description","claimed_amount");case BANK_TRANSACTION->Set.of("date","description","balance");
            default->Set.of("description","amount");};
        for(String r:required)if(!isObserved(roles,r))missing.add(r);
        roles.forEach((r,v)->{if(!isObserved(roles,r))missing.add(r);});
        if(kind==RecordKind.BANK_TRANSACTION){
            int count=0;for(String r:List.of("signed_amount","debit","credit"))if(isObserved(roles,r))count++;
            if(count!=1)missing.add("transaction_direction");
        }
        return List.copyOf(missing);
    }
    private static boolean isObserved(Map<String,List<Claim>> roles,String key){
        var claims=roles.getOrDefault(key,List.of());
        return !claims.isEmpty()&&claims.stream().allMatch(c->c.assertion() instanceof IntelligenceValue.Observed)&&
            claims.stream().map(BusinessDocumentResult::identity).distinct().count()==1;
    }
    private static boolean valid(String role,String raw){
        if(role.equals("date")||role.endsWith("_date"))return SemanticTables.dateLiteral(raw);
        if(role.endsWith("_number")||role.equals("record_reference"))return SemanticTables.referenceLiteral(raw);
        return !raw.isBlank();
    }
    private static Type type(String role,String raw){
        if(role.equals("date")||role.endsWith("_date"))return ValueNormalization.normalize(raw,Type.ISO_DATE).isPresent()?Type.ISO_DATE:Type.TEXT;
        if(role.equals("quantity"))return Type.DECIMAL;
        return NUMERIC.contains(role)?Type.MONEY:Type.TEXT;
    }
    static Result analyze(OcrDocument.Page page,EvidenceCatalog cat,Scope scope,List<Issue> issues){
        var out=new ArrayList<BusinessDocumentResult.Record>();var coverage=new ArrayList<Coverage>();var summaries=new ArrayList<Claim>();
        RecordKind k=kind(scope.kind());if(k==null)return new Result(out,coverage,summaries);
        var tables=page.evidence().layout().tables();
        for(int ti=0;ti<tables.size();ti++){
            var g=tables.get(ti);
            if(g.rows()<2||g.rows()>500||g.columns()>32||!SemanticTables.allowedWarnings(g)||!SemanticTables.aligned(page,cat,g))continue;
            var headers=new LinkedHashMap<Integer,String>();var proofs=new HashMap<Integer,List<EvidenceCatalog.Ref>>();
            boolean safe=true;
            for(var c:g.cells())if(c.row()==0){
                if(c.rowSpan()!=1||c.columnSpan()!=1||headers.containsKey(c.column())){safe=false;break;}
                String r=role(c.text(),k);
                if(r==null)continue; // preserve unknown cells in source projection
                var v=SemanticTables.observeCell(page,cat,g,c,true);
                if(!(v instanceof IntelligenceValue.Observed)||headers.containsValue(r)){safe=false;break;}
                headers.put(c.column(),r);proofs.put(c.column(),v.evidenceRefs());
            }
            if(!safe||!requiredHeaders(new HashSet<>(headers.values()),k))continue;
            var rows=new ArrayList<BusinessDocumentResult.Record>();var boundary=new ArrayList<Claim>();boolean complete=true;
            for(int ri=1;ri<g.rows();ri++){
                var roles=new LinkedHashMap<String,List<Claim>>();
                String id=cat.observationSetId()+"/business/"+page.number()+"/table/"+ti+"/row/"+ri;
                boolean summary=false,invalid=false;
                for(var c:g.cells())if(c.row()==ri&&!c.text().isBlank()){
                    String r=headers.get(c.column());if(r==null)continue;
                    if(c.rowSpan()!=1||c.columnSpan()!=1||roles.containsKey(r)){invalid=true;continue;}
                    if(r.equals("description")&&SUMMARY.contains(SemanticTables.norm(c.text()))){summary=true;break;}
                    var raw=SemanticTables.observeCell(page,cat,g,c,false);
                    IntelligenceValue v=raw;
                    if(raw instanceof IntelligenceValue.Observed&&valid(r,c.text()))
                        v=IntelligenceValue.resolveCorroborated(cat,page.number(),c.tokenIndices(),c.box(),c.text(),"business_verified_header_role",type(r,c.text()),false);
                    else if(raw instanceof IntelligenceValue.Observed)
                        v=IntelligenceValue.unresolved(IntelligenceValue.Reason.UNSUPPORTED_NORMALIZATION,c.text(),"business_verified_header_role",raw.evidenceRefs());
                    roles.put(r,List.of(new Claim(id+"/"+r,r,v,proofs.get(c.column()))));
                }
                if(summary){
                    var marker=boundarySummary(page,cat,g,headers,proofs,ri,k,id);
                    if(marker.isEmpty())complete=false;else boundary.addAll(marker);
                    continue;
                }
                if(roles.isEmpty()){complete=false;continue;}
                var missing=new ArrayList<>(unresolved(roles,k));
                for(String r:headers.values())if(!Set.of("debit","credit").contains(r)&&!roles.containsKey(r)&&!missing.contains(r))missing.add(r);
                if(invalid)missing.add("ambiguous_cell_ownership");
                if(!missing.isEmpty())complete=false;
                var refs=proof(roles.values().stream().flatMap(List::stream).toList());
                rows.add(new BusinessDocumentResult.Record(id,k,List.of(new Origin(page.number(),ti,ri)),roles,missing.isEmpty(),missing,refs));
            }
            long full=rows.stream().filter(BusinessDocumentResult.Record::complete).count();
            if(full<(g.kind()==OcrLayout.Kind.RULED_TABLE?1:2))continue;
            out.addAll(rows);summaries.addAll(boundary);
            coverage.add(new Coverage(page.number(),ti,k,Set.copyOf(headers.values()),complete,rows.stream().map(BusinessDocumentResult.Record::id).toList()));
            if(!complete)issues.add(new Issue(page.number(),"TABLE_COVERAGE_UNRESOLVED","At least one row could not be established as a complete financial record",proofs.values().stream().flatMap(List::stream).distinct().toList()));
        }
        return new Result(out,coverage,summaries);
    }
    /** Printed boundary rows are not transactions or expenses. Only exact,
     * unambiguous boundary markers at the table edges provide carry evidence. */
    private static List<Claim> boundarySummary(OcrDocument.Page p,EvidenceCatalog cat,OcrLayout.Grid g,Map<Integer,String> headers,
                                                 Map<Integer,List<EvidenceCatalog.Ref>> proofs,int row,RecordKind k,String id){
        if(k!=RecordKind.BANK_TRANSACTION&&k!=RecordKind.CLAIM_EXPENSE)return List.of();
        var label=g.cells().stream().filter(c->c.row()==row&&"description".equals(headers.get(c.column()))&&!c.text().isBlank()).toList();
        if(label.size()!=1)return List.of();
        var l=label.get(0);String text=SemanticTables.norm(l.text());String prefix;
        if(Set.of("balance carried forward","carried forward").contains(text)&&row==g.rows()-1)prefix="carried_forward_";
        else if(Set.of("balance brought forward","brought forward").contains(text)&&row==1)prefix="brought_forward_";
        else return List.of();
        var literal=SemanticTables.observeCell(p,cat,g,l,false);
        if(!(literal instanceof IntelligenceValue.Observed))return List.of();
        var result=new ArrayList<Claim>();
        for(var c:g.cells())if(c.row()==row&&c!=l&&!c.text().isBlank()){
            String r=headers.get(c.column());
            if(k==RecordKind.BANK_TRANSACTION?! "balance".equals(r):r==null||!Set.of("claimed_amount","eligible_amount","benefit_amount").contains(r))return List.of();
            var raw=SemanticTables.observeCell(p,cat,g,c,false);
            if(!(raw instanceof IntelligenceValue.Observed))return List.of();
            var v=IntelligenceValue.resolveCorroborated(cat,p.number(),c.tokenIndices(),c.box(),c.text(),"business_carry_boundary",Type.MONEY,false);
            if(!(v instanceof IntelligenceValue.Observed))return List.of();
            var refs=new LinkedHashSet<>(literal.evidenceRefs());refs.addAll(proofs.get(c.column()));
            String key=prefix+r;result.add(new Claim(id+"/"+key,key,v,List.copyOf(refs)));
        }
        return List.copyOf(result);
    }
    /**
     * Reuse Phase 4's independently verified reconstructed or inherited
     * headers only when the business role agrees with their actual text.
     * Never promote a legacy record without a verified header edge.
     * Fallback rows are not used for table-total coverage.
     */
    static void inheritVerifiedRows(SemanticDocumentResult source,List<Scope> scopes,List<BusinessDocumentResult.Record> records){
        var projection=source.projection();var graph=projection.graph();var catalog=projection.evidence();
        var scopeByPage=new HashMap<Integer,Scope>();scopes.forEach(s->scopeByPage.put(s.page(),s));
        var cellsByRow=new HashMap<Origin,List<DocumentIntelligenceResult.CellClaim>>();
        for(var cell:projection.cells())cellsByRow.computeIfAbsent(new Origin(cell.page(),cell.tableIndex(),cell.row()),x->new ArrayList<>()).add(cell);
        var headersByCell=new HashMap<String,List<DocumentGraph.Node>>();
        for(var e:graph.edges())if(e.relation()==DocumentGraph.Relation.HEADER_FOR){
            var n=graph.nodes().get(e.from());if(n!=null&&n.kind()==DocumentGraph.Kind.CELL)headersByCell.computeIfAbsent(e.to(),x->new ArrayList<>()).add(n);
        }
        var occupied=new HashSet<Origin>();records.forEach(r->occupied.addAll(r.origins()));
        for(var row:projection.records()){
            var origin=new Origin(row.page(),row.tableIndex(),row.rowIndex());if(occupied.contains(origin))continue;
            var scope=scopeByPage.get(row.page());if(scope==null)continue;var k=kind(scope.kind());if(k==null)continue;
            var expected=switch(row.kind()){
                case CLAIM_LINE->RecordKind.CLAIM_EXPENSE;case BANK_TRANSACTION->RecordKind.BANK_TRANSACTION;
                case INVOICE_LINE->RecordKind.INVOICE_ITEM;case RECEIPT_LINE->RecordKind.RECEIPT_ITEM;default->null;
            };
            if(expected!=k)continue;
            // Legacy fallback must not reintroduce a verified summary as a record.
            if(row.values().entrySet().stream().anyMatch(e->Set.of("description","item").contains(e.getKey())
                &&e.getValue() instanceof IntelligenceValue.Observed o&&SUMMARY.contains(SemanticTables.norm(o.observedText()))))continue;
            var roles=new LinkedHashMap<String,List<Claim>>();
            String id=catalog.observationSetId()+"/business/"+row.page()+"/table/"+row.tableIndex()+"/row/"+row.rowIndex();
            for(var e:row.values().entrySet())if(e.getValue() instanceof IntelligenceValue.Observed v){
                String r=switch(e.getKey()){case "item"->"description";case "benefit"->"benefit_amount";default->e.getKey();};
                var candidateCells=cellsByRow.getOrDefault(origin,List.of()).stream().filter(c->c.value() instanceof IntelligenceValue.Observed&&
                    c.value().evidenceRefs().equals(v.evidenceRefs())).toList();
                if(candidateCells.size()!=1)continue;
                var headers=headersByCell.getOrDefault(candidateCells.get(0).id(),List.of());
                if(headers.size()!=1)continue;var h=headers.get(0);
                var headerText=new ArrayList<String>();boolean valid=true;
                for(var ref:h.evidenceRefs()){
                    var entry=catalog.get(ref).orElse(null);if(entry==null||!SemanticTables.reliable(entry)){valid=false;break;}headerText.add(entry.rawText());
                }
                if(!valid||!r.equals(role(String.join(" ",headerText),k)))continue;
                // Phase 4 and domain monetary types must agree; a source
                // text observation cannot silently become an amount.
                if(NUMERIC.contains(r)&&v.normalized().orElseThrow().type()!=Type.MONEY)continue;
                roles.put(r,List.of(new Claim(id+"/"+r,r,v,h.evidenceRefs())));
            }
            if(roles.isEmpty())continue;var missing=unresolved(roles,k);
            records.add(new BusinessDocumentResult.Record(id,k,List.of(origin),roles,missing.isEmpty(),missing,proof(roles.values().stream().flatMap(List::stream).toList())));
            occupied.add(origin);
        }
    }
    static void assembleLogical(SemanticDocumentResult source,List<Scope> scopes,List<BusinessDocumentResult.Record> records,List<Issue> issues){
        var old=new HashMap<String,Origin>();
        for(var r:source.projection().records())old.put(r.id(),new Origin(r.page(),r.tableIndex(),r.rowIndex()));
        for(var logical:source.logicalRecords()){
            if(!logical.complete()||logical.fragmentIds().size()<2)continue;
            var origins=logical.fragmentIds().stream().map(old::get).toList();
            if(origins.contains(null))continue;
            var parts=records.stream().filter(r->r.origins().size()==1&&origins.contains(r.origins().get(0))).toList();
            if(parts.size()!=origins.size()||parts.stream().map(BusinessDocumentResult.Record::kind).distinct().count()!=1)continue;
            var roles=new LinkedHashMap<String,List<Claim>>();
            for(var part:parts)part.roles().forEach((r,v)->roles.computeIfAbsent(r,x->new ArrayList<>()).addAll(v));
            var k=parts.get(0).kind();var missing=unresolved(roles,k);
            if(!missing.isEmpty()||parts.stream().flatMap(r->r.unresolvedRoles().stream()).anyMatch(r->!r.equals("transaction_direction")&&!isObserved(roles,r)))continue;
            var refs=new LinkedHashSet<>(logical.evidenceRefs());
            parts.forEach(r->refs.addAll(r.evidenceRefs()));
            records.removeAll(parts);
            records.add(new BusinessDocumentResult.Record(parts.get(0).id()+"/logical",k,origins,roles,true,List.of(),List.copyOf(refs)));
        }
    }
}
