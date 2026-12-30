package com.extractpdf4j.ocr;

import java.util.List;
import static com.extractpdf4j.ocr.OcrEvidenceJson.quote;

/** Versioned document response. The evidence contains layout/table geometry and raw OCR tokens. */
public final class OcrDocumentJson {
    private OcrDocumentJson() {}
    private static String observed(OcrDocument.Page page,List<Integer> indices){
        return String.join(" ",indices.stream().filter(i->i>=0&&i<page.evidence().fields().size())
                .map(i->page.evidence().fields().get(i).rawText()).toList());
    }
    public static String export(OcrDocument document) {return export(document,null);}
    public static String export(OcrDocument document,OcrConfidenceProfile profile) {
        StringBuilder out=new StringBuilder("{\"schemaVersion\":1,\"mode\":\"OCR\",\"documentType\":")
                .append(quote(document.documentType().name())).append(",\"requiresReview\":").append(document.requiresReview())
                .append(",\"text\":").append(quote(document.text())).append(",\"pages\":[");
        for(int i=0;i<document.pages().size();i++) {
            if(i>0)out.append(',');
            var p=document.pages().get(i);
            out.append("{\"page\":").append(p.number()).append(",\"documentType\":").append(quote(p.classification().type().name()))
                    .append(",\"requiresReview\":").append(p.requiresReview()).append(",\"classificationSignals\":[");
            strings(out,p.classification().signals());out.append("],\"preparation\":[");strings(out,p.preparation());out.append("],\"text\":").append(quote(p.text())).append(",\"fields\":[");
            for(int j=0;j<p.fields().size();j++) {
                if(j>0)out.append(',');
                var f=p.fields().get(j);var b=f.sourceBox();
                out.append("{\"key\":").append(quote(f.key())).append(",\"label\":").append(quote(f.label())).append(",\"value\":")
                    .append(quote(f.value())).append(",\"sourceBox\":[").append(b.x()).append(',').append(b.y()).append(',').append(b.width()).append(',').append(b.height())
                    .append("],\"tokenIndices\":").append(f.tokenIndices()).append(",\"minimumOcrConfidence\":").append(f.minimumOcrConfidence())
                    .append(",\"requiresReview\":").append(f.requiresReview()).append(",\"association\":").append(quote(f.association()))
                    .append(",\"page\":").append(p.number()).append(",\"observedSourceText\":")
                    .append(quote(observed(p,f.tokenIndices()))).append(",\"normalizedValue\":").append(quote(f.value()));
                if(profile!=null)profile.estimate(p,f).ifPresent(e->out.append(",\"empiricalCalibration\":{\"profileId\":").append(quote(e.profileId()))
                        .append(",\"engineVersion\":").append(quote(e.engineVersion())).append(",\"domain\":").append(quote(e.domain()))
                        .append(",\"accuracy\":").append(e.empiricalAccuracy()).append(",\"lower95\":").append(e.lower95()).append(",\"upper95\":").append(e.upper95())
                        .append(",\"samples\":").append(e.samples()).append('}'));
                out.append('}');
            }
            out.append("],\"validations\":[");
            for(int j=0;j<p.validations().size();j++) {
                if(j>0)out.append(',');
                var v=p.validations().get(j);
                out.append("{\"code\":").append(quote(v.code())).append(",\"status\":").append(quote(v.status().name()))
                    .append(",\"message\":").append(quote(v.message())).append(",\"tokenIndices\":").append(v.tokenIndices()).append('}');
            }
            out.append("],\"artifacts\":[");
            for(int j=0;j<p.artifacts().size();j++) {
                if(j>0)out.append(',');var a=p.artifacts().get(j);
                out.append("{\"kind\":").append(quote(a.kind().name())).append(",\"subtype\":").append(quote(a.subtype()))
                        .append(",\"value\":").append(quote(a.value())).append(",\"sourceBox\":");box(out,a.sourceBox());
                out.append(",\"landmarks\":[");
                for(int q=0;q<a.landmarks().size();q++){if(q>0)out.append(',');var point=a.landmarks().get(q);out.append('[').append(point.x()).append(',').append(point.y()).append(']');}
                out.append("],\"labelTokenIndices\":").append(a.labelTokenIndices()).append(",\"requiresReview\":").append(a.requiresReview()).append('}');
            }
            out.append("],\"entities\":[");
            var entities=p.entities();
            for(int j=0;j<entities.size();j++){
                if(j>0)out.append(',');var entity=entities.get(j);
                out.append("{\"kind\":").append(quote(entity.kind().name())).append(",\"observedText\":").append(quote(entity.observedText())).append(",\"sourceBox\":");box(out,entity.sourceBox());
                out.append(",\"tokenIndices\":").append(entity.tokenIndices()).append(",\"validation\":").append(quote(entity.validation())).append(",\"requiresReview\":true}");
            }
            out.append("],\"records\":[");
            var records=p.records();
            for(int j=0;j<records.size();j++) {
                if(j>0)out.append(',');var record=records.get(j);
                out.append("{\"kind\":").append(quote(record.kind().name())).append(",\"tableIndex\":").append(record.tableIndex())
                    .append(",\"rowIndex\":").append(record.rowIndex()).append(",\"requiresReview\":").append(record.requiresReview()).append(",\"values\":{");
                int k=0;for(var e:record.values().entrySet()){
                    if(k++>0)out.append(',');
                    var value=e.getValue();
                    out.append(quote(e.getKey())).append(":{\"text\":").append(quote(value.text())).append(",\"sourceBox\":");
                    box(out,value.sourceBox());
                    var tokenIds=value.tokenIndices();
                    double confidence=tokenIds.stream().filter(id->id>=0&&id<p.evidence().fields().size())
                            .mapToDouble(id->p.evidence().fields().get(id).confidence()).min().orElse(-1);
                    boolean uncertain=record.requiresReview()||tokenIds.isEmpty()||tokenIds.stream().anyMatch(id->
                            id<0||id>=p.evidence().fields().size()||p.evidence().fields().get(id).status()==OcrEvidence.Status.REVIEW_REQUIRED);
                    out.append(",\"tokenIndices\":").append(tokenIds)
                            .append(",\"observedText\":").append(quote(observed(p,tokenIds)))
                            .append(",\"normalizedValue\":").append(quote(value.text().strip()))
                            .append(",\"page\":").append(p.number())
                            .append(",\"minimumOcrConfidence\":").append(confidence)
                            .append(",\"requiresReview\":").append(uncertain)
                            .append(",\"provenance\":").append(quote(record.tableIndex()>=0?"table_cell":
                                    record.kind()==OcrSemanticRecords.Kind.MEDICATION?"explicit_label_group":"spatial_line_item"))
                            .append('}');
                }
                out.append("},\"validations\":[");for(int k2=0;k2<record.validations().size();k2++){if(k2>0)out.append(',');validation(out,record.validations().get(k2));}
                out.append("]}");
            }
            out.append("],\"recoveryAttempts\":[");
            for(int j=0;j<p.recoveryAttempts().size();j++){
                if(j>0)out.append(',');var attempt=p.recoveryAttempts().get(j);
                out.append("{\"strategy\":").append(quote(attempt.strategy())).append(",\"selected\":").append(attempt.selected())
                    .append(",\"documentType\":").append(quote(attempt.classification().type().name())).append(",\"fields\":[");
                for(int k=0;k<attempt.fields().size();k++){
                    if(k>0)out.append(',');var f=attempt.fields().get(k);
                    out.append("{\"key\":").append(quote(f.key())).append(",\"value\":").append(quote(f.value())).append(",\"sourceBox\":");box(out,f.sourceBox());
                    out.append(",\"tokenIndices\":").append(f.tokenIndices()).append(",\"requiresReview\":true}");
                }
                out.append("],\"evidence\":").append(OcrEvidenceJson.export(List.of(attempt.evidence()))).append('}');
            }
            out.append(']');
            if(p.mrzRetry()!=null) {
                var retry=p.mrzRetry();out.append(",\"mrzRetry\":{\"checksumVerified\":").append(retry.checksumVerified()).append(",\"sourceRegion\":");box(out,retry.sourceRegion());
                out.append(",\"fields\":[");
                for(int j=0;j<retry.fields().size();j++){if(j>0)out.append(',');var f=retry.fields().get(j);out.append("{\"key\":").append(quote(f.key())).append(",\"value\":").append(quote(f.value())).append(",\"sourceBox\":");box(out,f.sourceBox());out.append(",\"tokenIndices\":").append(f.tokenIndices()).append(",\"requiresReview\":true}");}
                out.append("],\"validations\":[");for(int j=0;j<retry.validations().size();j++){if(j>0)out.append(',');validation(out,retry.validations().get(j));}
                out.append("],\"evidence\":").append(OcrEvidenceJson.export(List.of(retry.evidence()))).append('}');
            }
            out.append('}');
        }
        out.append("],\"tableSequences\":[");
        var sequences=document.tableSequences();
        for(int j=0;j<sequences.size();j++) {
            if(j>0)out.append(',');var seq=sequences.get(j);
            out.append("{\"requiresReview\":true,\"sourceTables\":[");
            for(int k=0;k<seq.sourceTables().size();k++){if(k>0)out.append(',');var ref=seq.sourceTables().get(k);out.append("{\"page\":").append(ref.page()).append(",\"tableIndex\":").append(ref.tableIndex()).append('}');}
            out.append("],\"rows\":[");for(int k=0;k<seq.rows().size();k++){if(k>0)out.append(',');var row=seq.rows().get(k);out.append("{\"page\":").append(row.page()).append(",\"tableIndex\":").append(row.tableIndex()).append(",\"rowIndex\":").append(row.rowIndex()).append(",\"cells\":[");strings(out,row.cells());out.append("]}");}out.append("]}");
        }
        out.append("],\"repeatedMarginCandidates\":[");
        var zones=document.repeatedMarginCandidates();
        for(int j=0;j<zones.size();j++){
            if(j>0)out.append(',');var zone=zones.get(j);
            out.append("{\"kind\":").append(quote(zone.kind().name())).append(",\"requiresReview\":true,\"occurrences\":[");
            for(int k=0;k<zone.occurrences().size();k++){
                if(k>0)out.append(',');var o=zone.occurrences().get(k);
                out.append("{\"page\":").append(o.page()).append(",\"text\":").append(quote(o.observedText())).append(",\"sourceBox\":");box(out,o.sourceBox());
                out.append(",\"tokenIndices\":").append(o.tokenIndices()).append('}');
            }
            out.append("]}");
        }
        out.append("],\"crossPageIssues\":[");
        var issues=document.crossPageIssues();
        for(int j=0;j<issues.size();j++){if(j>0)out.append(',');var issue=issues.get(j);out.append("{\"code\":").append(quote(issue.code())).append(",\"message\":").append(quote(issue.message())).append(",\"sources\":[");
            for(int k=0;k<issue.sources().size();k++){if(k>0)out.append(',');var source=issue.sources().get(k);out.append("{\"page\":").append(source.page()).append(",\"key\":").append(quote(source.key())).append(",\"tokenIndices\":").append(source.tokenIndices()).append('}');}out.append("]}");}
        out.append("],\"schemaIssues\":[");
        var schema=document.schemaIssues();
        for(int j=0;j<schema.size();j++){if(j>0)out.append(',');var issue=schema.get(j);out.append("{\"code\":").append(quote(issue.code())).append(",\"message\":").append(quote(issue.message())).append(",\"sources\":[");
            for(int k=0;k<issue.sources().size();k++){if(k>0)out.append(',');var source=issue.sources().get(k);out.append("{\"page\":").append(source.page()).append(",\"key\":").append(quote(source.key())).append(",\"tokenIndices\":").append(source.tokenIndices()).append('}');}out.append("]}");}
        out.append("],\"structureLinks\":[");
        var links=document.structureLinks();
        for(int i=0;i<links.size();i++){
            if(i>0)out.append(',');var link=links.get(i);out.append("{\"kind\":").append(quote(link.kind().name())).append(",\"requiresReview\":true,\"from\":");ref(out,link.from());out.append(",\"to\":");ref(out,link.to());out.append('}');
        }
        out.append("],\"evidence\":").append(OcrEvidenceJson.export(document.pages().stream().map(OcrDocument.Page::evidence).toList()));
        return out.append('}').toString();
    }
    private static void ref(StringBuilder out,OcrStructureGraph.Ref r){out.append("{\"page\":").append(r.page()).append(",\"source\":").append(quote(r.source().name())).append(",\"index\":").append(r.index()).append('}');}
    private static void box(StringBuilder out,OcrEngine.Box b) {out.append('[').append(b.x()).append(',').append(b.y()).append(',').append(b.width()).append(',').append(b.height()).append(']');}
    private static void validation(StringBuilder out,OcrDocument.Validation v) {out.append("{\"code\":").append(quote(v.code())).append(",\"status\":").append(quote(v.status().name())).append(",\"message\":").append(quote(v.message())).append(",\"tokenIndices\":").append(v.tokenIndices()).append('}');}
    private static void strings(StringBuilder out,List<String> values) {
        for(int i=0;i<values.size();i++){if(i>0)out.append(',');out.append(quote(values.get(i)));}
    }
}

