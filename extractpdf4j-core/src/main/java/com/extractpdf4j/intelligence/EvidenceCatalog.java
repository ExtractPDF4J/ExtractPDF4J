package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/**
 * Immutable index of the selected OCR observation set. IDs identify exact
 * evidence, not an assumed physical document identity. Re-recognition that
 * changes the observation set changes the namespace. No filename, vendor
 * name, inferred reading order or field value is part of a token locator.
 */
public final class EvidenceCatalog {
    public record Ref(String observationSetId,int page,int tokenIndex) {
        public Ref {
            Objects.requireNonNull(observationSetId);
            if(!observationSetId.matches("[a-f0-9]{64}")||page<1||tokenIndex<0)
                throw new IllegalArgumentException("Invalid evidence reference");
        }
        public String id(){return observationSetId+":"+page+":"+tokenIndex;}
    }
    public record PageInfo(int page,double dpi,String engine,List<String> preparation) {
        public PageInfo {preparation=List.copyOf(preparation);}
    }
    public record Entry(Ref ref,String rawText,Box sourceBox,List<OcrImageOptions.Point> sourcePolygon,
                        Box analysisBox,String engine,String method,double confidence,
                        ConfidenceScope confidenceScope,Granularity granularity,OcrEvidence.Status status,
                        String reason,List<OcrEvidence.Observation> alternatives) {
        public Entry {
            Objects.requireNonNull(ref);Objects.requireNonNull(rawText);Objects.requireNonNull(sourceBox);
            Objects.requireNonNull(engine);Objects.requireNonNull(method);Objects.requireNonNull(confidenceScope);
            Objects.requireNonNull(granularity);Objects.requireNonNull(status);Objects.requireNonNull(reason);
            if(!Double.isFinite(confidence)||(confidence!=-1&&(confidence<0||confidence>100)))
                throw new IllegalArgumentException("Invalid confidence");
            sourcePolygon=List.copyOf(sourcePolygon);alternatives=List.copyOf(alternatives);
            if(!sourcePolygon.isEmpty()&&sourcePolygon.size()!=4)
                throw new IllegalArgumentException("Invalid source polygon");
        }
    }
    public record Issue(int page,int tokenIndex,String reason) {}
    private final String id;
    private final Map<Ref,Entry> entries;
    private final Map<Integer,PageInfo> pages;
    private final List<Issue> issues;
    private EvidenceCatalog(String id,Map<Ref,Entry> entries,Map<Integer,PageInfo> pages,List<Issue> issues){
        this.id=id;this.entries=Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        this.pages=Collections.unmodifiableMap(new LinkedHashMap<>(pages));this.issues=List.copyOf(issues);
    }
    public String observationSetId(){return id;}
    public Map<Ref,Entry> entries(){return entries;}
    public Map<Integer,PageInfo> pages(){return pages;}
    public List<Issue> issues(){return issues;}
    public Optional<Entry> get(Ref ref){return Optional.ofNullable(entries.get(ref));}
    public Optional<Entry> get(int page,int tokenIndex){
        if(page<1||tokenIndex<0)return Optional.empty();
        return get(new Ref(id,page,tokenIndex));
    }

    public static EvidenceCatalog from(OcrDocument document){
        Objects.requireNonNull(document);
        // Sort only the fingerprint/index; the original document retains its
        // original page sequence. Duplicate page IDs cannot be resolved safely.
        var ordered=document.pages().stream().sorted(Comparator.comparingInt(OcrDocument.Page::number)).toList();
        var pages=new LinkedHashMap<Integer,PageInfo>();var issues=new ArrayList<Issue>();
        for(var p:ordered){
            var e=p.evidence();
            if(p.number()<1||e.page()!=p.number()||pages.containsKey(p.number()))
                throw new IllegalArgumentException("Inconsistent or duplicate evidence page");
            if(!Double.isFinite(e.dpi())||e.dpi()<=0||e.engine()==null||e.engine().isBlank())
                throw new IllegalArgumentException("Invalid evidence page metadata");
            pages.put(p.number(),new PageInfo(p.number(),e.dpi(),e.engine(),p.preparation()));
        }
        String id=fingerprint(ordered);
        var entries=new LinkedHashMap<Ref,Entry>();
        for(var p:ordered){
            var e=p.evidence();
            for(int i=0;i<e.fields().size();i++){
                var f=e.fields().get(i);
                try{
                    var ref=new Ref(id,p.number(),i);
                    var entry=new Entry(ref,f.rawText(),f.sourceBox(),f.sourcePolygon(),
                            e.analysisBoxes().isEmpty()?null:e.analysisBoxes().get(i),e.engine(),f.reason()!=null&&f.reason().startsWith("Observed caret from two source-pixel threshold profiles;")?"visual_caret_profile":
                            f.reason()!=null&&f.reason().startsWith("Exact rendered word and independently positioned PDF text agree;")?"native_word_consensus":
                            f.reason()!=null&&f.reason().startsWith("Two nested-cell source crops")?"nested_cell_crop_consensus":"ocr_observation",
                            f.confidence(),f.confidenceScope(),f.granularity(),f.status(),
                            f.reason()==null?"":f.reason(),f.observations());
                    entries.put(ref,entry);
                }catch(IllegalArgumentException|NullPointerException ex){
                    issues.add(new Issue(p.number(),i,"Malformed source observation; not addressable as evidence"));
                }
            }
        }
        return new EvidenceCatalog(id,entries,pages,issues);
    }
    private static String fingerprint(List<OcrDocument.Page> pages){
        try{
            var md=MessageDigest.getInstance("SHA-256");
            try(var out=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),md))){
                string(out,"extractpdf4j-selected-observations-v1");out.writeInt(pages.size());
                for(var p:pages){
                    var e=p.evidence();
                    out.writeInt(p.number());out.writeDouble(e.dpi());string(out,e.engine());
                    out.writeInt(e.fields().size());
                    for(int i=0;i<e.fields().size();i++){
                        var f=e.fields().get(i);
                        string(out,f.rawText());box(out,f.sourceBox());out.writeDouble(f.confidence());
                        string(out,f.status()==null?null:f.status().name());string(out,f.reason());
                        string(out,f.confidenceScope()==null?null:f.confidenceScope().name());
                        string(out,f.granularity()==null?null:f.granularity().name());
                        out.writeInt(f.sourcePolygon().size());
                        for(var point:f.sourcePolygon()){out.writeDouble(point.x());out.writeDouble(point.y());}
                        box(out,e.analysisBoxes().isEmpty()?null:e.analysisBoxes().get(i));
                        out.writeInt(f.observations().size());
                        for(var a:f.observations()){
                            string(out,a.engine());string(out,a.text());out.writeDouble(a.confidence());
                            out.writeInt(a.psm());string(out,a.confidenceScope()==null?null:a.confidenceScope().name());
                        }
                    }
                }
            }
            return HexFormat.of().formatHex(md.digest());
        }catch(IOException|NoSuchAlgorithmException ex){throw new IllegalStateException("Unable to fingerprint evidence",ex);}
    }
    private static void string(DataOutputStream out,String s)throws IOException{
        if(s==null){out.writeInt(-1);return;}byte[] b=s.getBytes(StandardCharsets.UTF_8);out.writeInt(b.length);out.write(b);
    }
    private static void box(DataOutputStream out,Box b)throws IOException{
        out.writeBoolean(b!=null);if(b!=null){out.writeDouble(b.x());out.writeDouble(b.y());out.writeDouble(b.width());out.writeDouble(b.height());}
    }
}
