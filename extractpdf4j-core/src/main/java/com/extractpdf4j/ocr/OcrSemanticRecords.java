package com.extractpdf4j.ocr;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import static com.extractpdf4j.ocr.OcrDocument.*;

/** Records inferred from observed table headers or explicit repeated medication labels, not clinical interpretation. */
public final class OcrSemanticRecords {
    private OcrSemanticRecords() {}
    public enum Kind { LAB_RESULT, MEDICATION, INVOICE_LINE, BANK_TRANSACTION, CLAIM_LINE, RECEIPT_LINE }
    public record Value(String text,OcrEngine.Box sourceBox,List<Integer> tokenIndices) {
        public Value {tokenIndices=List.copyOf(tokenIndices);}
    }
    public record Record(Kind kind,int tableIndex,int rowIndex,Map<String,Value> values,boolean requiresReview,
                         List<Validation> validations) {
        public Record {values=Collections.unmodifiableMap(new LinkedHashMap<>(values));validations=List.copyOf(validations);}
    }
    private static final Map<String,String> HEADERS=Map.ofEntries(
        Map.entry("test","test"),Map.entry("test name","test"),Map.entry("analyte","test"),Map.entry("investigation","test"),
        Map.entry("result","result"),Map.entry("value","result"),Map.entry("units","unit"),Map.entry("unit","unit"),
        Map.entry("reference range","reference_range"),Map.entry("reference interval","reference_range"),Map.entry("normal range","reference_range"),
        Map.entry("flag","flag"),Map.entry("medication","medication"),Map.entry("medicine","medication"),Map.entry("drug","medication"),
        Map.entry("dose","dose"),Map.entry("dosage","dose"),Map.entry("strength","strength"),Map.entry("frequency","frequency"),
        Map.entry("route","route"),Map.entry("duration","duration"),Map.entry("instructions","instructions"),
        Map.entry("item","item"),Map.entry("description","description"),Map.entry("service","description"),Map.entry("procedure","description"),
        Map.entry("quantity","quantity"),Map.entry("qty","quantity"),Map.entry("unit price","unit_price"),Map.entry("rate","unit_price"),
        Map.entry("total","amount"),Map.entry("amount","amount"),Map.entry("line total","amount"),Map.entry("charge","amount"),
        Map.entry("date","date"),Map.entry("transaction date","date"),Map.entry("debit","debit"),Map.entry("credit","credit"),
        Map.entry("balance","balance"),Map.entry("claimed amount","claimed_amount"),Map.entry("benefit","benefit"),Map.entry("paid","paid")
    );
    /** Exact observed semantic header label; context-specific abbreviations are restricted to the corresponding type. */
    public static Optional<String> headerRole(String text,Type type){
        String label=normalize(text);String role=HEADERS.get(label);
        if(role==null&&label.equals("reference")&&type==Type.LAB_REPORT)role="reference_range";
        if(role==null&&label.equals("claimed")&&type==Type.INSURANCE_CLAIM)role="claimed_amount";
        return Optional.ofNullable(role);
    }

    public static List<Record> extract(Page page) {
        List<Record> records=new ArrayList<>();var tables=page.evidence().layout().tables();
        for(int t=0;t<tables.size();t++) {
            var grid=tables.get(t);if(grid.rows()<2)continue;
            Map<Integer,String> columns=new LinkedHashMap<>();
            Set<String> duplicate=new HashSet<>();
            for(var cell:grid.cells())if(cell.row()==0&&cell.columnSpan()==1&&cell.rowSpan()==1) {
                String label=normalize(cell.text());String name=HEADERS.get(label);
                // A generic "Reference" is not a lab interval outside an
                // observed lab context. Only recognize this abbreviated header
                // on a classified lab report; record still requires test/result.
                if(name==null&&label.equals("reference")&&page.classification().type()==Type.LAB_REPORT)name="reference_range";
                if(name==null&&label.equals("claimed")&&page.classification().type()==Type.INSURANCE_CLAIM)name="claimed_amount";
                if(name==null)continue;
                if(columns.containsValue(name))duplicate.add(name);
                columns.put(cell.column(),name);
            }
            columns.entrySet().removeIf(e->duplicate.contains(e.getValue()));
            Set<String> keys=new HashSet<>(columns.values());Kind kind;
            if(keys.containsAll(Set.of("test","result"))&&(keys.contains("unit")||keys.contains("reference_range")))kind=Kind.LAB_RESULT;
            else if(keys.contains("medication")&&(keys.contains("dose")||keys.contains("frequency")||keys.contains("strength")))kind=Kind.MEDICATION;
            else if(page.classification().type()==Type.BANK_STATEMENT &&
                    keys.containsAll(Set.of("date","description","debit","credit")) &&
                    !keys.contains("balance"))kind=Kind.BANK_TRANSACTION;
            else if(keys.containsAll(Set.of("date","balance"))&&(keys.contains("debit")||keys.contains("credit")))kind=Kind.BANK_TRANSACTION;
            else if(keys.contains("claimed_amount")&&(keys.contains("item")||keys.contains("description")))kind=Kind.CLAIM_LINE;
            else if(keys.contains("amount")&&(keys.contains("item")||keys.contains("description"))
                    &&Set.of(Type.MEDICAL_RECEIPT,Type.RECEIPT).contains(page.classification().type()))kind=Kind.RECEIPT_LINE;
            else if(keys.contains("amount")&&(keys.contains("item")||keys.contains("description"))&& (keys.contains("unit_price") ||
                    (page.classification().type()==Type.INVOICE && keys.contains("quantity"))))kind=Kind.INVOICE_LINE;
            else continue;
            for(int row=1;row<grid.rows();row++) {
                Map<String,Value> values=new LinkedHashMap<>();boolean uncertain=false;
                for(var c:grid.cells())if(c.row()==row&&columns.containsKey(c.column())&&c.rowSpan()==1&&c.columnSpan()==1&&!c.text().isBlank()) {
                    values.put(columns.get(c.column()),new Value(c.text(),c.box(),c.tokenIndices()));
                    uncertain|=c.tokenIndices().stream().anyMatch(i->i<0||i>=page.evidence().fields().size()||
                            page.evidence().fields().get(i).status()==OcrEvidence.Status.REVIEW_REQUIRED);
                }
                boolean meaningful=switch(kind) {
                    case LAB_RESULT -> values.containsKey("test")&&values.containsKey("result");
                    case MEDICATION -> values.containsKey("medication");
                    case BANK_TRANSACTION -> values.containsKey("date") && (keys.contains("balance")
                            ? values.containsKey("balance") : transactionWithoutBalance(values));
                    case CLAIM_LINE -> values.containsKey("claimed_amount")&&(values.containsKey("item")||values.containsKey("description"));
                    case INVOICE_LINE, RECEIPT_LINE -> values.containsKey("amount")&&(values.containsKey("item")||values.containsKey("description"));
                };
                if(!meaningful)continue;
                if(kind==Kind.BANK_TRANSACTION&&!keys.contains("balance"))uncertain=true;
                if(kind==Kind.INVOICE_LINE&&!keys.contains("unit_price")) {
                    if(!values.containsKey("quantity")||amount(values.get("amount").text())==null||
                            !values.get("quantity").text().matches("[0-9]+([.][0-9]+)?"))continue;
                    uncertain=true;
                }
                List<Validation> validations=new ArrayList<>();
                if(kind==Kind.INVOICE_LINE||kind==Kind.RECEIPT_LINE)lineTotal(values,validations);
                records.add(new Record(kind,t,row,values,uncertain||grid.kind()==OcrLayout.Kind.BORDERLESS_TABLE||
                        !grid.issues().isEmpty()||validations.stream().anyMatch(v->v.status()!=ValidationStatus.PASSED),validations));
            }
        }
        // Preserve reliable grid-derived records; do not duplicate them with a spatial fallback.
        if(records.isEmpty())records.addAll(OcrSpatialLineItems.extract(page));
        // Explicit repeated medication labels provide grouping boundaries; incomplete groups still preserve evidence.
        Map<String,Value> current=null;int row=0;
        if(page.classification().type()==Type.PRESCRIPTION||page.classification().type()==Type.MEDICAL_RECORD) {
            for(var field:page.fields()) {
                if(field.key().equals("medication")) {
                    if(current!=null&&current.size()>1)records.add(new Record(Kind.MEDICATION,-1,row++,current,true,List.of()));
                    current=new LinkedHashMap<>();current.put("medication",of(field));continue;
                }
                if(current==null)continue;
                if(Set.of("dosage","frequency","route","duration","strength","instructions").contains(field.key())) {
                    if(current.containsKey(field.key())){current=null;continue;} // repeat without a new drug is ambiguous
                    current.put(field.key(),of(field));
                } else { // never join across unrelated labelled sections
                    if(current.size()>1)records.add(new Record(Kind.MEDICATION,-1,row++,current,true,List.of()));
                    current=null;
                }
            }
            if(current!=null&&current.size()>1)records.add(new Record(Kind.MEDICATION,-1,row,current,true,List.of()));
        }
        return List.copyOf(records);
    }
    private static boolean transactionWithoutBalance(Map<String,Value> values) {
        if(!values.containsKey("description") ||
                !values.get("date").text().matches("[0-9]{1,4}[-./][0-9]{1,2}[-./][0-9]{1,4}"))return false;
        if(values.containsKey("credit")==values.containsKey("debit"))return false;
        return amount(values.getOrDefault("credit",values.get("debit")).text())!=null;
    }

    private static Value of(Field f){return new Value(f.value(),f.sourceBox(),f.tokenIndices());}
    static String normalize(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").strip();}
    private record Amount(BigDecimal number,String currency) {}
    private static final Pattern DECIMAL=Pattern.compile("^((?:[A-Z]{3}\\s*)?[$£€₹]?)\\s*(-?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,4})?)$");
    private static Amount amount(String text){
        var m=DECIMAL.matcher(text.strip());if(!m.matches())return null;
        return new Amount(new BigDecimal(m.group(2).replace(",","")),m.group(1).strip());
    }
    private static void lineTotal(Map<String,Value> values,List<Validation> results) {
        if(!values.keySet().containsAll(Set.of("quantity","unit_price","amount")))return;
        var q=amount(values.get("quantity").text());var p=amount(values.get("unit_price").text());var a=amount(values.get("amount").text());
        if(q==null||p==null||a==null||!q.currency().isEmpty()||!p.currency().equals(a.currency()))return;
        boolean same=q.number().multiply(p.number()).compareTo(a.number())==0;
        var ids=List.of("quantity","unit_price","amount").stream().flatMap(k->values.get(k).tokenIndices().stream()).distinct().toList();
        results.add(new Validation("LINE_TOTAL",same?ValidationStatus.PASSED:ValidationStatus.FAILED,
                same?"Observed quantity × unit price equals line total":"Observed line total differs; discounts, rounding or OCR may explain it",ids));
    }
}

