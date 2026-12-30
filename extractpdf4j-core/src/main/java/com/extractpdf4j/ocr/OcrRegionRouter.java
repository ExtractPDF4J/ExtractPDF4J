package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/**
 * Region-level provider selection on bounded weak/uncovered ink crops.
 * Provider ranking is operator policy, never a comparison of uncalibrated
 * confidence scores. Competing observations stay auditable and review-only.
 */
public final class OcrRegionRouter {
    public enum RegionKind { WEAK_PRINTED, HANDWRITING, UNKNOWN_INK, MIXED, TABLE, DEGRADED }
    public record Route(OcrEngine engine,Content content,int psm) {
        public Route {
            Objects.requireNonNull(engine);Objects.requireNonNull(content);
            if(!engine.supportedContent().contains(content)||psm<0||psm>13)throw new IllegalArgumentException("Incompatible region route");
        }
    }
    @FunctionalInterface public interface Classifier {
        RegionKind classify(BufferedImage crop,Box sourceBox,List<OcrEvidence.Field> overlapping,Content pageContent);
    }
    private final Map<RegionKind,List<Route>> routes;
    private final Classifier classifier;
    private final int maxRegions;
    public OcrRegionRouter(Map<RegionKind,List<Route>> routes,Classifier classifier,int maxRegions){
        if(maxRegions<1||maxRegions>6)throw new IllegalArgumentException("Region routing budget must be 1..6");
        var copy=new EnumMap<RegionKind,List<Route>>(RegionKind.class);
        routes.forEach((kind,choices)->{if(choices.size()>3)throw new IllegalArgumentException("At most three ranked routes");copy.put(kind,List.copyOf(choices));});
        this.routes=Map.copyOf(copy);this.classifier=Objects.requireNonNull(classifier);this.maxRegions=maxRegions;
    }
    /** A conservative initial policy; callers may inject validated classifiers/rankings. */
    public static RegionKind conservative(BufferedImage crop,Box box,List<OcrEvidence.Field> overlap,Content content){
        if(content==Content.HANDWRITTEN)return RegionKind.HANDWRITING;
        if(overlap.stream().anyMatch(f->f.granularity()==Granularity.LINE&&f.observations().stream().anyMatch(o->o.engine().equals("trocr"))))
            return RegionKind.HANDWRITING;
        if(overlap.isEmpty())return RegionKind.UNKNOWN_INK;
        if(content==Content.MIXED)return RegionKind.MIXED;
        return RegionKind.WEAK_PRINTED;
    }
    public static OcrRegionRouter configured(){
        var printed=new Route(new TesseractOcrEngine(),Content.PRINTED,7);
        var mixed=new Route(new PaddleOcrEngine(true),Content.MIXED,6);
        var htr=new ArrayList<Route>();
        if(TrocrOcrEngine.provisioned())htr.add(new Route(new TrocrOcrEngine(),Content.HANDWRITTEN,7));
        htr.add(new Route(new PaddleOcrEngine(true),Content.HANDWRITTEN,6));
        var ambiguous=new ArrayList<Route>();ambiguous.add(mixed);
        if(TrocrOcrEngine.provisioned())ambiguous.add(new Route(new TrocrOcrEngine(),Content.HANDWRITTEN,7));
        ambiguous.add(printed);
        if(Boolean.getBoolean("extractpdf4j.ocr.ensemble"))Collections.rotate(ambiguous,1);
        Classifier classifier=OcrRegionRouter::conservative;
        String model=System.getProperty("extractpdf4j.routing.model","");
        if(!model.isBlank())try{classifier=OcrLearnedRegionClassifier.load(java.nio.file.Path.of(model));}
        catch(IOException ex){throw new IllegalArgumentException("Cannot load local learned OCR region model",ex);}
        return new OcrRegionRouter(Map.of(RegionKind.WEAK_PRINTED,List.of(printed,mixed),
                RegionKind.UNKNOWN_INK,ambiguous,RegionKind.MIXED,ambiguous,
                RegionKind.HANDWRITING,htr,
                RegionKind.TABLE,List.of(new Route(new TesseractOcrEngine(),Content.PRINTED,6),mixed),
                RegionKind.DEGRADED,ambiguous),classifier,6);
    }
    public OcrDocument.Page recover(BufferedImage source,double dpi,OcrDocument.Page baseline,
                    Content content,String language,OcrDocumentAnalyzer analyzer,OcrPageRecovery.Checkpoint checkpoint)throws IOException{
        var attempts=new ArrayList<>(baseline.recoveryAttempts());
        var notes=new ArrayList<>(baseline.preparation());
        var tokens=new ArrayList<>(baseline.evidence().fields());
        var blocks=new ArrayList<>(baseline.evidence().layout().blocks());
        // Ensure tokens remain represented even if an injected layout returned no blocks.
        Set<Integer> represented=new HashSet<>();
        blocks.forEach(b->represented.addAll(b.tokenIndices()));
        for(int i=0;i<tokens.size();i++)if(!represented.contains(i)){
            var f=tokens.get(i);blocks.add(new OcrLayout.Block(OcrLayout.Kind.TEXT,f.sourceBox(),f.rawText(),List.of(i),blocks.size()));
        }
        double scale=72/dpi;int recovered=0,attempted=0;
        for(var c:OcrRegionRecovery.candidates(source,dpi,baseline.evidence())){
            if(attempted++>=maxRegions)break;
            checkpoint.run();
            Box region=new Box(c.x()*scale,c.y()*scale,c.w()*scale,c.h()*scale);
            var overlapping=tokens.stream().filter(f->overlap(f.sourceBox(),region)>0).toList();
            BufferedImage crop=source.getSubimage(c.x(),c.y(),c.w(),c.h());
            RegionKind kind=Objects.requireNonNull(classifier.classify(crop,region,overlapping,content));
            if(Boolean.getBoolean("extractpdf4j.ocr.ensemble")) {
                var choices=routes.getOrDefault(kind,List.of());
                var candidate=RegionConsensus.read(choices,crop,region,baseline.number(),dpi,
                        language,analyzer,checkpoint,attempts,notes);
                if(candidate!=null) {
                    // Reject a whole overlapping region rather than splicing fragments into a value.
                    var fields=candidate.evidence().fields();
                    boolean disjoint=fields.stream().noneMatch(f->tokens.stream()
                            .anyMatch(t->overlap(t.sourceBox(),f.sourceBox())>0));
                    if(disjoint && tokens.size()+fields.size()<=20_000) {
                        List<Integer> ids=new ArrayList<>();
                        for(var field:fields) {
                            ids.add(tokens.size());
                            tokens.add(field);
                            recovered++;
                        }
                        String text=String.join(" ",fields.stream().map(OcrEvidence.Field::rawText).toList());
                        blocks.add(new OcrLayout.Block(OcrLayout.Kind.TEXT,bounds(ids,tokens),text,ids,blocks.size()));
                        int index=attempts.size()-1;
                        while(attempts.get(index)!=candidate)index--;
                        attempts.set(index,new OcrPageRecovery.Attempt(candidate.strategy(),true,candidate.evidence(),
                                candidate.fields(),candidate.classification()));
                    }
                }
                continue;
            }
            boolean observed=false;
            for(var route:routes.getOrDefault(kind,List.of())){
                // A TrOCR line model is not a page recognizer. Ambiguous
                // wide, short crops may receive an independent HTR candidate;
                // preserve both readings instead of ranking unlike scores.
                if(route.engine().id().equals("trocr")&&route.psm()==7&&crop.getWidth()<2.5*crop.getHeight())continue;
                if(observed&&!route.engine().id().equals("trocr"))continue;
                checkpoint.run();
                try{
                    var opts=new OcrOptions(false,false,false,75,0,7,2_000_000,route.content());
                    var cropEvidence=new OcrPipeline(route.engine(),List.of(),opts,new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false)
                        .recognize(crop,baseline.number(),dpi,language,route.psm()).evidence();
                    if(cropEvidence.fields().isEmpty())continue;
                    var moved=new ArrayList<OcrEvidence.Field>();List<Integer> newIds=new ArrayList<>();
                    for(var f:cropEvidence.fields()){
                        Box b=f.sourceBox(),mapped=new Box(b.x()+region.x(),b.y()+region.y(),b.width(),b.height());
                        var polygon=f.sourcePolygon().stream().map(pt->new OcrImageOptions.Point(pt.x()+region.x(),pt.y()+region.y())).toList();
                        var observation=new OcrEvidence.Field(f.rawText(),mapped,f.confidence(),OcrEvidence.Status.REVIEW_REQUIRED,
                            f.observations(),"Routed "+kind+" crop; independently review source",f.confidenceScope(),f.granularity(),polygon);
                        moved.add(observation);
                        // Never automatically overwrite an overlapping amount/name/dose.
                        // A disjoint real observation may augment the page, still review-only.
                        if(!f.rawText().isBlank()&&tokens.stream().noneMatch(t->overlap(t.sourceBox(),mapped)>0)){
                            newIds.add(tokens.size());tokens.add(observation);recovered++;
                        }
                    }
                    var translated=new OcrEvidence(baseline.number(),dpi,route.engine().id(),moved,List.of(),List.of("Region-routed observation; source review required"));
                    var candidate=analyzer.analyze(translated);
                    attempts.add(new OcrPageRecovery.Attempt("ROUTED_"+kind+"_"+route.engine().id(),!newIds.isEmpty(),
                            candidate.evidence(),candidate.fields(),candidate.classification()));
                    if(!newIds.isEmpty()){
                        Box b=bounds(newIds,tokens);String text=String.join(" ",newIds.stream().map(i->tokens.get(i).rawText()).toList());
                        blocks.add(new OcrLayout.Block(OcrLayout.Kind.TEXT,b,text,newIds,blocks.size()));
                    }
                    observed=true;
                    if(kind!=RegionKind.MIXED&&kind!=RegionKind.UNKNOWN_INK)break;
                }catch(IOException e){
                    if(Thread.currentThread().isInterrupted())throw e;
                    notes.add("Region route "+route.engine().id()+" unavailable; retained primary evidence");
                }
            }
        }
        if(recovered==0)return baseline.withRecovery(attempts).withPreparation(notes);
        var proxy=blocks.stream().map(b->new Word(b.text(),-1,b.box(),0,0,0,0)).toList();
        double[] heights=tokens.stream().mapToDouble(t->t.sourceBox().height()).filter(h->h>0).sorted().toArray();
        double median=heights.length==0?10:heights[heights.length/2];
        var ordered=new ArrayList<OcrLayout.Block>();
        var ids=java.util.stream.IntStream.range(0,blocks.size()).boxed().toList();
        for(var group:OcrReadingOrder.regions(ids,proxy,median))for(int i:group){
            var b=blocks.get(i);ordered.add(new OcrLayout.Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size(),b.role()));
        }
        var old=baseline.evidence();var warnings=new ArrayList<>(old.warnings());
        warnings.add("Additional region-routed observations require source review");
        var evidence=new OcrEvidence(old.page(),dpi,old.engine(),tokens,old.tableRegions(),warnings,
                new OcrLayout(ordered,old.layout().tables(),old.layout().warnings(),old.layout().nestedTables()));
        notes.add("Region routing added "+recovered+" disjoint observed tokens for review");
        return analyzer.analyze(evidence).withRecovery(attempts).withPreparation(notes).withArtifacts(baseline.artifacts()).withMrzRetry(baseline.mrzRetry());
    }
    static double overlap(Box a,Box b){return Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()))*
            Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));}
    private static Box bounds(List<Integer> ids,List<OcrEvidence.Field> f){double x=Double.POSITIVE_INFINITY,y=x,r=-x,b=-x;for(int i:ids){Box p=f.get(i).sourceBox();x=Math.min(x,p.x());y=Math.min(y,p.y());r=Math.max(r,p.x()+p.width());b=Math.max(b,p.y()+p.height());}return new Box(x,y,r-x,b-y);}
}
