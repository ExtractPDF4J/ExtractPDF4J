package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Bounded recognition/retry pipeline. Disagreement never silently replaces source text. */
public final class OcrPipeline {
    public record Output(List<Word> words, List<Box> pixelRegions, OcrEvidence evidence) {
        public Output { words=List.copyOf(words); pixelRegions=List.copyOf(pixelRegions); }
    }
    private final OcrEngine primary;
    private final List<OcrEngine> retries;
    private final OcrOptions options;
    public OcrPipeline(OcrEngine primary, List<OcrEngine> retries, OcrOptions options) {
        this.primary=Objects.requireNonNull(primary); this.retries=List.copyOf(retries); this.options=Objects.requireNonNull(options);
        if (this.retries.size()>4) throw new IllegalArgumentException("At most four retry engines per region");
    }
    public Output recognize(BufferedImage source, int page, double dpi, String language, int psm) throws IOException {
        new Request(source,page,dpi,language,psm,options.content()); // validate before allocating preprocessing images
        if (!primary.supportedContent().contains(options.content()))
            throw new IOException("Engine " + primary.id() + " does not support " + options.content());
        var prepared = OcrPreprocessor.prepare(source, dpi, options);
        BufferedImage image = prepared.image();
        Result result = primary.recognize(new Request(image,page,dpi,language,psm,options.content()));
        List<String> warnings=new ArrayList<>();
        if (result.words().isEmpty()) warnings.add("No text recognized; page requires review");
        List<OcrEvidence.Field> fields=new ArrayList<>();
        int retried=0;
        for (Word word:result.words()) {
            Box box=word.box();
            if (box.x()<0 || box.y()<0 || box.x()+box.width()>image.getWidth()+1 || box.y()+box.height()>image.getHeight()+1)
                throw new IOException("Engine returned out-of-image coordinates: " + primary.id());
            List<OcrEvidence.Observation> observations=new ArrayList<>();
            observations.add(new OcrEvidence.Observation(result.engine(),word.text(),word.confidence(),psm));
            boolean uncertain=word.confidence()<options.minimumConfidence();
            boolean disagreement=false, failed=false;
            if (uncertain && retried<options.maxRetryRegions() && box.width()>0 && box.height()>0) {
                retried++;
                int x=Math.max(0,(int)Math.floor(box.x())-3), y=Math.max(0,(int)Math.floor(box.y())-3);
                int width=Math.min(image.getWidth()-x,(int)Math.ceil(box.x()+box.width())+3-x);
                int height=Math.min(image.getHeight()-y,(int)Math.ceil(box.y()+box.height())+3-y);
                BufferedImage crop=image.getSubimage(x,y,width,height);
                List<OcrEngine> engines=retries.isEmpty()?List.of(primary):retries;
                for (OcrEngine engine:engines) {
                    if (!engine.supportedContent().contains(options.content())) { failed=true; continue; }
                    try {
                        Result retry=engine.recognize(new Request(crop,page,dpi,language,options.retryPsm(),options.content()));
                        if (retry.words().stream().anyMatch(w -> w.box().x()<0 || w.box().y()<0
                                || w.box().x()+w.box().width()>crop.getWidth()+1
                                || w.box().y()+w.box().height()>crop.getHeight()+1))
                            throw new IOException("Retry returned out-of-crop coordinates");
                        String text=String.join(" ",retry.words().stream().map(Word::text).toList()).trim();
                        double confidence=retry.words().stream().mapToDouble(Word::confidence).min().orElse(-1);
                        observations.add(new OcrEvidence.Observation(retry.engine(),text,confidence,options.retryPsm()));
                        if (!text.equals(word.text().trim())) disagreement=true;
                    } catch (IOException e) { failed=true; warnings.add("Region retry failed for engine " + engine.id()); }
                }
            }
            boolean verified=uncertain && observations.size()>1 && !disagreement && !failed
                    && observations.stream().skip(1).anyMatch(o->o.confidence()>=options.minimumConfidence());
            OcrEvidence.Status status=disagreement || failed || (uncertain&&!verified)
                    ? OcrEvidence.Status.REVIEW_REQUIRED : verified?OcrEvidence.Status.CONFIRMED:OcrEvidence.Status.SINGLE_PASS;
            String reason=disagreement?"Engine/segmentation disagreement; original retained"
                    :failed?"Retry unavailable or failed":uncertain&&!verified?"Low/unknown confidence or retry budget exhausted"
                    :verified?"Retry agrees; engine scores are not calibrated probabilities":"Single engine observation";
            fields.add(new OcrEvidence.Field(word.text(),prepared.sourceBox(box),word.confidence(),status,observations,reason));
        }
        List<Box> regions=options.tableRegions()?TableRegionDetector.detect(result.words()):List.of();
        if (options.tableRegions() && regions.isEmpty()) warnings.add("No supported table region detected; full-page reconstruction retained");
        return new Output(result.words(),regions,new OcrEvidence(page,dpi,result.engine(),fields,
                regions.stream().map(prepared::sourceBox).toList(),warnings));
    }
}
