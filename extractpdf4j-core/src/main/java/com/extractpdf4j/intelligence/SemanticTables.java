package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import static com.extractpdf4j.intelligence.ValueNormalization.Type;

/**
 * Independent semantic verification of grid hypotheses. Header meaning,
 * source ownership, row/column geometry and data shape are separate gates.
 * A global layout warning is never simply ignored: ambiguous internal
 * borders, conflicting tokens and provisional pages cannot get promoted.
 */
final class SemanticTables {
    private SemanticTables(){}
    record Header(int page,int table,String role,OcrLayout.Cell source){}
    record Model(int index,OcrLayout.Grid grid,OcrSemanticRecords.Kind kind,
                 Map<Integer,Header> headers,int firstDataRow,boolean reconstructed){
        Model{headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));}
    }
    static final Set<String> NUMERIC=Set.of("quantity","unit_price","amount","debit","credit","balance","claimed_amount","benefit","paid","tax","discount");
    private static final Set<String> SUMMARY=Set.of("total","subtotal","sub total","grand total","tax","gst","vat","balance due","amount paid","amount due","opening balance","closing balance","carried forward","brought forward","discount","total paid","total due");
    private static final Map<String,String> SYNONYMS=Map.ofEntries(
            Map.entry("transaction details","description"),Map.entry("particulars","description"),Map.entry("narrative","description"),
            Map.entry("withdrawals","debit"),Map.entry("withdrawal","debit"),Map.entry("money out","debit"),
            Map.entry("deposits","credit"),Map.entry("deposit","credit"),Map.entry("money in","credit"),
            Map.entry("running balance","balance"),Map.entry("book balance","balance"),
            Map.entry("posting date","date"),Map.entry("transaction day","date"),
            Map.entry("item description","description"),Map.entry("service description","description"),
            Map.entry("price per unit","unit_price"),Map.entry("extended amount","amount"),Map.entry("line amount","amount"),
            Map.entry("amount claimed","claimed_amount"),Map.entry("reimbursement","benefit"),Map.entry("amount reimbursed","benefit"),
            Map.entry("measurement","result"),Map.entry("reference limits","reference_range"),Map.entry("measurement unit","unit"),Map.entry("record reference","record_reference"),
            Map.entry("line reference","record_reference"),Map.entry("line id","record_reference"),Map.entry("transaction reference","record_reference"));
    static String norm(String text){return ValueNormalization.text(text).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").strip();}
    static Optional<String> role(String text,OcrDocument.Type type){
        String synonym=SYNONYMS.get(norm(text));if("record_reference".equals(synonym))return Optional.of(synonym);
        var exact=OcrSemanticRecords.headerRole(text,type);return exact.isPresent()?exact:Optional.ofNullable(synonym);
    }
    static OcrDocument.Type context(OcrDocument.Page page){
        var type=page.classification().type();
        var headings=page.evidence().layout().blocks().stream().filter(b->b.kind()==OcrLayout.Kind.TEXT)
                .flatMap(b->b.text().lines()).map(SemanticTables::norm)
                .filter(x->Set.of("invoice","tax invoice","receipt","bank statement","account statement","laboratory report","insurance claim").contains(x)).distinct().toList();
        if(headings.size()>1)return OcrDocument.Type.MIXED;
        if(type!=OcrDocument.Type.UNKNOWN&&type!=OcrDocument.Type.FORM&&type!=OcrDocument.Type.MIXED)return type;
        if(headings.size()!=1)return type;
        return switch(headings.get(0)){
            case "invoice","tax invoice"->OcrDocument.Type.INVOICE;
            case "receipt"->OcrDocument.Type.RECEIPT;
            case "account statement","bank statement"->OcrDocument.Type.BANK_STATEMENT;
            case "laboratory report"->OcrDocument.Type.LAB_REPORT;
            case "insurance claim"->OcrDocument.Type.INSURANCE_CLAIM;
            default -> type;
        };
    }
    static OcrSemanticRecords.Kind kind(Set<String> roles,OcrDocument.Type type){
        boolean desc=roles.contains("description")||roles.contains("item");
        if(roles.containsAll(Set.of("test","result"))&&(roles.contains("unit")||roles.contains("reference_range")))return OcrSemanticRecords.Kind.LAB_RESULT;
        if(roles.contains("medication")&&(roles.contains("dose")||roles.contains("frequency")||roles.contains("strength")))return OcrSemanticRecords.Kind.MEDICATION;
        if(roles.contains("date")&&roles.contains("description")&&roles.contains("debit")&&roles.contains("credit")&&
                (roles.contains("balance")||type==OcrDocument.Type.BANK_STATEMENT))return OcrSemanticRecords.Kind.BANK_TRANSACTION;
        if(desc&&roles.contains("claimed_amount"))return OcrSemanticRecords.Kind.CLAIM_LINE;
        if(desc&&roles.contains("amount")&&Set.of(OcrDocument.Type.RECEIPT,OcrDocument.Type.MEDICAL_RECEIPT).contains(type))return OcrSemanticRecords.Kind.RECEIPT_LINE;
        if(desc&&roles.contains("amount")&&(roles.contains("unit_price")||type==OcrDocument.Type.INVOICE&&roles.contains("quantity")))return OcrSemanticRecords.Kind.INVOICE_LINE;
        return null;
    }
    static boolean meaningful(Map<String,OcrLayout.Cell> row,OcrSemanticRecords.Kind kind){
        String desc=row.containsKey("description")?row.get("description").text():row.containsKey("item")?row.get("item").text():"";
        if(SUMMARY.contains(norm(desc)))return false;
        return switch(kind){
            case INVOICE_LINE,RECEIPT_LINE -> !desc.isBlank()&&row.containsKey("amount");
            case CLAIM_LINE -> !desc.isBlank()&&row.containsKey("claimed_amount");
            case LAB_RESULT -> row.containsKey("test")&&row.containsKey("result");
            case MEDICATION -> row.containsKey("medication")&&(row.containsKey("dose")||row.containsKey("frequency")||row.containsKey("strength"));
            case BANK_TRANSACTION -> row.containsKey("date")&&row.containsKey("description")&&(row.containsKey("debit")||row.containsKey("credit"));
        };
    }
    static boolean referenceLiteral(String text){
        return text.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}/._-]{2,63}")&&text.codePoints().anyMatch(Character::isDigit);
    }
    /** Partial identified fragments need a previously verified table model.
     * They MUST NOT establish that model or be counted as complete records. */
    static boolean identifiedFragment(Map<String,OcrLayout.Cell> row,OcrSemanticRecords.Kind kind){
        return Set.of(OcrSemanticRecords.Kind.INVOICE_LINE,OcrSemanticRecords.Kind.RECEIPT_LINE,
                OcrSemanticRecords.Kind.CLAIM_LINE,OcrSemanticRecords.Kind.BANK_TRANSACTION).contains(kind)&&
                row.containsKey("record_reference")&&referenceLiteral(row.get("record_reference").text())&&
                row.size()>=2&&shape(row);
    }
    static boolean boundaryFragment(Map<String,OcrLayout.Cell> row,OcrSemanticRecords.Kind kind){
        return Set.of(OcrSemanticRecords.Kind.INVOICE_LINE,OcrSemanticRecords.Kind.RECEIPT_LINE,
                OcrSemanticRecords.Kind.CLAIM_LINE,OcrSemanticRecords.Kind.BANK_TRANSACTION).contains(kind)&&
                row.size()>=2&&shape(row)&&!meaningful(row,kind)&&
                row.keySet().stream().anyMatch(k->!k.equals("record_reference"));
    }
    static Set<String> requiredIdentifiedRoles(Model model){
        var result=new LinkedHashSet<String>();for(var h:model.headers().values())result.add(h.role());
        // On a bank statement debit and credit are alternatives, not two
        // required operands. Missing amounts are never inferred as zero.
        if(model.kind()==OcrSemanticRecords.Kind.BANK_TRANSACTION){result.remove("debit");result.remove("credit");}
        return result;
    }
    static Map<String,OcrLayout.Cell> row(Model m,int row){
        var result=new LinkedHashMap<String,OcrLayout.Cell>();
        for(var c:m.grid().cells())if(c.row()==row&&c.rowSpan()==1&&c.columnSpan()==1&&m.headers().containsKey(c.column())&&!c.text().isBlank())
            result.put(m.headers().get(c.column()).role(),c);
        return result;
    }
    static Type valueType(String role,String text){
        if(role.equals("date")||role.endsWith("_date"))
            return ValueNormalization.normalize(text,Type.ISO_DATE).isPresent()?Type.ISO_DATE:Type.TEXT;
        if(role.equals("quantity"))return Type.DECIMAL;
        if(NUMERIC.contains(role))return Type.MONEY;
        return Type.TEXT;
    }
    /** Observed numeric date literal; neither day/month order nor calendar
     * normalization is implied by the raw string. Reject impossible dates. */
    static boolean dateLiteral(String raw){
        if(ValueNormalization.normalize(raw,Type.ISO_DATE).isPresent())return true;
        var m=java.util.regex.Pattern.compile("([0-9]{1,2})([-/.])([0-9]{1,2})\\2([0-9]{4})").matcher(raw);
        if(!m.matches())return false;
        int a=Integer.parseInt(m.group(1)),b=Integer.parseInt(m.group(3)),y=Integer.parseInt(m.group(4));
        if(y<1)return false;
        return validDate(y,a,b)||validDate(y,b,a);
    }
    private static boolean validDate(int y,int m,int d){try{LocalDate.of(y,m,d);return true;}catch(java.time.DateTimeException ex){return false;}}
    private static boolean shape(Map<String,OcrLayout.Cell> row){
        return row.entrySet().stream().allMatch(e->{
            String role=e.getKey(),text=e.getValue().text();
            if(role.equals("date"))return dateLiteral(text);
            if(role.equals("record_reference"))return referenceLiteral(text);
            if(NUMERIC.contains(role))return ValueNormalization.normalize(text,valueType(role,text)).isPresent();
            return !text.isBlank();
        });
    }
    static List<Model> analyze(OcrDocument.Page page,EvidenceCatalog catalog){
        if(SpatialSemanticAssociations.provisional(page)||page.evidence().fields().size()>4000||page.evidence().layout().tables().size()>32)return List.of();
        var result=new ArrayList<Model>();var tables=page.evidence().layout().tables();
        for(int i=0;i<tables.size();i++){
            Model model=verify(page,catalog,i,tables.get(i),false);
            if(model!=null)result.add(model);
        }
        // Recover a missed text-only table from independent observed
        // header anchors and repeated typed rows, never from an expected
        // document-specific set of coordinates.
        if(tables.isEmpty()&&page.evidence().layout().blocks().stream().noneMatch(b->b.role().startsWith("LOCAL_ORIENTATION_CW_"))){
            var grid=reconstruct(page,catalog);
            if(grid!=null){Model m=verify(page,catalog,0,grid,true);if(m!=null)result.add(m);}
        }
        return List.copyOf(result);
    }
    /** Headerless page needs a verified anchor, physical column consistency,
     * every leading row compatible, and identity/continuation evidence checked
     * by the caller. No value or token from the anchor is copied. */
    static Model inherit(OcrDocument.Page page,EvidenceCatalog catalog,Model prior,int index,OcrLayout.Grid grid){
        if(SpatialSemanticAssociations.provisional(page)||grid.rows()<2||grid.columns()!=prior.grid().columns()||
                grid.columns()!=prior.headers().size()||!allowedWarnings(grid)||!aligned(page,catalog,grid))return null;
        Box a=prior.grid().box(),b=grid.box();
        if(a.width()<=0||b.width()<=0||Math.abs(a.width()-b.width())>.15*Math.max(a.width(),b.width())||
                Math.abs(a.x()-b.x())>.08*Math.max(a.width(),b.width()))return null;
        for(int c=0;c<grid.columns();c++){
            final int col=c;
            double[] x=prior.grid().cells().stream().filter(z->z.column()==col&&!z.text().isBlank()&&z.columnSpan()==1)
                    .mapToDouble(z->(cx(z.box())-a.x())/a.width()).sorted().toArray();
            double[] y=grid.cells().stream().filter(z->z.column()==col&&!z.text().isBlank()&&z.columnSpan()==1)
                    .mapToDouble(z->(cx(z.box())-b.x())/b.width()).sorted().toArray();
            if(x.length<1||y.length<1||Math.abs(x[x.length/2]-y[y.length/2])>.08)return null;
        }
        var all=new HashSet<Integer>();for(var cell:grid.cells())for(int token:cell.tokenIndices())if(!all.add(token))return null;
        Model candidate=new Model(index,grid,prior.kind(),prior.headers(),0,false);
        for(int r=0;r<grid.rows();r++){
            var row=row(candidate,r);
            if(!meaningful(row,candidate.kind())||!shape(row)||row.values().stream().anyMatch(c->!(observeCell(page,catalog,grid,c,false) instanceof IntelligenceValue.Observed)))return null;
        }
        return candidate;
    }
    /** A one-row physical fragment may inherit a previously verified schema
     * only with repeated exact headers. Caller checks identity and cue.
     * It cannot itself establish a schema or invent a missing value. */
    static Model continuingFragment(OcrDocument.Page page,EvidenceCatalog cat,Model prior,int index,OcrLayout.Grid grid){
        if(SpatialSemanticAssociations.provisional(page)||grid.kind()!=OcrLayout.Kind.RULED_TABLE||
                grid.rows()!=2||grid.columns()!=prior.grid().columns()||!allowedWarnings(grid))return null;
        var headers=new LinkedHashMap<Integer,Header>();var seen=new HashSet<Integer>();
        for(var c:grid.cells()){
            if(c.rowSpan()!=1||c.columnSpan()!=1||c.tokenIndices().stream().anyMatch(i->!seen.add(i)))return null;
            if(c.row()==0){
                var h=prior.headers().get(c.column());
                if(h==null||!role(c.text(),context(page)).filter(h.role()::equals).isPresent()||
                        !(observeCell(page,cat,grid,c,true) instanceof IntelligenceValue.Observed))return null;
                headers.put(c.column(),new Header(page.number(),index,h.role(),c));
            }
        }
        if(headers.size()!=prior.headers().size())return null;
        var m=new Model(index,grid,prior.kind(),headers,1,false);var row=row(m,1);
        if(row.isEmpty()||meaningful(row,m.kind())||!shape(row)||
                row.values().stream().anyMatch(c->!(observeCell(page,cat,grid,c,false) instanceof IntelligenceValue.Observed)))return null;
        return m;
    }
    private static boolean allowedWarnings(OcrLayout.Grid grid){
        // A topology hypothesis can be independently verified; warnings
        // describing missing geometry, partial rules, uncertain merges or
        // line-level OCR never authorize the Phase 4 override.
        return grid.issues().isEmpty()&&grid.warnings().stream().allMatch(s->
                s.startsWith("Borderless table inferred from repeated alignment;")||
                s.startsWith("Irregular borderless table hypothesis:")||
                s.equals("OCR token crosses a cell border; content was not split or guessed")||
                s.equals("Vertical rule omitted from cell text; original OCR token retained for review"));
    }
    private static Model verify(OcrDocument.Page page,EvidenceCatalog catalog,int index,OcrLayout.Grid grid,boolean reconstructed){
        if(grid.rows()<3||grid.columns()<2||grid.columns()>24||grid.rows()>150||!allowedWarnings(grid))return null;
        var all=new HashSet<Integer>();
        for(var c:grid.cells())for(int i:c.tokenIndices())if(!all.add(i))return null;
        int headerRow=0;var headers=new LinkedHashMap<Integer,Header>();var roles=new HashSet<String>();
        for(var c:grid.cells())if(c.row()==headerRow&&c.rowSpan()==1&&c.columnSpan()==1&&!c.text().isBlank()){
            var r=role(c.text(),context(page));if(r.isEmpty())continue;
            if(!roles.add(r.get())||!(observeCell(page,catalog,grid,c,true) instanceof IntelligenceValue.Observed))return null;
            headers.put(c.column(),new Header(page.number(),index,r.get(),c));
        }
        OcrSemanticRecords.Kind kind=kind(roles,context(page));
        if(kind==null||headers.size()<2)return null;
        // Each acknowledged header has at least two compatible data rows
        // in the same physical columns. A row with uncertain OCR may
        // remain partial, but cannot independently establish the model.
        Model model=new Model(index,grid,kind,headers,1,reconstructed);
        if(!aligned(page,catalog,grid))return null;
        int good=0;
        for(int r=1;r<grid.rows();r++){
            var row=row(model,r);
            if(!meaningful(row,kind))continue;
            if(shape(row)&&row.values().stream().filter(c->observeCell(page,catalog,grid,c,false) instanceof IntelligenceValue.Observed).count()>=2)good++;
        }
        // A ruled table has an independently observed physical grid. A
        // single complete row is enough to corroborate its header; a
        // borderless hypothesis requires two repeated compatible rows.
        if(good<(grid.kind()==OcrLayout.Kind.RULED_TABLE?1:2))return null;
        return model;
    }
    static IntelligenceValue observeCell(OcrDocument.Page page,EvidenceCatalog catalog,OcrLayout.Grid grid,OcrLayout.Cell cell,boolean header){
        String method=header?"semantic_header_evidence":"semantic_cell_geometry";
        var unverified=IntelligenceValue.resolve(catalog,page.number(),cell.tokenIndices(),cell.box(),cell.text(),method,Type.TEXT,true);
        if(cell.tokenIndices().isEmpty()||cell.text().isBlank()||SpatialSemanticAssociations.localOrientation(page,cell.tokenIndices()))return unverified;
        var ids=new HashSet<>(cell.tokenIndices());
        if(ids.size()!=cell.tokenIndices().size())return unverified;
        for(int i:ids){
            var e=catalog.get(page.number(),i).orElse(null);if(e==null)return unverified;
            if(dividerOmitted(grid,cell,e))continue;
            // A standalone thin stroke beside a physical rule may be the
            // border itself. Leave full cell unresolved; never strip it.
            if(cell.text().contains("|")&&boundaryStroke(grid,cell,e))return unverified;
            if(!reliable(e))return unverified;
            Box b=e.sourceBox();double overlap=intersection(b,cell.box());
            boolean inside=overlap>=.98*area(b);
            // A literal header may overhang an outer rule. It cannot
            // overlap an internal neighbor or be split into guessed text.
            if(!inside&&!(header&&overlap>=.5*area(b)&&cell.box().contains(cx(b),cy(b))))return unverified;
            for(var neighbor:grid.cells())if(neighbor!=cell&&intersection(b,neighbor.box())>.08*area(b))return unverified;
        }
        // If OCR placed a foreign observation predominantly inside this
        // cell, it is not safe to claim the cell as a complete literal.
        for(int i=0;i<page.evidence().fields().size();i++)if(!ids.contains(i)){
            var e=catalog.get(page.number(),i).orElse(null);
            if(e!=null&&cell.box().contains(cx(e.sourceBox()),cy(e.sourceBox()))&&intersection(cell.box(),e.sourceBox())>=.6*area(e.sourceBox())&&!dividerOmitted(grid,cell,e))return unverified;
        }
        return IntelligenceValue.resolveCorroborated(catalog,page.number(),cell.tokenIndices(),cell.box(),cell.text(),method,Type.TEXT,false);
    }
    static boolean reliable(EvidenceCatalog.Entry e){
        if(e.granularity()!=OcrEngine.Granularity.WORD||e.confidenceScope()!=OcrEngine.ConfidenceScope.WORD||e.status()==OcrEvidence.Status.REVIEW_REQUIRED)return false;
        // Dense mixed alphanumeric symbolic notation deserves independent
        // agreement: raw engine confidence alone cannot disambiguate
        // operators, exponents and visually similar scientific glyphs.
        boolean symbolic=e.rawText().codePoints().anyMatch(Character::isDigit)&&e.rawText().codePoints().anyMatch(Character::isLetter)&&
                e.rawText().codePoints().anyMatch(cp->"*^×·÷/".indexOf(cp)>=0);
        if(symbolic)return IntelligenceValue.corroborated(e)||visualCaret(e);
        return e.confidence()>=80||IntelligenceValue.corroborated(e)||nativeWord(e);
    }
    static boolean nativeWord(EvidenceCatalog.Entry e){
        return e.status()==OcrEvidence.Status.CONFIRMED&&e.method().equals("native_word_consensus")&&
                e.reason().startsWith("Exact rendered word and independently positioned PDF text agree;")&&
                e.alternatives().stream().anyMatch(a->"pdfbox-native-text".equals(a.engine())&&a.confidence()==-1&&e.rawText().equals(a.text()))&&
                e.alternatives().stream().anyMatch(a->!"pdfbox-native-text".equals(a.engine())&&e.rawText().equals(a.text()))&&
                e.alternatives().stream().noneMatch(a->a.confidence()>=65&&!e.rawText().equals(a.text()));
    }
    static boolean visualCaret(EvidenceCatalog.Entry e){
        return e.status()==OcrEvidence.Status.CONFIRMED&&e.rawText().contains("^")&&e.method().equals("visual_caret_profile")&&e.confidence()==-1&&
                e.reason().startsWith("Observed caret from two source-pixel threshold profiles;")&&
                Set.of("visual-caret-profile-100","visual-caret-profile-180").stream().allMatch(engine->
                        e.alternatives().stream().anyMatch(a->engine.equals(a.engine())&&e.rawText().equals(a.text())&&a.confidence()==-1));
    }
    private static boolean boundaryStroke(OcrLayout.Grid grid,OcrLayout.Cell cell,EvidenceCatalog.Entry entry){
        if(grid.kind()!=OcrLayout.Kind.RULED_TABLE||!entry.rawText().equals("|"))return false;
        Box b=entry.sourceBox(),c=cell.box();
        return b.height()>b.width()&&b.height()>=.2*c.height()&&
                Math.min(Math.abs(b.x()-c.x()),Math.abs(b.x()+b.width()-c.x()-c.width()))<=b.width();
    }
    private static boolean dividerOmitted(OcrLayout.Grid grid,OcrLayout.Cell cell,EvidenceCatalog.Entry entry){
        if(grid.kind()!=OcrLayout.Kind.RULED_TABLE||!grid.warnings().contains("Vertical rule omitted from cell text; original OCR token retained for review")||
                !entry.rawText().equals("|")||cell.text().contains("|"))return false;
        Box b=entry.sourceBox();return b.height()>b.width()&&b.height()>=.2*cell.box().height()&&
                (b.x()<=cell.box().x()&&b.x()+b.width()>=cell.box().x()||b.x()<=cell.box().x()+cell.box().width()&&b.x()+b.width()>=cell.box().x()+cell.box().width());
    }
    static IntelligenceValue observeRole(OcrDocument.Page page,EvidenceCatalog catalog,Model model,String role,OcrLayout.Cell cell){
        var text=observeCell(page,catalog,model.grid(),cell,false);
        if(!(text instanceof IntelligenceValue.Observed)){
            // A cell may include a questionable boundary-artifact token.
            // With an explicit date header, qualify a unique exact date
            // observation independently; the complete cell remains unresolved.
            if(role.equals("date")&&model.grid().kind()==OcrLayout.Kind.RULED_TABLE){
                var candidates=cell.tokenIndices().stream().map(i->catalog.get(page.number(),i).orElse(null)).filter(Objects::nonNull).filter(e->dateLiteral(e.rawText())).toList();
                if(candidates.size()==1){
                    var e=candidates.get(0);Box b=e.sourceBox();
                    boolean others=cell.tokenIndices().stream().map(i->catalog.get(page.number(),i).orElse(null)).filter(x->x!=null&&!x.ref().equals(e.ref())).allMatch(x->
                        x.rawText().equals("|")&&x.sourceBox().height()>x.sourceBox().width()&&
                        Math.min(Math.abs(x.sourceBox().x()-cell.box().x()),Math.abs(x.sourceBox().x()+x.sourceBox().width()-cell.box().x()-cell.box().width()))<=x.sourceBox().width()&&
                        intersection(x.sourceBox(),b)==0);
                    if(others&&reliable(e)&&intersection(b,cell.box())>=.98*area(b))
                        return IntelligenceValue.resolveCorroborated(catalog,page.number(),List.of(e.ref().tokenIndex()),b,e.rawText(),
                                valueType(role,e.rawText())==Type.ISO_DATE?"semantic_verified_header_boundary_literal":"semantic_date_literal_order_unresolved",valueType(role,e.rawText()),false);
                }
            }
            return text;
        }
        if(role.equals("record_reference")&&!referenceLiteral(cell.text()))
            return IntelligenceValue.unresolved(IntelligenceValue.Reason.UNSUPPORTED_NORMALIZATION,cell.text(),"semantic_record_reference",text.evidenceRefs());
        if(role.equals("date")&&!dateLiteral(cell.text()))return IntelligenceValue.unresolved(IntelligenceValue.Reason.UNSUPPORTED_NORMALIZATION,cell.text(),"semantic_date",text.evidenceRefs());
        Type type=valueType(role,cell.text());
        String method=role.equals("date")&&type==Type.TEXT?"semantic_date_literal_order_unresolved":"semantic_verified_header";
        return IntelligenceValue.resolveCorroborated(catalog,page.number(),cell.tokenIndices(),cell.box(),cell.text(),method,type,false);
    }
    private static Box geometry(OcrLayout.Cell c,OcrDocument.Page p,EvidenceCatalog cat,boolean analysis){
        var boxes=c.tokenIndices().stream().map(i->cat.get(p.number(),i).orElse(null)).filter(Objects::nonNull)
                .map(e->analysis?e.analysisBox():e.sourceBox()).filter(Objects::nonNull).toList();
        return boxes.isEmpty()?null:union(boxes);
    }
    private static boolean aligned(OcrDocument.Page p,EvidenceCatalog cat,OcrLayout.Grid grid){
        boolean analysis=grid.cells().stream().flatMap(c->c.tokenIndices().stream()).allMatch(i->cat.get(p.number(),i).map(e->e.analysisBox()!=null).orElse(false));
        var columns=new ArrayList<Box>();var rows=new ArrayList<Box>();
        for(int col=0;col<grid.columns();col++){
            final int v=col;
            var boxes=grid.cells().stream().filter(c->c.column()==v&&c.columnSpan()==1&&c.rowSpan()==1&&!c.tokenIndices().isEmpty())
                    .map(c->geometry(c,p,cat,analysis)).filter(Objects::nonNull).toList();
            if(boxes.size()<2)return false;columns.add(union(boxes));
        }
        for(int row=0;row<grid.rows();row++){
            final int v=row;
            var boxes=grid.cells().stream().filter(c->c.row()==v&&c.columnSpan()==1&&c.rowSpan()==1&&!c.tokenIndices().isEmpty())
                    .map(c->geometry(c,p,cat,analysis)).filter(Objects::nonNull).toList();
            if(boxes.isEmpty()||boxes.size()==1&&(grid.kind()!=OcrLayout.Kind.RULED_TABLE||v!=1&&v!=grid.rows()-1))return false;
            // A verified physical boundary row may contain a single literal;
            // ownership is still checked by observeCell. No data is copied.
            // A wrapped description may be taller than other cells, but
            // every row must have a common vertical band.
            double top=boxes.stream().mapToDouble(Box::y).max().orElse(0),bottom=boxes.stream().mapToDouble(b->b.y()+b.height()).min().orElse(0);
            double h=boxes.stream().mapToDouble(Box::height).min().orElse(0);
            if(bottom-top<.25*h)return false;rows.add(union(boxes));
        }
        for(int i=1;i<columns.size();i++)if(columns.get(i-1).x()+columns.get(i-1).width()>columns.get(i).x())return false;
        for(int i=1;i<rows.size();i++)if(rows.get(i-1).y()+rows.get(i-1).height()>rows.get(i).y()+.15*rows.get(i).height())return false;
        return true;
    }
    /** Build a conservative header-anchored grid when the layout engine
     * retained the individual columns as text. No row or value is copied. */
    private static OcrLayout.Grid reconstruct(OcrDocument.Page page,EvidenceCatalog catalog){
        var words=catalog.entries().values().stream().filter(e->e.ref().page()==page.number()&&e.granularity()==OcrEngine.Granularity.WORD&&
                e.confidenceScope()==OcrEngine.ConfidenceScope.WORD&&e.sourceBox().height()>0).sorted(Comparator.comparingDouble(e->cy(e.sourceBox()))).toList();
        if(words.size()<9||words.size()>4000||words.stream().anyMatch(e->e.analysisBox()!=null&& !e.analysisBox().equals(e.sourceBox())))return null;
        var lines=new ArrayList<List<EvidenceCatalog.Entry>>();
        for(var e:words){
            var line=lines.isEmpty()?null:lines.get(lines.size()-1);
            if(line==null||Math.abs(cy(line.get(0).sourceBox())-cy(e.sourceBox()))>.6*Math.min(line.get(0).sourceBox().height(),e.sourceBox().height())){
                line=new ArrayList<>();lines.add(line);
            }
            line.add(e);
        }
        OcrLayout.Grid found=null;
        for(int i=0;i+2<lines.size();i++){
            var runs=runs(lines.get(i));if(runs.size()<3||runs.size()>12)continue;
            var roles=new HashSet<String>();boolean header=true;
            for(var run:runs){var role=role(text(run),context(page));if(role.isEmpty()||!roles.add(role.get())){header=false;break;}}
            if(!header||kind(roles,context(page))==null)continue;
            var edges=new ArrayList<Double>();
            for(int j=1;j<runs.size();j++){
                Box left=bounds(runs.get(j-1)),right=bounds(runs.get(j));
                if(right.x()<=left.x()+left.width()){header=false;break;}
                edges.add((left.x()+left.width()+right.x())/2);
            }
            if(!header)continue;
            var cells=new ArrayList<OcrLayout.Cell>();for(int j=0;j<runs.size();j++)cells.add(cell(0,j,runs.get(j)));
            int n=1;
            for(int j=i+1;j<lines.size()&&n<150;j++){
                var line=lines.get(j);var prev=lines.get(j-1);
                double gap=cy(bounds(line))-cy(bounds(prev));
                double h=bounds(prev).height();
                if(gap>5*h||line.stream().anyMatch(e->e.rawText().strip().endsWith(":")))break;
                var groups=new ArrayList<List<EvidenceCatalog.Entry>>();for(int k=0;k<runs.size();k++)groups.add(new ArrayList<>());
                boolean ok=true;
                for(var e:line){
                    Box b=e.sourceBox();int col=0;while(col<edges.size()&&cx(b)>edges.get(col))col++;
                    if(col>0&&b.x()<edges.get(col-1)||col<edges.size()&&b.x()+b.width()>edges.get(col)){ok=false;break;}
                    groups.get(col).add(e);
                }
                if(!ok||groups.stream().anyMatch(List::isEmpty))break;
                var types=new LinkedHashMap<String,OcrLayout.Cell>();
                for(int k=0;k<groups.size();k++)types.put(role(text(runs.get(k)),context(page)).orElseThrow(),cell(n,k,groups.get(k)));
                if(!shape(types)||!meaningful(types,kind(roles,context(page))))break;
                cells.addAll(types.values());n++;
            }
            if(n<3)continue;
            if(found!=null)return null; // competing independently plausible headers
            Box outer=union(cells.stream().map(OcrLayout.Cell::box).toList());
            found=new OcrLayout.Grid(OcrLayout.Kind.BORDERLESS_TABLE,outer,n,runs.size(),cells,List.of("Borderless table inferred from repeated alignment; semantic header anchored"));
        }
        return found;
    }
    private static List<List<EvidenceCatalog.Entry>> runs(List<EvidenceCatalog.Entry> input){
        var sorted=input.stream().sorted(Comparator.comparingDouble(e->e.sourceBox().x())).toList();
        var out=new ArrayList<List<EvidenceCatalog.Entry>>();
        for(var e:sorted){
            var run=out.isEmpty()?null:out.get(out.size()-1);
            if(run==null||e.sourceBox().x()-bounds(run).x()-bounds(run).width()>1.5*e.sourceBox().height()){run=new ArrayList<>();out.add(run);}
            run.add(e);
        }
        return out;
    }
    private static OcrLayout.Cell cell(int row,int col,List<EvidenceCatalog.Entry> run){
        var sorted=run.stream().sorted(Comparator.comparingDouble(e->e.sourceBox().x())).toList();
        return new OcrLayout.Cell(row,col,1,1,bounds(sorted),text(sorted),sorted.stream().map(e->e.ref().tokenIndex()).toList());
    }
    private static String text(List<EvidenceCatalog.Entry> e){return e.stream().map(EvidenceCatalog.Entry::rawText).collect(Collectors.joining(" "));}
    private static Box bounds(List<EvidenceCatalog.Entry> e){return union(e.stream().map(EvidenceCatalog.Entry::sourceBox).toList());}
    static double cx(Box b){return b.x()+b.width()/2;}static double cy(Box b){return b.y()+b.height()/2;}
    static double area(Box b){return b.width()*b.height();}
    static double intersection(Box a,Box b){return Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()))*Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));}
    static Box union(List<Box> boxes){
        double x=boxes.stream().mapToDouble(Box::x).min().orElseThrow(),y=boxes.stream().mapToDouble(Box::y).min().orElseThrow();
        double r=boxes.stream().mapToDouble(b->b.x()+b.width()).max().orElseThrow(),z=boxes.stream().mapToDouble(b->b.y()+b.height()).max().orElseThrow();
        return new Box(x,y,r-x,z-y);
    }
}
