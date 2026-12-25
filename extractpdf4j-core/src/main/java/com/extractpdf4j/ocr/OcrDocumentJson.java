package com.extractpdf4j.ocr;

import java.util.List;
import static com.extractpdf4j.ocr.OcrEvidenceJson.quote;

/** Versioned document response. The evidence contains layout/table geometry and raw OCR tokens. */
public final class OcrDocumentJson {
    private OcrDocumentJson() {}
    public static String export(OcrDocument document) {
        StringBuilder out=new StringBuilder("{\"schemaVersion\":1,\"mode\":\"OCR\",\"documentType\":")
                .append(quote(document.documentType().name())).append(",\"requiresReview\":").append(document.requiresReview())
                .append(",\"text\":").append(quote(document.text())).append(",\"pages\":[");
        for(int i=0;i<document.pages().size();i++) {
            if(i>0)out.append(',');
            var p=document.pages().get(i);
            out.append("{\"page\":").append(p.number()).append(",\"documentType\":").append(quote(p.classification().type().name()))
                    .append(",\"requiresReview\":").append(p.requiresReview()).append(",\"classificationSignals\":[");
            strings(out,p.classification().signals());out.append("],\"text\":").append(quote(p.text())).append(",\"fields\":[");
            for(int j=0;j<p.fields().size();j++) {
                if(j>0)out.append(',');
                var f=p.fields().get(j);var b=f.sourceBox();
                out.append("{\"key\":").append(quote(f.key())).append(",\"label\":").append(quote(f.label())).append(",\"value\":")
                    .append(quote(f.value())).append(",\"sourceBox\":[").append(b.x()).append(',').append(b.y()).append(',').append(b.width()).append(',').append(b.height())
                    .append("],\"tokenIndices\":").append(f.tokenIndices()).append(",\"minimumOcrConfidence\":").append(f.minimumOcrConfidence())
                    .append(",\"requiresReview\":").append(f.requiresReview()).append(",\"association\":").append(quote(f.association())).append('}');
            }
            out.append("],\"validations\":[");
            for(int j=0;j<p.validations().size();j++) {
                if(j>0)out.append(',');
                var v=p.validations().get(j);
                out.append("{\"code\":").append(quote(v.code())).append(",\"status\":").append(quote(v.status().name()))
                    .append(",\"message\":").append(quote(v.message())).append(",\"tokenIndices\":").append(v.tokenIndices()).append('}');
            }
            out.append("]}");
        }
        out.append("],\"evidence\":").append(OcrEvidenceJson.export(document.pages().stream().map(OcrDocument.Page::evidence).toList()));
        return out.append('}').toString();
    }
    private static void strings(StringBuilder out,List<String> values) {
        for(int i=0;i<values.size();i++){if(i>0)out.append(',');out.append(quote(values.get(i)));}
    }
}
