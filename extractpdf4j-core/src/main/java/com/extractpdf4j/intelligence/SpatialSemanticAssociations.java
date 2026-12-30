package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.math.BigDecimal;
import java.util.*;
import static com.extractpdf4j.intelligence.ValueNormalization.Type;

/** Evidence-gated associations in advanced layout mode. A header is a
 * separate observation, never copied into a continuation cell. No attempt
 * is made to determine document identity from column count or amounts alone. */
final class SpatialSemanticAssociations {
    private static final Set<String> IDENTITY=Set.of("invoice_number","receipt_number","claim_number","policy_number",
            "account_number","patient_identifier","patient_name","passport_number","billing_period","specimen_identifier");
    private static final Set<String> IDENTIFYING=Set.of("invoice_number","receipt_number","claim_number","account_number","specimen_identifier");
    private static final Set<String> NUMERIC=Set.of("quantity","unit_price","amount","claimed_amount","paid","benefit","debit","credit","balance");
    private static final Set<String> SUMMARY=Set.of("total","subtotal","sub total","grand total","tax","gst","vat","balance due","amount paid",
            "amount due","opening balance","closing balance","carried forward","brought forward","discount");
    record FieldKey(int page,int index){}
    record TableKey(int page,int index){}
    record CellKey(TableKey table,int row,int col){}
    record LabelLink(List<Integer> labelIds,List<Integer> valueIds,Box labelBox,boolean verified){
        LabelLink{labelIds=List.copyOf(labelIds);valueIds=List.copyOf(valueIds);}
    }
    record Header(CellKey source,String role){}
    record Model(TableKey table,int start,OcrSemanticRecords.Kind kind,Map<Integer,Header> headers,boolean inherited,boolean verified){
        Model{headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));}
    }
    record Continuation(TableKey from,TableKey to,boolean verified,boolean repeatedHeader,String reason){}
    record Link(Header header,CellKey target,boolean verified){}
    record Analysis(Map<FieldKey,LabelLink> labels,Map<TableKey,Model> models,List<Continuation> continuations,List<Link> links){
        Analysis{labels=Map.copyOf(labels);models=Map.copyOf(models);continuations=List.copyOf(continuations);links=List.copyOf(links);}
    }
    private SpatialSemanticAssociations(){}
    static boolean advanced(OcrDocument.Page page){return page.preparation().contains("Advanced spatial/layout reconstruction enabled");}
    static boolean provisional(OcrDocument.Page page){return page.preparation().stream().anyMatch(s->s.startsWith("Advanced page evidence unresolved:"));}
    static boolean localOrientation(OcrDocument.Page page,List<Integer> refs){
        var set=new HashSet<>(refs);
        return page.evidence().layout().blocks().stream().anyMatch(b->b.role().startsWith("LOCAL_ORIENTATION_CW_")&&b.tokenIndices().stream().anyMatch(set::contains));
    }
    static Analysis analyze(OcrDocument doc,EvidenceCatalog catalog){
        var labels=new LinkedHashMap<FieldKey,LabelLink>();var models=new LinkedHashMap<TableKey,Model>();
        var continuations=new ArrayList<Continuation>();var links=new ArrayList<Link>();
        OcrDocument.Page prior=null;TableKey previous=null,anchor=null;
        var pageMap=new HashMap<Integer,OcrDocument.Page>();
        for(var page:doc.pages()){
            pageMap.put(page.number(),page);
            if(!advanced(page)){prior=null;previous=null;anchor=null;continue;}
            if(page.evidence().fields().size()>4000||page.evidence().layout().tables().size()>32){prior=null;previous=null;anchor=null;continue;}
            for(int i=0;i<page.fields().size()&&i<512;i++){
                var label=label(page,i,catalog);
                if(label!=null)labels.put(new FieldKey(page.number(),i),label);
            }
            var tables=page.evidence().layout().tables();
            for(int i=0;i<tables.size();i++){
                var key=new TableKey(page.number(),i);var model=header(page,key,tables.get(i),catalog);
                if(model!=null)models.put(key,model);
                if(i==0&&prior!=null&&previous!=null&&page.number()==previous.page()+1&&anchor!=null&&
                        !provisional(prior)&&!provisional(page)&&!conflicting(prior,page)&&!conflicting(pageMap.get(anchor.page()),page)){
                    var preceding=models.get(previous);var first=models.get(anchor);
                    var earlier=prior.evidence().layout().tables().get(previous.index());
                    if(preceding!=null&&first!=null&&allowedType(prior,page)&&aligned(earlier,tables.get(i))&&upright(prior)&&upright(page)){
                        boolean repeated=model!=null&&sameHeaders(first,model,pageMap);
                        boolean headerless=model==null&&compatibleData(first,tables.get(i),page);
                        if(repeated||headerless){
                            boolean identity=sharedIdentity(pageMap.get(anchor.page()),page,labels,catalog);
                            // A repeated schema is a topology candidate, not
                            // sufficient document identity. Headerless
                            // inheritance needs observed identity AND an
                            // explicit continuation cue (not merely matching
                            // column count or identical account numbers).
                            boolean verified=identity&&first.verified()&&
                                    (repeated&&model.verified()||headerless&&continuationCue(page)&&clean(tables.get(i)));
                            continuations.add(new Continuation(previous,key,verified,repeated,verified?
                                    "Observed matching document identifier and compatible header/continuation evidence":
                                    "Matching column geometry and content; document identity or continuation evidence unresolved"));
                            if(headerless){
                                model=new Model(key,0,first.kind(),first.headers(),true,verified);
                                models.put(key,model);
                            }
                        }else anchor=null;
                    }else anchor=null;
                }else if(i==0)anchor=null;
                if(model!=null&&!model.inherited()&&(anchor==null||i>0))anchor=key;
                if(model==null)anchor=null;
                if(model!=null){
                    GridLinks.add(links,model,tables.get(i));
                }
            }
            if(tables.isEmpty()){prior=null;previous=null;anchor=null;}
            else{prior=page;previous=new TableKey(page.number(),tables.size()-1);}
        }
        return new Analysis(labels,models,continuations,links);
    }
    private static final class GridLinks {
        static void add(List<Link> links,Model m,OcrLayout.Grid grid){
            for(var c:grid.cells())if(links.size()<20_000&&c.row()>=m.start()&&c.rowSpan()==1&&c.columnSpan()==1&&
                    !c.text().isBlank()&&m.headers().containsKey(c.column())&&!SUMMARY.contains(norm(c.text())))
                links.add(new Link(m.headers().get(c.column()),new CellKey(m.table(),c.row(),c.column()),m.verified()));
        }
    }
    private static LabelLink label(OcrDocument.Page p,int index,EvidenceCatalog catalog){
        var f=p.fields().get(index);
        if(provisional(p)||localOrientation(p,f.tokenIndices())||f.association()==null||!Set.of("inline","spatial").contains(f.association())||
                f.label()==null||f.label().isBlank()||f.value()==null||f.value().isBlank()||!OcrDocumentAnalyzer.exactDefaultAlias(f.label(),f.key())||
                p.fields().stream().filter(x->x.key().equals(f.key())).count()!=1||
                f.tokenIndices().size()<2||f.tokenIndices().size()>24)return null;
        var ids=f.tokenIndices();if(new HashSet<>(ids).size()!=ids.size())return null;
        var entries=new ArrayList<EvidenceCatalog.Entry>();
        for(int i:ids){var e=catalog.get(p.number(),i);if(e.isEmpty())return null;entries.add(e.get());}
        String wanted=ValueNormalization.text(f.label())+":";
        int split=-1;
        for(int k=1;k<ids.size();k++){
            String a=ValueNormalization.text(String.join(" ",entries.subList(0,k).stream().map(EvidenceCatalog.Entry::rawText).toList())).replaceFirst("\\s+:$",":");
            String b=ValueNormalization.text(String.join(" ",entries.subList(k,entries.size()).stream().map(EvidenceCatalog.Entry::rawText).toList()));
            if(a.equalsIgnoreCase(wanted)&&b.equals(ValueNormalization.text(f.value()))){if(split>=0)return null;split=k;}
        }
        if(split<0)return null;
        var le=entries.subList(0,split);var ve=entries.subList(split,entries.size());
        if(entries.stream().anyMatch(e->e.granularity()!=OcrEngine.Granularity.WORD||e.confidenceScope()!=OcrEngine.ConfidenceScope.WORD||e.confidence()<80))return null;
        var l=union(le.stream().map(SpatialSemanticAssociations::box).toList());var v=union(ve.stream().map(SpatialSemanticAssociations::box).toList());
        double h=Math.min(l.height(),v.height());
        if(h<=0||Math.min(l.y()+l.height(),v.y()+v.height())-Math.max(l.y(),v.y())<.6*h)return null;
        // Horizontal labels only: direction and same-band geometry, no
        // arbitrary below-label promotion. Do not cross another token or a
        // column gutter that could belong to a separate form.
        boolean rtl=f.label().codePoints().anyMatch(c->Character.getDirectionality(c)==Character.DIRECTIONALITY_RIGHT_TO_LEFT||
                Character.getDirectionality(c)==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC);
        double gap=rtl?l.x()-v.x()-v.width():v.x()-l.x()-l.width();
        if(gap<0||gap>12*h)return null;
        double x0=rtl?v.x()+v.width():l.x()+l.width(),x1=rtl?l.x():v.x();
        var owned=new HashSet<>(ids);
        for(int j=0;j<p.evidence().fields().size();j++)if(!owned.contains(j)){
            var e=catalog.get(p.number(),j);if(e.isEmpty())return null;
            Box b=box(e.get());double x=b.x()+b.width()/2,y=b.y()+b.height()/2;
            if(x>x0&&x<x1&&y>=Math.max(l.y(),v.y())&&y<=Math.min(l.y()+l.height(),v.y()+v.height()))return null;
        }
        var labelIds=List.copyOf(ids.subList(0,split));var valueIds=List.copyOf(ids.subList(split,ids.size()));
        Box source=union(le.stream().map(EvidenceCatalog.Entry::sourceBox).toList());
        String raw=String.join(" ",le.stream().map(EvidenceCatalog.Entry::rawText).toList());
        // A number-labelled identifier containing no digit is not safely disambiguated
        // from an OCR letter/digit confusion. Preserve its candidate, not a claim.
        boolean plausibleIdentifier=!f.key().endsWith("_number")||f.value().codePoints().anyMatch(Character::isDigit);
        boolean verified=plausibleIdentifier&&IntelligenceValue.resolve(catalog,p.number(),labelIds,source,raw,"explicit_label",Type.TEXT,false) instanceof IntelligenceValue.Observed&&
                IntelligenceValue.resolve(catalog,p.number(),valueIds,f.sourceBox(),f.value(),"spatial_explicit_value",Type.TEXT,false) instanceof IntelligenceValue.Observed&&
                p.validations().stream().noneMatch(z->z.status()!=OcrDocument.ValidationStatus.PASSED&&z.tokenIndices().stream().anyMatch(owned::contains));
        return new LabelLink(labelIds,valueIds,source,verified);
    }
    private static Model header(OcrDocument.Page page,TableKey key,OcrLayout.Grid grid,EvidenceCatalog catalog){
        if(grid.rows()<2||grid.columns()<2||grid.columns()>24||provisional(page))return null;
        OcrDocument.Type type=contextType(page);
        Model best=null;
        for(int depth=1;depth<=Math.min(3,grid.rows()-1);depth++){
            final int d=depth;
            var top=grid.cells().stream().filter(c->c.row()<d).toList();
            if(top.stream().anyMatch(c->!c.text().isBlank()&&(!c.text().codePoints().anyMatch(Character::isLetter)||
                    c.text().matches(".*[0-9].*"))))break;
            if(depth>1&&top.stream().noneMatch(c->c.row()<d-1&&(c.rowSpan()>1||c.columnSpan()>1)))break;
            if(top.stream().anyMatch(c->c.row()+c.rowSpan()>d))continue;
            var headers=new LinkedHashMap<Integer,Header>();var names=new HashSet<String>();boolean valid=true,verified=clean(grid);
            for(var group:top)if(!group.text().isBlank()&&
                    !(IntelligenceValue.resolve(catalog,page.number(),group.tokenIndices(),group.box(),group.text(),"observed_header_group",Type.TEXT,false) instanceof IntelligenceValue.Observed))verified=false;
            for(int col=0;col<grid.columns();col++){
                final int c=col;
                var leaves=top.stream().filter(z->z.column()==c&&z.columnSpan()==1&&z.row()+z.rowSpan()==d).toList();
                if(leaves.size()!=1)continue;
                var leaf=leaves.get(0);var role=OcrSemanticRecords.headerRole(leaf.text(),type);
                if(role.isEmpty())continue;
                // A conflicting one-column header in an earlier row is not
                // a hierarchical group. Only genuine spans can scope leaves.
                if(top.stream().anyMatch(z->z!=leaf&&z.column()==c&&z.columnSpan()==1&&z.row()<leaf.row()&&
                        OcrSemanticRecords.headerRole(z.text(),type).filter(s->!s.equals(role.get())).isPresent())){valid=false;break;}
                if(!names.add(role.get())){valid=false;break;}
                if(!(IntelligenceValue.resolve(catalog,page.number(),leaf.tokenIndices(),leaf.box(),leaf.text(),"observed_header",Type.TEXT,false) instanceof IntelligenceValue.Observed)
                        ||leaf.tokenIndices().stream().anyMatch(i->catalog.get(page.number(),i).map(e->e.confidence()<80).orElse(true)))verified=false;
                headers.put(c,new Header(new CellKey(key,leaf.row(),leaf.column()),role.get()));
            }
            if(!valid)continue;
            var kind=kind(names,type);
            if(kind==null||!dataRows(grid,depth,headers,kind))continue;
            Model model=new Model(key,depth,kind,headers,false,verified);
            if(best!=null&&!best.headers().equals(model.headers()))return null; // competing header bands
            best=model;
        }
        return best;
    }
    private static OcrDocument.Type contextType(OcrDocument.Page page){
        var type=page.classification().type();
        if(type!=OcrDocument.Type.UNKNOWN&&type!=OcrDocument.Type.FORM&&type!=OcrDocument.Type.MIXED)return type;
        // Exact isolated heading only, not keywords in vendor names or prose.
        var headings=page.evidence().layout().blocks().stream().filter(b->b.kind()==OcrLayout.Kind.TEXT)
                .flatMap(b->b.text().lines()).map(SpatialSemanticAssociations::norm).filter(s->s.equals("receipt")||s.equals("invoice")||s.equals("tax invoice")).distinct().toList();
        if(headings.size()!=1)return type;
        return headings.get(0).equals("receipt")?OcrDocument.Type.RECEIPT:OcrDocument.Type.INVOICE;
    }
    private static OcrSemanticRecords.Kind kind(Set<String> roles,OcrDocument.Type type){
        boolean descriptor=roles.contains("description")||roles.contains("item");
        if(roles.containsAll(Set.of("test","result"))&&(roles.contains("unit")||roles.contains("reference_range")))return OcrSemanticRecords.Kind.LAB_RESULT;
        if(roles.contains("medication")&&(roles.contains("dose")||roles.contains("frequency")||roles.contains("strength")))return OcrSemanticRecords.Kind.MEDICATION;
        if(type==OcrDocument.Type.BANK_STATEMENT&&roles.contains("date")&&(roles.contains("debit")||roles.contains("credit"))&&(roles.contains("balance")||roles.contains("description")))return OcrSemanticRecords.Kind.BANK_TRANSACTION;
        if(roles.contains("claimed_amount")&&descriptor)return OcrSemanticRecords.Kind.CLAIM_LINE;
        if(roles.contains("amount")&&descriptor&&Set.of(OcrDocument.Type.RECEIPT,OcrDocument.Type.MEDICAL_RECEIPT).contains(type))return OcrSemanticRecords.Kind.RECEIPT_LINE;
        if(roles.contains("amount")&&descriptor&&(roles.contains("unit_price")||type==OcrDocument.Type.INVOICE&&roles.contains("quantity")))return OcrSemanticRecords.Kind.INVOICE_LINE;
        return null;
    }
    private static boolean dataRows(OcrLayout.Grid grid,int start,Map<Integer,Header> headers,OcrSemanticRecords.Kind kind){
        int meaningful=0;
        for(int row=start;row<grid.rows();row++){
            var values=row(grid,row,headers);
            if(meaningful(values,kind)&&shape(values,kind))meaningful++;
        }
        return meaningful>=1;
    }
    private static boolean compatibleData(Model anchor,OcrLayout.Grid grid,OcrDocument.Page p){
        if(grid.rows()<2||grid.columns()!=anchor.headers().keySet().stream().mapToInt(i->i+1).max().orElse(0))return false;
        // Require *every* nonempty leading data row to be compatible, not
        // merely one coincidental numeric line. No automatic skipping of
        // headers, totals, blank or merged first positions.
        for(int r=0;r<Math.min(2,grid.rows());r++){
            var values=row(grid,r,anchor.headers());
            if(!meaningful(values,anchor.kind())||!shape(values,anchor.kind()))return false;
        }
        return true;
    }
    static Map<String,OcrLayout.Cell> row(OcrLayout.Grid grid,int row,Map<Integer,Header> headers){
        var values=new LinkedHashMap<String,OcrLayout.Cell>();
        for(var c:grid.cells())if(c.row()==row&&c.rowSpan()==1&&c.columnSpan()==1&&headers.containsKey(c.column())&&!c.text().isBlank())
            values.put(headers.get(c.column()).role(),c);
        return values;
    }
    static boolean meaningful(Map<String,OcrLayout.Cell> values,OcrSemanticRecords.Kind kind){
        String description=values.containsKey("description")?values.get("description").text():values.containsKey("item")?values.get("item").text():"";
        if(SUMMARY.contains(norm(description)))return false;
        boolean desc=!description.isBlank();
        return switch(kind){
            case INVOICE_LINE,RECEIPT_LINE->desc&&values.containsKey("amount");
            case CLAIM_LINE->desc&&values.containsKey("claimed_amount");
            case LAB_RESULT->values.containsKey("test")&&values.containsKey("result");
            case MEDICATION->values.containsKey("medication")&&(values.containsKey("dose")||values.containsKey("frequency")||values.containsKey("strength"));
            case BANK_TRANSACTION->values.containsKey("date")&&(values.containsKey("debit")||values.containsKey("credit"));
        };
    }
    static boolean shape(Map<String,OcrLayout.Cell> values,OcrSemanticRecords.Kind kind){
        for(var e:values.entrySet()){
            if(NUMERIC.contains(e.getKey())&&ValueNormalization.normalize(e.getValue().text(),
                    e.getKey().equals("quantity")?Type.DECIMAL:Type.MONEY).isEmpty())return false;
            if(e.getKey().equals("date")&& !e.getValue().text().matches("[0-9]{1,4}[-/.][0-9]{1,2}[-/.][0-9]{1,4}"))return false;
        }
        return true;
    }
    static boolean reconciliationMismatch(Map<String,OcrLayout.Cell> row){
        if(!row.keySet().containsAll(Set.of("quantity","unit_price","amount")))return false;
        var q=ValueNormalization.normalize(row.get("quantity").text(),Type.DECIMAL);
        var p=ValueNormalization.normalize(row.get("unit_price").text(),Type.MONEY);var a=ValueNormalization.normalize(row.get("amount").text(),Type.MONEY);
        return q.isPresent()&&p.isPresent()&&a.isPresent()&&Objects.equals(p.get().currency(),a.get().currency())&&
                q.get().decimal().orElseThrow().multiply(p.get().decimal().orElseThrow()).compareTo(a.get().decimal().orElseThrow())!=0;
    }
    private static boolean sameHeaders(Model a,Model b,Map<Integer,OcrDocument.Page> pages){
        if(a.kind()!=b.kind()||!a.headers().keySet().equals(b.headers().keySet()))return false;
        for(int c:a.headers().keySet()){
            Header x=a.headers().get(c),y=b.headers().get(c);
            if(!x.role().equals(y.role())||!norm(cell(x.source(),pages).text()).equals(norm(cell(y.source(),pages).text())))return false;
        }
        return true;
    }
    private static OcrLayout.Cell cell(CellKey k,Map<Integer,OcrDocument.Page> pages){
        return pages.get(k.table().page()).evidence().layout().tables().get(k.table().index()).cells().stream()
                .filter(c->c.row()==k.row()&&c.column()==k.col()).findFirst().orElseThrow();
    }
    private static boolean clean(OcrLayout.Grid g){return g.warnings().isEmpty()&&g.issues().isEmpty();}
    private static boolean upright(OcrDocument.Page p){return p.preparation().stream().noneMatch(n->n.startsWith("Spatial orientation:")||n.toLowerCase(Locale.ROOT).contains("rotation")||n.toLowerCase(Locale.ROOT).contains("orientation retry"));}
    private static boolean aligned(OcrLayout.Grid a,OcrLayout.Grid b){
        if(a.columns()!=b.columns()||a.columns()<2||a.box().width()<=0||b.box().width()<=0||Math.abs(a.box().width()-b.box().width())>.15*Math.max(a.box().width(),b.box().width()))return false;
        if(Math.abs(a.box().x()-b.box().x())>.10*Math.max(a.box().width(),b.box().width()))return false;
        for(int col=0;col<a.columns();col++){
            final int c=col;
            var x=a.cells().stream().filter(z->z.column()==c&&z.columnSpan()==1&&z.rowSpan()==1).mapToDouble(z->(z.box().x()+z.box().width()/2-a.box().x())/a.box().width()).sorted().toArray();
            var y=b.cells().stream().filter(z->z.column()==c&&z.columnSpan()==1&&z.rowSpan()==1).mapToDouble(z->(z.box().x()+z.box().width()/2-b.box().x())/b.box().width()).sorted().toArray();
            if(x.length<1||y.length<1||Math.abs(x[x.length/2]-y[y.length/2])>.075)return false;
        }
        return true;
    }
    private static boolean allowedType(OcrDocument.Page a,OcrDocument.Page b){
        var x=contextType(a);var y=contextType(b);
        return x==y||y==OcrDocument.Type.UNKNOWN||y==OcrDocument.Type.FORM;
    }
    private static boolean conflicting(OcrDocument.Page a,OcrDocument.Page b){
        if(a==null)return true;
        for(String key:IDENTITY){
            var x=a.fields().stream().filter(f->key.equals(f.key())).map(OcrDocument.Field::value).distinct().toList();
            var y=b.fields().stream().filter(f->key.equals(f.key())).map(OcrDocument.Field::value).distinct().toList();
            if(x.size()>1||y.size()>1||!x.isEmpty()&&!y.isEmpty()&&!x.get(0).equals(y.get(0)))return true;
        }
        return false;
    }
    private static boolean sharedIdentity(OcrDocument.Page a,OcrDocument.Page b,Map<FieldKey,LabelLink> labels,EvidenceCatalog catalog){
        if(a==null||conflicting(a,b))return false;
        for(int i=0;i<a.fields().size();i++){
            var f=a.fields().get(i);var fa=labels.get(new FieldKey(a.number(),i));
            if(!IDENTIFYING.contains(f.key())||fa==null||!fa.verified()||f.value().length()<3)continue;
            for(int j=0;j<b.fields().size();j++){
                var g=b.fields().get(j);var fb=labels.get(new FieldKey(b.number(),j));
                if(fb!=null&&fb.verified()&&f.key().equals(g.key())&&f.value().equals(g.value()))return true;
            }
        }
        return false;
    }
    private static boolean continuationCue(OcrDocument.Page p){
        return p.evidence().layout().blocks().stream().filter(b->b.kind()==OcrLayout.Kind.TEXT)
                .flatMap(b->b.text().lines()).map(SpatialSemanticAssociations::norm)
                .anyMatch(x->x.equals("continued")||x.equals("continued from previous page")||x.equals("table continued")||x.equals("continuation"));
    }
    private static Box box(EvidenceCatalog.Entry e){return e.analysisBox()==null?e.sourceBox():e.analysisBox();}
    private static Box union(List<Box> boxes){
        double x=Double.POSITIVE_INFINITY,y=x,r=Double.NEGATIVE_INFINITY,b=r;
        for(Box z:boxes){x=Math.min(x,z.x());y=Math.min(y,z.y());r=Math.max(r,z.x()+z.width());b=Math.max(b,z.y()+z.height());}
        return new Box(x,y,r-x,b-y);
    }
    private static String norm(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").strip();}
}
