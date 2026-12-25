package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Table;
import java.util.*;

/** Long-form semantic export for CSV/XLSX; raw provenance remains available in JSON. */
public final class OcrDocumentExports {
    private OcrDocumentExports() {}
    public static Table semanticTable(OcrDocument document) {
        List<List<String>> rows=new ArrayList<>();
        rows.add(List.of("page","document_type","kind","group","key","label","value","source_x","source_y","source_width","source_height","token_indices","review_required"));
        for(var p:document.pages()) {
            for(var f:p.fields())rows.add(row(p,"field","",f.key(),f.label(),f.value(),f.sourceBox(),f.tokenIndices(),f.requiresReview()));
            for(var e:p.entities())rows.add(row(p,"entity","",e.kind().name(),"",e.observedText(),e.sourceBox(),e.tokenIndices(),e.requiresReview()));
            for(var a:p.artifacts())rows.add(row(p,"artifact","",a.subtype(),a.kind().name(),a.value(),a.sourceBox(),a.labelTokenIndices(),a.requiresReview()));
            for(var r:p.records())for(var v:r.values().entrySet())rows.add(row(p,"record",r.kind()+":"+r.tableIndex()+":"+r.rowIndex(),v.getKey(),"",v.getValue().text(),v.getValue().sourceBox(),v.getValue().tokenIndices(),r.requiresReview()));
        }
        return new Table(rows,List.of(),List.of());
    }
    /** Spreadsheet-facing CSV guards formula prefixes. JSON and XLSX string cells retain raw observed values. */
    public static Table spreadsheetSafeTable(OcrDocument document){
        var rows=semanticTable(document).asList().stream().map(row->row.stream().map(OcrDocumentExports::safeCell).toList()).toList();
        return new Table(rows,List.of(),List.of());
    }
    static String safeCell(String value){
        String trimmed=value.stripLeading();
        return !trimmed.isEmpty()&&"=+-@".indexOf(trimmed.charAt(0))>=0?"'"+value:value;
    }
    private static List<String> row(OcrDocument.Page p,String kind,String group,String key,String label,String value,OcrEngine.Box b,List<Integer> ids,boolean review) {
        return List.of(Integer.toString(p.number()),p.classification().type().name(),kind,group,key,label,value,
                Double.toString(b.x()),Double.toString(b.y()),Double.toString(b.width()),Double.toString(b.height()),ids.toString(),Boolean.toString(review));
    }
}
