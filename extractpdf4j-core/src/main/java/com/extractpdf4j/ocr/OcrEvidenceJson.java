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
                        .append(",\"status\":").append(quote(f.status().name())).append(",\"reason\":").append(quote(f.reason()))
                        .append(",\"sourceBox\":");box(s,f.sourceBox());s.append(",\"observations\":[");
                for(int j=0;j<f.observations().size();j++) {
                    if(j>0)s.append(',');var o=f.observations().get(j);
                    s.append("{\"engine\":").append(quote(o.engine())).append(",\"text\":").append(quote(o.text()))
                            .append(",\"confidence\":").append(o.confidence()).append(",\"psm\":").append(o.psm()).append('}');
                }
                s.append("]}");
            }
            s.append("]}");
        }
        return s.append("]}").toString();
    }
    private static void box(StringBuilder s,OcrEngine.Box b) {
        s.append('[').append(b.x()).append(',').append(b.y()).append(',').append(b.width()).append(',').append(b.height()).append(']');
    }
    private static String quote(String value) {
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
