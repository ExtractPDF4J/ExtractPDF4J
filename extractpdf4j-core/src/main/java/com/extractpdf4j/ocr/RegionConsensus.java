package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** A vote is the complete text of the same crop from one distinct provider.
 * Scores from different engines are never pooled. All candidates remain review-only. */
final class RegionConsensus {
    private RegionConsensus() {}

    static OcrPageRecovery.Attempt read(List<OcrRegionRouter.Route> routes,BufferedImage image,
            Box region,int number,double dpi,String language,OcrDocumentAnalyzer analyzer,
            OcrPageRecovery.Checkpoint checkpoint,List<OcrPageRecovery.Attempt> attempts,
            List<String> notes) throws IOException {
        Map<String,OcrPageRecovery.Attempt> first=new HashMap<>();
        Set<String> providers=new HashSet<>();
        for(var route:routes) {
            String id=route.engine().id();
            if(!providers.add(id.toLowerCase(Locale.ROOT)))continue;
            if(id.equals("trocr") && route.psm()==7 && image.getWidth()<2.5*image.getHeight())continue;
            checkpoint.run();
            OcrEvidence local;
            try {
                var opts=new OcrOptions(false,false,false,75,0,7,2_000_000,route.content());
                local=new OcrPipeline(route.engine(),List.of(),opts,null,OcrImageOptions.none(),List.of(),false)
                        .recognize(image,number,dpi,language,route.psm()).evidence();
            } catch(IOException unavailable) {
                if(Thread.currentThread().isInterrupted())throw unavailable;
                notes.add("Optional region vote unavailable from "+id);
                continue;
            }
            checkpoint.run();
            if(!local.engine().equals(id)||local.fields().isEmpty()||local.fields().size()>128)continue;
            List<OcrEvidence.Field> moved=new ArrayList<>();
            for(var f:local.fields()) {
                Box b=f.sourceBox();
                var mapped=new Box(region.x()+b.x(),region.y()+b.y(),b.width(),b.height());
                var corners=f.sourcePolygon().stream().map(pt->
                        new OcrImageOptions.Point(pt.x()+region.x(),pt.y()+region.y())).toList();
                moved.add(new OcrEvidence.Field(f.rawText(),mapped,f.confidence(),OcrEvidence.Status.REVIEW_REQUIRED,
                        f.observations(),"Independent region vote",f.confidenceScope(),f.granularity(),corners));
            }
            var translated=new OcrEvidence(number,dpi,id,moved,List.of(),List.of("Review region vote"));
            var page=analyzer.analyze(translated);
            var current=new OcrPageRecovery.Attempt("ENSEMBLE_"+id,false,page.evidence(),
                    page.fields(),page.classification());
            attempts.add(current);
            String text=String.join(" ",moved.stream().map(OcrEvidence.Field::rawText).toList())
                    .strip().replaceAll("\\s+"," ");
            if(text.isEmpty())continue;
            var prior=first.putIfAbsent(text,current);
            if(prior!=null) {
                notes.add("Region text agreement between "+prior.evidence().engine()+" and "+id+
                        ". Verify against source.");
                return prior;
            }
        }
        notes.add("No region consensus. Primary evidence retained.");
        return null;
    }
}
