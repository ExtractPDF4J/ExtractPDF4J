package com.extractpdf4j.ocr;

import java.util.List;

/** Dependency-free JSON export for review tooling. Raw text is sensitive; export only when requested. */
public final class OcrEvidenceJson {
    private OcrEvidenceJson() {}
    public static String export(List<OcrEvidence> pages) {
        StringBuilder s=new StringBuilder("{\"coordinateSystem\":\"top-left rendered-page points\",\"pages\":[");
        for (int p=0;p<pages.size();p++) {
            if (p>0) s.append(',');
            OcrEvidence page=pages.get(p);
            s.append("{\"page\":").append(page.page()).append(",\"dpi\":").append(page.dpi())
                    .append(",\"engine\":").append(quote(page.engine())).append(",\"requiresReview\":").append(page.requiresReview())
                    .append(",\"warnings\":[");
            for (int i=0;i<page.warnings().size();i++) { if(i>0)s.append(',');s.append(quote(page.warnings().get(i))); }
            s.append("],\"tableRegions\":[");
            for (int i=0;i<page.tableRegions().size();i++) { if(i>0)s.append(',');box(s,page.tableRegions().get(i)); }
            s.append("],\"fields\":[");
            for (int i=0;i<page.fields().size();i++) {
                if(i>0)s.append(',');
                var f=page.fields().get(i);
                s.append("{\"rawText\":").append(quote(f.rawText())).append(",\"confidence\":").append(f.confidence())
                        .append(",\"confidenceScope\":").append(quote(f.confidenceScope().name()))
                        .append(",\"granularity\":").append(quote(f.granularity().name()))
                        .append(",\"status\":").append(quote(f.status().name())).append(",\"reason\":").append(quote(f.reason()))
                        .append(",\"sourceBox\":");box(s,f.sourceBox());s.append(",\"sourcePolygon\":");polygon(s,f.sourcePolygon());s.append(",\"observations\":[");
                for(int j=0;j<f.observations().size();j++) {
                    if(j>0)s.append(',');var o=f.observations().get(j);
                    s.append("{\"engine\":").append(quote(o.engine())).append(",\"text\":").append(quote(o.text()))
                            .append(",\"confidence\":").append(o.confidence())
                            .append(",\"confidenceScope\":").append(quote(o.confidenceScope().name())).append(",\"psm\":").append(o.psm()).append('}');
                }
                s.append("]}");
            }
            s.append("],\"layout\":");layout(s,page.layout());s.append('}');
        }
        return s.append("]}").toString();
    }
    public static String export(List<OcrEvidence> pages,List<OcrRoutingDecision> routing) {
        String base=export(pages);StringBuilder s=new StringBuilder(base.substring(0,base.length()-1));s.append(",\"requiresReview\":").append(pages.stream().anyMatch(OcrEvidence::requiresReview)||routing.stream().anyMatch(d->!d.warnings().isEmpty())).append(",\"routing\":[");
        for(int i=0;i<routing.size();i++){if(i>0)s.append(',');var d=routing.get(i);s.append("{\"page\":").append(d.page()).append(",\"parser\":").append(quote(d.parser().name())).append(",\"reason\":").append(quote(d.reason())).append(",\"warnings\":[");for(int w=0;w<d.warnings().size();w++){if(w>0)s.append(',');s.append(quote(d.warnings().get(w)));}s.append("],\"alternatives\":[");for(int a=0;a<d.alternatives().size();a++){if(a>0)s.append(',');var candidate=d.alternatives().get(a);s.append("{\"parser\":").append(quote(candidate.parser().name())).append(",\"rawCsv\":").append(quote(candidate.rawCsv())).append('}');}s.append("]}");}return s.append("]}").toString();
    }
    private static void layout(StringBuilder s,OcrLayout layout) {
        s.append("{\"blocks\":[");
        for(int i=0;i<layout.blocks().size();i++) {
            if(i>0)s.append(',');var b=layout.blocks().get(i);
            s.append("{\"kind\":").append(quote(b.kind().name())).append(",\"role\":").append(quote(b.role())).append(",\"order\":").append(b.readingOrder())
                .append(",\"text\":").append(quote(b.text())).append(",\"box\":");box(s,b.box());s.append(",\"tokens\":").append(b.tokenIndices()).append('}');
        }
        s.append("],\"tables\":[");
        for(int i=0;i<layout.tables().size();i++) {
            if(i>0)s.append(',');var t=layout.tables().get(i);
            s.append("{\"kind\":").append(quote(t.kind().name())).append(",\"rows\":").append(t.rows()).append(",\"columns\":").append(t.columns()).append(",\"box\":");box(s,t.box());s.append(",\"cells\":[");
            for(int j=0;j<t.cells().size();j++) {
                if(j>0)s.append(',');var c=t.cells().get(j);
                s.append("{\"row\":").append(c.row()).append(",\"column\":").append(c.column()).append(",\"rowSpan\":").append(c.rowSpan()).append(",\"columnSpan\":").append(c.columnSpan())
                    .append(",\"text\":").append(quote(c.text())).append(",\"box\":");box(s,c.box());s.append(",\"sourcePolygon\":");polygon(s,c.sourcePolygon());s.append(",\"tokens\":").append(c.tokenIndices()).append('}');
            }s.append("],\"issues\":[");
            for(int j=0;j<t.issues().size();j++){if(j>0)s.append(',');var issue=t.issues().get(j);s.append("{\"row\":").append(issue.row()).append(",\"column\":").append(issue.column()).append(",\"code\":").append(quote(issue.code())).append(",\"message\":").append(quote(issue.message())).append('}');}s.append("]}");
        }s.append("],\"nestedTables\":[");
        for(int i=0;i<layout.nestedTables().size();i++){
            if(i>0)s.append(',');var n=layout.nestedTables().get(i);var t=n.grid();
            s.append("{\"requiresReview\":true,\"parentTable\":");box(s,n.parentTable());s.append(",\"parentCell\":");box(s,n.parentCell());
            s.append(",\"box\":");box(s,t.box());s.append(",\"rows\":").append(t.rows()).append(",\"columns\":").append(t.columns()).append(",\"cells\":[");
            for(int j=0;j<t.cells().size();j++){
                if(j>0)s.append(',');var c=t.cells().get(j);s.append("{\"row\":").append(c.row()).append(",\"column\":").append(c.column()).append(",\"rowSpan\":").append(c.rowSpan()).append(",\"columnSpan\":").append(c.columnSpan()).append(",\"text\":").append(quote(c.text())).append(",\"box\":");box(s,c.box());s.append(",\"sourcePolygon\":");polygon(s,c.sourcePolygon());s.append(",\"tokens\":").append(c.tokenIndices()).append('}');
            }s.append("]}");
        }s.append("]}");
    }
    private static void polygon(StringBuilder s,List<OcrImageOptions.Point> points) {
        s.append('[');for(int i=0;i<points.size();i++){if(i>0)s.append(',');var p=points.get(i);s.append('[').append(p.x()).append(',').append(p.y()).append(']');}s.append(']');
    }
    private static void box(StringBuilder s,OcrEngine.Box b) {
        s.append('[').append(b.x()).append(',').append(b.y()).append(',').append(b.width()).append(',').append(b.height()).append(']');
    }
    static String quote(String value) {
        StringBuilder out=new StringBuilder("\"");
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            switch(c) {
                case '"' -> out.append("\\\""); case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n"); case '\r' -> out.append("\\r"); case '\t' -> out.append("\\t");
                default -> { if(c<32)out.append(String.format("\\u%04x",(int)c));else out.append(c); }
            }
        }
        return out.append('"').toString();
    }
}
