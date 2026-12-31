package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;

/** Source-labelled attributes for vocabulary the library has never seen.
 * Their literal labels are the schema; no canonical business meaning is inferred.
 * Require repeated two-column form structure and an explicit delimiter. */
public final class SemanticOpenSchema {
    private SemanticOpenSchema(){}
    public record Attribute(String id,int page,IntelligenceValue.Observed label,IntelligenceValue.Observed value){}
    static List<Attribute> infer(DocumentIntelligenceResult p){
        var out=new ArrayList<Attribute>();
        for(var page:p.legacyDocument().pages()){
            if(SpatialSemanticAssociations.provisional(page)||page.evidence().fields().size()>4000)continue;
            var tableTokens=new HashSet<Integer>();
            page.evidence().layout().tables().forEach(t->t.cells().forEach(c->tableTokens.addAll(c.tokenIndices())));
            var words=p.evidence().entries().values().stream().filter(e->e.ref().page()==page.number()&&!tableTokens.contains(e.ref().tokenIndex())&&
                    !SpatialSemanticAssociations.localOrientation(page,List.of(e.ref().tokenIndex()))).sorted(Comparator.comparingDouble(e->SemanticTables.cy(frame(e)))).toList();
            var lines=new ArrayList<List<EvidenceCatalog.Entry>>();
            for(var e:words){
                var line=lines.isEmpty()?null:lines.get(lines.size()-1);
                if(line==null||Math.abs(SemanticTables.cy(frame(e))-SemanticTables.cy(frame(line.get(0))))>.55*Math.min(frame(e).height(),frame(line.get(0)).height())){line=new ArrayList<>();lines.add(line);}line.add(e);
            }
            var candidates=new ArrayList<Attribute>();
            for(var line:lines){
                line.sort(Comparator.comparingDouble(e->frame(e).x()));
                if(line.size()<2||line.size()>16||line.stream().anyMatch(e->!SemanticTables.reliable(e)))continue;
                int delimiter=-1;
                for(int i=0;i<line.size();i++)if(line.get(i).rawText().endsWith(":")){if(delimiter!=-1){delimiter=-2;break;}delimiter=i;}
                if(delimiter<0||delimiter>4||delimiter==line.size()-1)continue;
                var labels=line.subList(0,delimiter+1);var values=line.subList(delimiter+1,line.size());
                String label=raw(labels);String cleaned=label.substring(0,label.length()-1).strip();
                if(!cleaned.matches("[\\p{L}][\\p{L}\\p{M}\\p{N} /_-]{1,63}")||OcrDocumentAnalyzer.canonicalDefaultAlias(cleaned).isPresent())continue;
                if(values.stream().anyMatch(e->e.rawText().endsWith(":")))continue;
                Box lb=frameBox(labels),vb=frameBox(values);
                double h=Math.min(lb.height(),vb.height()),gap=vb.x()-lb.x()-lb.width();
                if(h<=0||gap<1.5*h||gap>64*h||Math.abs(SemanticTables.cy(lb)-SemanticTables.cy(vb))>.45*h)continue;
                var l=resolve(p,page,labels,label);var v=resolve(p,page,values,raw(values));
                if(l!=null&&v!=null)candidates.add(new Attribute(DocumentGraph.pageId(p.evidence(),page.number())+"/open-attribute/"+candidates.size(),page.number(),l,v));
            }
            for(var a:candidates){
                // Repeated labels can mean different sections: preserve them
                // unresolved rather than arbitrarily merging canonical values.
                if(candidates.stream().filter(b->b.label().observedText().equalsIgnoreCase(a.label().observedText())).count()!=1)continue;
                Box l=frameBox(a.label().source()),v=frameBox(a.value().source());
                if(candidates.stream().anyMatch(b->a!=b&&!a.label().observedText().equalsIgnoreCase(b.label().observedText())&&
                    Math.abs(frameBox(b.label().source()).x()-l.x())<=l.height()&&
                    (Math.abs(frameBox(b.value().source()).x()-v.x())<=v.height()||
                     Math.abs(frameBox(b.value().source()).x()+frameBox(b.value().source()).width()-v.x()-v.width())<=v.height())))out.add(a);
            }
        }
        return List.copyOf(out);
    }
    private static IntelligenceValue.Observed resolve(DocumentIntelligenceResult p,OcrDocument.Page page,List<EvidenceCatalog.Entry> entries,String text){
        var v=IntelligenceValue.resolveCorroborated(p.evidence(),page.number(),entries.stream().map(e->e.ref().tokenIndex()).toList(),
            SemanticTables.union(entries.stream().map(EvidenceCatalog.Entry::sourceBox).toList()),text,"semantic_open_schema_explicit_label",ValueNormalization.Type.TEXT,false);
        return v instanceof IntelligenceValue.Observed o?o:null;
    }
    private static String raw(List<EvidenceCatalog.Entry> e){return String.join(" ",e.stream().map(EvidenceCatalog.Entry::rawText).toList());}
    private static Box frame(EvidenceCatalog.Entry e){return e.analysisBox()==null?e.sourceBox():e.analysisBox();}
    private static Box frameBox(List<EvidenceCatalog.Entry> e){return SemanticTables.union(e.stream().map(SemanticOpenSchema::frame).toList());}
}
