package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrDocument.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Bounded alternate page recognition. Promote only tightly gated, agreeing alternate observations; always retain the primary evidence. */
public final class OcrPageRecovery {
    private OcrPageRecovery(){}
    public record Attempt(String strategy,boolean selected,OcrEvidence evidence,List<Field> fields,Classification classification) {
        public Attempt {fields=List.copyOf(fields);}
    }
    public record Outcome(Page page,List<Attempt> attempts,List<String> notes) {
        public Outcome {attempts=List.copyOf(attempts);notes=List.copyOf(notes);}
    }
    @FunctionalInterface public interface Checkpoint {void run() throws IOException;}
    public static boolean needsRecovery(Page page) {
        var tokens=page.evidence().fields();
        if(tokens.isEmpty())return true;
        long uncertain=tokens.stream().filter(f->f.confidence()<65||f.status()==OcrEvidence.Status.REVIEW_REQUIRED).count();
        return tinyText(page) || uncertain>=3&&uncertain*3>=tokens.size()
                ||page.evidence().warnings().stream().anyMatch(w->w.startsWith("Low global image contrast")||w.startsWith("Few sharp edges"));
    }
    private static boolean tinyText(Page page){
        var tokens=page.evidence().fields();
        double[] heights=tokens.stream().mapToDouble(f->f.sourceBox().height()*page.evidence().dpi()/72.0).filter(v->v>0).sorted().toArray();
        return heights.length>=3&&heights[heights.length/2]<14;
    }
    private static boolean missingPayment(Page page) {
        return Set.of(Type.RECEIPT,Type.MEDICAL_RECEIPT).contains(page.classification().type())
                && page.fields().stream().noneMatch(f->f.key().equals("amount_paid"))
                && page.validations().stream().anyMatch(v->v.code().equals("RECEIPT_ITEMS_VS_PAID"))
                && page.records().size()>=2;
    }

    // A single alternate segmentation may supply a missing label only if
    // both passes agree on the items and all existing semantic values.
    static boolean agreesOnReceipt(Page base,Page next) {
        if(!missingPayment(base)||base.classification().type()!=next.classification().type()
                ||next.validations().stream().noneMatch(v->v.code().equals("RECEIPT_ITEMS_VS_PAID")
                    && v.status()==ValidationStatus.PASSED))return false;
        var fields=unique(next.fields());
        if(fields==null||unique(base.fields())==null||!fields.containsKey("amount_paid"))return false;
        for(var old:base.fields()) {
            var replacement=fields.get(old.key());
            if(replacement==null || !replacement.value().equals(old.value())
                    || !overlapping(old.sourceBox(),replacement.sourceBox()))return false;
        }
        var a=base.records();
        var b=next.records();
        if(a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++) {
            if(a.get(i).kind()!=OcrSemanticRecords.Kind.RECEIPT_LINE||b.get(i).kind()!=a.get(i).kind())return false;
            for(var entry:a.get(i).values().entrySet()) {
                var v=b.get(i).values().get(entry.getKey());
                if(v==null||!v.text().equalsIgnoreCase(entry.getValue().text())||
                        !overlapping(v.sourceBox(),entry.getValue().sourceBox()))return false;
            }
        }
        return true;
    }

    public static Outcome recover(BufferedImage image,double dpi,Page baseline,OcrEngine primary,OcrEngine optionalNeural,
            OcrOptions options,OcrImageOptions geometry,OcrLayoutEngine layout,List<OcrTableValidator> validators,OcrDocumentAnalyzer analyzer,
            String language,int psm,Checkpoint checkpoint)throws IOException {
        if(primary.id().equals("trocr")&&!baseline.evidence().fields().isEmpty())
            return new Outcome(baseline,List.of(),List.of("TrOCR handwriting lines intentionally have unknown confidence; automatic full-page repetition would not verify values"));
        boolean retryPayment=psm!=6 && primary instanceof TesseractOcrEngine && missingPayment(baseline);
        if(!retryPayment&&!needsRecovery(baseline))return new Outcome(baseline,List.of(),List.of());
        List<Attempt> attempts=new ArrayList<>();
        List<String> notes=new ArrayList<>();
        List<Page> candidates=new ArrayList<>();
        Page selected=baseline;
        boolean empty=baseline.evidence().fields().isEmpty();
        // At most two additional page OCR passes. Avoid repeated full-page passes on large scans.
        long pixels=(long)image.getWidth()*image.getHeight();
        if(pixels>Math.min(options.maxPixels(),12_000_000L))return new Outcome(baseline,List.of(),List.of("Page recovery skipped above 12M source pixels; select lower DPI"));
        if(retryPayment) {
            checkpoint.run();
            try {
                var bounded=new OcrOptions(options.deskew(),options.binarize(),options.tableRegions(),
                        options.minimumConfidence(),0,options.retryPsm(),options.maxPixels(),options.content());
                var evidence=new OcrPipeline(primary,List.of(),bounded,layout,geometry,validators,false)
                        .recognize(image,baseline.number(),dpi,language,6).evidence();
                var candidate=analyzer.analyze(evidence);
                boolean choose=agreesOnReceipt(baseline,candidate);
                attempts.add(new Attempt("PAYMENT_PSM_6",choose,candidate.evidence(),candidate.fields(),candidate.classification()));
                if(choose)selected=candidate;
            }catch(IOException e){
                if(Thread.currentThread().isInterrupted())throw e;
                notes.add("Payment retry unavailable, original retained");
            }
        }
        for(int i=0;!retryPayment && i<2;i++){
            checkpoint.run();
            OcrEngine provider=i==1&&optionalNeural!=null?optionalNeural:primary;
            Content content=provider==primary?options.content():Content.MIXED;
            if(!provider.supportedContent().contains(content))continue;
            boolean tiny=tinyText(baseline);
            var strategy=tiny?OcrImageEnhancement.Strategy.UPSCALE:i==0?OcrImageEnhancement.Strategy.LOCAL_CONTRAST:OcrImageEnhancement.Strategy.DETAIL;
            int alternatePsm=i==0?(psm==11?6:11):(psm==6?4:6);
            // Make upscale and its exact inverse explicit; corners refer to original pixels.
            try(var enhanced=tiny?OcrImageEnhancement.upscale(image,i==0?2:3,Math.min(options.maxPixels(),16_000_000L)):OcrImageEnhancement.enhance(image,strategy,i==1,Math.min(options.maxPixels(),16_000_000L))){
                var corners=geometry.documentCorners().stream().map(p->new OcrImageOptions.Point(p.x()*enhanced.scaleX(),p.y()*enhanced.scaleY())).toList();
                var transform=new OcrImageOptions(geometry.quarterTurnsClockwise(),geometry.normalizeIllumination(),corners,geometry.dewarp());
                var bounded=new OcrOptions(options.deskew(),false,options.tableRegions(),options.minimumConfidence(),0,options.retryPsm(),options.maxPixels(),content);
                var evidence=new OcrPipeline(provider,List.of(),bounded,layout,transform,validators,false)
                        .recognize(enhanced.image(),baseline.number(),dpi*enhanced.scaleX(),language,alternatePsm).evidence();
                // Boxes already map to original page points; expose original raster DPI as well.
                evidence=new OcrEvidence(evidence.page(),dpi,evidence.engine(),evidence.fields(),evidence.tableRegions(),evidence.warnings(),evidence.layout(),evidence.analysisBoxes());
                var candidate=analyzer.analyze(evidence);
                candidates.add(candidate);
                boolean choose=empty&&selected==baseline&&credible(candidate);
                attempts.add(new Attempt(strategy.name()+"_"+(int)enhanced.scaleX()+"X_PSM_"+alternatePsm,choose,candidate.evidence(),candidate.fields(),candidate.classification()));
                if(choose){selected=candidate;break;}
            }catch(IOException e){
                if(Thread.currentThread().isInterrupted())throw e;
                notes.add("Recovery pass unavailable ("+provider.id()+"); original observations retained");
            }
        }
        if(!empty&&selected==baseline&&candidates.size()==2&&providerAgreement(baseline,candidates.get(0),candidates.get(1))){
            selected=candidates.get(0);
            var attempt=attempts.get(0);
            attempts.set(0,new Attempt(attempt.strategy(),true,attempt.evidence(),attempt.fields(),attempt.classification()));
        }
        if(selected!=baseline){
            attempts.add(0,new Attempt(empty?"ORIGINAL_EMPTY":"ORIGINAL_PRIMARY",false,baseline.evidence(),baseline.fields(),baseline.classification()));
            notes.add(retryPayment?"Alternate segmentation recovered a payment matching observed items. Verify against original.":empty?"Blank primary result recovered from alternate image/segmentation; verify recovered values":"Two alternative recognitions agree on additional or corrected low-confidence fields; review original and recovered page");
            // Retain conservative review status on all recovered fields and their original token observations.
            List<Field> fields=selected.fields().stream().map(f->new Field(f.key(),f.label(),f.value(),f.sourceBox(),f.tokenIndices(),f.minimumOcrConfidence(),true,f.association())).toList();
            selected=new Page(selected.number(),selected.classification(),selected.text(),fields,selected.validations(),selected.evidence());
        }else if(!attempts.isEmpty())notes.add("Alternate page observations retained; primary nonempty transcription not overwritten");
        return new Outcome(selected,attempts,notes);
    }
    // Accept only agreeing same-engine alternatives, preserving confident observed fields.
    // A changed original value is eligible only with very low original score, two stronger
    // observations and matching source region; the original page stays separately accessible.
    private static boolean providerAgreement(Page base,Page a,Page b){
        if(!a.evidence().engine().equals(base.evidence().engine())||!b.evidence().engine().equals(base.evidence().engine())
                ||a.classification().type()!=b.classification().type()||base.classification().type()!=Type.UNKNOWN&&base.classification().type()!=Type.FORM&&a.classification().type()!=base.classification().type())return false;
        Map<String,Field> original=unique(base.fields()),left=unique(a.fields()),right=unique(b.fields());
        if(original==null||left==null||right==null||!left.keySet().equals(right.keySet())||!left.keySet().containsAll(original.keySet()))return false;
        if(left.values().stream().anyMatch(f->!f.value().equals(right.get(f.key()).value())))return false;
        boolean improvement=false;
        for(var e:left.entrySet()){
            Field before=original.get(e.getKey()),first=e.getValue(),second=right.get(e.getKey());
            if(before!=null&&before.value().equals(first.value()))continue;
            if(first.minimumOcrConfidence()<75||second.minimumOcrConfidence()<75||!overlapping(first.sourceBox(),second.sourceBox()))return false;
            if(before!=null&&(before.minimumOcrConfidence()>=50||!overlapping(first.sourceBox(),before.sourceBox())))return false;
            improvement=true;
        }
        if(!improvement)return false;
        Map<String,Long> candidateTokens=a.evidence().fields().stream().collect(java.util.stream.Collectors.groupingBy(OcrEvidence.Field::rawText,java.util.stream.Collectors.counting()));
        var strong=base.evidence().fields().stream().filter(t->t.confidence()>=75).toList();
        long retained=0;
        for(var token:strong){long n=candidateTokens.getOrDefault(token.rawText(),0L);if(n>0){retained++;candidateTokens.put(token.rawText(),n-1);}}
        return strong.isEmpty()||retained*10>=strong.size()*9;
    }
    private static Map<String,Field> unique(List<Field> fields){
        Map<String,Field> result=new HashMap<>();
        for(Field f:fields)if(result.putIfAbsent(f.key(),f)!=null)return null;
        return result;
    }
    private static boolean overlapping(Box a,Box b){
        double w=Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()));
        double h=Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));
        return w*h>=.5*Math.min(a.width()*a.height(),b.width()*b.height())&&w>0&&h>0;
    }
    private static boolean credible(Page candidate){
        var tokens=candidate.evidence().fields();
        return tokens.stream().anyMatch(f->f.confidence()>=75&&f.rawText().codePoints().anyMatch(Character::isLetterOrDigit))
                &&tokens.stream().filter(f->f.confidence()>=65).count()*2>=tokens.size();
    }
}
