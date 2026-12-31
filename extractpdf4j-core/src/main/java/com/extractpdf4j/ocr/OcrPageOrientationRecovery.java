package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrDocument.Page;

/**
 * One bounded OSD-supported alternate OCR pass for low-quality primary
 * printed recognition. When raw text is already reliable, geometry-only
 * reconstruction is preferable. Alternate raw observations are never
 * silently rewritten into the original result.
 */
public final class OcrPageOrientationRecovery {
    private OcrPageOrientationRecovery(){}
    public record Outcome(Page page,List<OcrPageRecovery.Attempt> attempts,List<String> notes,boolean attempted) {
        public Outcome {attempts=List.copyOf(attempts);notes=List.copyOf(notes);}
    }
    public static boolean requiresIndependentReview(OcrEvidence evidence){
        var tokens=evidence.fields().stream().filter(OcrPageOrientationRecovery::content).toList();
        if(tokens.size()<6)return false; // sparse or blank pages: abstain
        long strong=tokens.stream().filter(OcrPageOrientationRecovery::strong).count();
        return strong*2<tokens.size();
    }
    private static boolean content(OcrEvidence.Field f){return f.rawText()!=null&&f.rawText().codePoints().anyMatch(Character::isLetterOrDigit);}
    private static boolean strong(OcrEvidence.Field f){
        return content(f)&&f.confidence()>=75&&f.confidenceScope()==ConfidenceScope.WORD&&
                f.granularity()==Granularity.WORD&&f.status()!=OcrEvidence.Status.REVIEW_REQUIRED;
    }
    public static Outcome recover(BufferedImage image,double dpi,Page baseline,OcrEngine primary,OcrOptions options,
            OcrImageOptions geometry,OcrLayoutEngine layout,List<OcrTableValidator> validators,OcrDocumentAnalyzer analyzer,
            String language,int psm,OcrPageRecovery.Checkpoint checkpoint)throws IOException{
        if(!(primary instanceof TesseractOcrEngine)||options.content()!=Content.PRINTED||
                geometry.quarterTurnsClockwise()!=0||geometry.dewarp()||!geometry.documentCorners().isEmpty()||
                (long)image.getWidth()*image.getHeight()>Math.min(options.maxPixels(),12_000_000L)||!requiresIndependentReview(baseline.evidence()))
            return unchanged(baseline);
        checkpoint.run();
        // Existing bounded OSD probe uses one additional confirmation preview
        // for marginal scores; upright/inconclusive is not a rotation action.
        var proposed=OcrAdaptivePreparation.orientation(image);
        checkpoint.run();
        if(proposed.isEmpty()||proposed.getAsInt()==0)
            return new Outcome(baseline,List.of(),List.of("Spatial orientation probe inconclusive or upright; primary evidence retained"),false);
        int turns=proposed.getAsInt();String strategy="OSD_ORIENTATION_"+turns*90;
        try{
            var rotated=new OcrImageOptions(turns,geometry.normalizeIllumination(),geometry.documentCorners(),geometry.dewarp());
            // One extra full pass, no unbounded nested region retries.
            var bounded=new OcrOptions(options.deskew(),options.binarize(),options.tableRegions(),options.minimumConfidence(),
                    0,options.retryPsm(),options.maxPixels(),options.content());
            var candidate=new OcrPipeline(primary,List.of(),bounded,layout,rotated,validators,false)
                    .recognize(image,baseline.number(),dpi,language,psm).evidence();
            checkpoint.run();
            boolean retained=credible(baseline.evidence(),candidate);
            boolean provisional=!retained&&credibleForProvisionalLayout(baseline.evidence(),candidate);
            boolean accepted=(retained||provisional)&&
                    (long)baseline.evidence().fields().stream().filter(OcrPageOrientationRecovery::strong).count()*candidate.fields().size()<=2_000_000L;
            if(!accepted){
                var alternative=analyzer.analyze(candidate);
                return new Outcome(baseline,List.of(new OcrPageRecovery.Attempt(strategy,false,alternative.evidence(),
                        alternative.fields(),alternative.classification())),
                        List.of("Orientation alternate not accepted: independent observations did not support improvement; primary retained"),true);
            }
            // If residual reliable original words contradict the alternate at
            // the same physical location, mark only the alternate claim for
            // review. Both observations and their raw scores are retained.
            // The unrotated recognizer can produce confident gibberish at a
            // few locations. A second independently segmented upright pass
            // must confirm individual literals before provisional geometry
            // is allowed to support semantics. Preserve both full attempts.
            OcrEvidence independentlySegmented=null;
            if(provisional){
                int confirmationPsm=psm==4?11:4;
                checkpoint.run();
                independentlySegmented=new OcrPipeline(primary,List.of(),bounded,layout,rotated,validators,false)
                        .recognize(image,baseline.number(),dpi,language,confirmationPsm).evidence();
                checkpoint.run();
            }
            var consensus=independentlySegmented==null?Optional.<OcrEvidence>empty():confirmUpright(candidate,independentlySegmented);
            boolean verified=consensus.isPresent();
            candidate=verified?consensus.orElseThrow():markConflicts(baseline.evidence(),candidate,psm);
            var selected=analyzer.analyze(candidate);
            var notes=new ArrayList<String>();
            notes.add(verified?"OSD-supported "+turns*90+" degree alternate selected after independent upright segmentation agreement; all attempts retained":retained?"OSD-supported "+turns*90+" degree alternate selected after high-confidence source coverage and retention checks; primary observations retained":
                    "OSD-supported "+turns*90+" degree alternate selected as a provisional layout hypothesis after substantial recognition improvement; competing primary observations retained");
            if(verified)notes.add("Spatial orientation: analysis rotated "+turns*90+" degrees; independently segmented upright observations agree; unsupported tokens remain unresolved");
            else if(provisional)notes.add("Advanced page evidence unresolved: orientation observations require independent validation");
            var attempts=new ArrayList<OcrPageRecovery.Attempt>();
            attempts.add(new OcrPageRecovery.Attempt("PRIMARY_ORIENTATION",false,baseline.evidence(),baseline.fields(),baseline.classification()));
            if(independentlySegmented!=null){
                var confirmation=analyzer.analyze(independentlySegmented);
                attempts.add(new OcrPageRecovery.Attempt("UPRIGHT_SEGMENTATION_CONFIRMATION",false,confirmation.evidence(),confirmation.fields(),confirmation.classification()));
            }
            attempts.add(new OcrPageRecovery.Attempt(strategy,true,selected.evidence(),selected.fields(),selected.classification()));
            return new Outcome(selected,attempts,notes,true);
        }catch(IOException e){
            if(Thread.currentThread().isInterrupted())throw e;
            checkpoint.run(); // propagate document budget failure, not a retry success
            return new Outcome(baseline,List.of(),List.of("Orientation alternate unavailable; primary retained"),true);
        }
    }
    /** Exact one-to-one source matches only, never a majority-vote edit.
     * Confirmed geometry requires at least 95% word coverage. Unmatched or
     * contradictory tokens retain REVIEW_REQUIRED even on a verified page.
     * The unrotated full observation remains a separate recovery attempt. */
    static Optional<OcrEvidence> confirmUpright(OcrEvidence first,OcrEvidence second){
        if(first.fields().size()<8||second.fields().size()<8||
                (long)first.fields().size()*second.fields().size()>2_000_000||
                first.analysisBoxes().size()!=first.fields().size()||second.analysisBoxes().size()!=second.fields().size())return Optional.empty();
        var out=new ArrayList<OcrEvidence.Field>();
        var used=new HashSet<Integer>();int agreed=0,content=0;
        for(var f:first.fields()){
            if(content(f))content++;
            var matches=new ArrayList<Integer>();
            boolean contrary=false;
            for(int i=0;i<second.fields().size();i++){
                var g=second.fields().get(i);
                if(!sameLocation(f.sourceBox(),g.sourceBox()))continue;
                if(strong(g)&&!g.rawText().equals(f.rawText()))contrary=true;
                if(!used.contains(i)&&strong(f)&&strong(g)&&f.rawText().equals(g.rawText()))matches.add(i);
            }
            boolean ok=!contrary&&matches.size()==1;
            var obs=new ArrayList<>(f.observations());
            if(ok){
                int i=matches.get(0);used.add(i);obs.addAll(second.fields().get(i).observations());
                if(content(f))agreed++;
            }
            out.add(new OcrEvidence.Field(f.rawText(),f.sourceBox(),f.confidence(),
                    ok?OcrEvidence.Status.CONFIRMED:OcrEvidence.Status.REVIEW_REQUIRED,obs,
                    ok?"Two upright segmentations agree at the original source location":"Upright segmentations did not independently confirm literal",
                    f.confidenceScope(),f.granularity(),f.sourcePolygon()));
        }
        if(content==0||agreed*100<95*content)return Optional.empty();
        return Optional.of(new OcrEvidence(first.page(),first.dpi(),first.engine(),out,first.tableRegions(),
                first.warnings(),first.layout(),first.analysisBoxes()));
    }
    private static Outcome unchanged(Page page){return new Outcome(page,List.of(),List.of(),false);}
    /** Require a clear quality improvement and retention of strong original
     * observations at their own physical source regions. Raw scores are not
     * calibrated probabilities; this is selection, not correctness proof. */
    static boolean credible(OcrEvidence primary,OcrEvidence alternative){
        var a=primary.fields().stream().filter(OcrPageOrientationRecovery::content).toList();
        var b=alternative.fields().stream().filter(OcrPageOrientationRecovery::content).toList();
        if(a.size()<6||b.size()<6||b.size()*10<a.size()*7)return false;
        var reliable=a.stream().filter(OcrPageOrientationRecovery::strong).toList();
        var strong=b.stream().filter(OcrPageOrientationRecovery::strong).toList();
        if(strong.size()<6||strong.size()*4<b.size()*3||strong.size()<reliable.size()*2+2)return false;
        // Bounded matching, one-to-one physical evidence, no merely
        // document-wide text bag or guessed glyph substitutions.
        var byText=new HashMap<String,List<OcrEvidence.Field>>();
        for(var f:strong)byText.computeIfAbsent(f.rawText(),k->new ArrayList<>()).add(f);
        var matched=Collections.newSetFromMap(new IdentityHashMap<OcrEvidence.Field,Boolean>());
        int retained=0;
        for(var f:reliable){
            var choices=byText.getOrDefault(f.rawText(),List.of());
            // Repeated common words cannot incur unbounded quadratic work.
            if(choices.size()>100)return false;
            for(var g:choices)if(!matched.contains(g)&&sameLocation(f.sourceBox(),g.sourceBox())){
                retained++;matched.add(g);break;
            }
        }
        return reliable.isEmpty()||retained*5>=reliable.size()*4;
    }
    /** Independent OSD plus a very large recognition-quality improvement
     * can support alternate geometry, even when a few incorrectly oriented
     * original words are confident. This is a layout hypothesis only and
     * NEVER authorizes strict values while retention is unresolved. */
    static boolean credibleForProvisionalLayout(OcrEvidence primary,OcrEvidence alternative){
        var a=primary.fields().stream().filter(OcrPageOrientationRecovery::content).toList();
        var b=alternative.fields().stream().filter(OcrPageOrientationRecovery::content).toList();
        long reliable=a.stream().filter(OcrPageOrientationRecovery::strong).count();
        long strong=b.stream().filter(OcrPageOrientationRecovery::strong).count();
        return a.size()>=8&&b.size()>=8&&b.size()*10>=a.size()*7&&
                reliable*5<=a.size()&&strong*20>=b.size()*17&&strong>=reliable*3+4;
    }
    private static boolean sameLocation(Box a,Box b){
        double w=Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()));
        double h=Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));
        double area=w*h,aa=a.width()*a.height(),ba=b.width()*b.height();
        return aa>0&&ba>0&&area>=.55*aa&&area>=.55*ba;
    }
    static OcrEvidence markConflicts(OcrEvidence primary,OcrEvidence alternative,int psm){
        var reliable=primary.fields().stream().filter(OcrPageOrientationRecovery::strong).toList();
        // Avoid quadratic rescoring in an adversarial large page. If the
        // conflict audit is beyond the budget, withdraw the alternate.
        if((long)reliable.size()*alternative.fields().size()>2_000_000L)
            throw new IllegalArgumentException("Orientation conflict audit budget exceeded");
        var result=new ArrayList<OcrEvidence.Field>();
        for(var f:alternative.fields()){
            var conflicts=reliable.stream().filter(g->sameLocation(g.sourceBox(),f.sourceBox())&&!g.rawText().equals(f.rawText())).toList();
            if(conflicts.isEmpty()){result.add(f);continue;}
            var observations=new ArrayList<>(f.observations());
            for(var x:conflicts)observations.add(new OcrEvidence.Observation(primary.engine(),x.rawText(),x.confidence(),psm,x.confidenceScope()));
            result.add(new OcrEvidence.Field(f.rawText(),f.sourceBox(),f.confidence(),OcrEvidence.Status.REVIEW_REQUIRED,
                    observations,"Orientation alternate conflicts with strong primary source observation; both retained",
                    f.confidenceScope(),f.granularity(),f.sourcePolygon()));
        }
        return new OcrEvidence(alternative.page(),alternative.dpi(),alternative.engine(),result,alternative.tableRegions(),
                alternative.warnings(),alternative.layout(),alternative.analysisBoxes());
    }
}
