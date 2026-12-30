package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Bounded recognition/retry pipeline. Disagreement never silently replaces source text. */
public final class OcrPipeline {
    public record Output(List<Word> words, List<Box> pixelRegions, OcrEvidence evidence, OcrLayout layout) {
        public Output(List<Word> words,List<Box> pixelRegions,OcrEvidence evidence) {this(words,pixelRegions,evidence,OcrLayout.empty());}
        public Output { words=List.copyOf(words); pixelRegions=List.copyOf(pixelRegions); }
    }
    private final OcrEngine primary;
    private final List<OcrEngine> retries;
    private final OcrOptions options;
    private final OcrLayoutEngine layoutEngine;
    private final OcrImageOptions imageOptions;
    private final List<OcrTableValidator> validators;
    private final boolean legacyTableFallback;
    private final boolean recoverSpatialOrientation;
    public OcrPipeline(OcrEngine primary, List<OcrEngine> retries, OcrOptions options) {
        this(primary,retries,options,options.tableRegions()?new GeometricLayoutEngine():null);
    }
    public OcrPipeline(OcrEngine primary,List<OcrEngine> retries,OcrOptions options,OcrLayoutEngine layoutEngine) {
        this(primary,retries,options,layoutEngine,OcrImageOptions.none());
    }
    public OcrPipeline(OcrEngine primary,List<OcrEngine> retries,OcrOptions options,OcrLayoutEngine layoutEngine,OcrImageOptions imageOptions) {
        this(primary,retries,options,layoutEngine,imageOptions,List.of());
    }
    public OcrPipeline(OcrEngine primary,List<OcrEngine> retries,OcrOptions options,OcrLayoutEngine layoutEngine,OcrImageOptions imageOptions,List<OcrTableValidator> validators) {
        this(primary,retries,options,layoutEngine,imageOptions,validators,true);
    }
    /** A document OCR caller can disable legacy forced table reconstruction. */
    public OcrPipeline(OcrEngine primary,List<OcrEngine> retries,OcrOptions options,OcrLayoutEngine layoutEngine,
                       OcrImageOptions imageOptions,List<OcrTableValidator> validators,boolean legacyTableFallback) {
        this(primary,retries,options,layoutEngine,imageOptions,validators,legacyTableFallback,false);
    }
    /** Opt-in geometry-only orientation recovery; preserves raw OCR text and coordinates. */
    public OcrPipeline(OcrEngine primary,List<OcrEngine> retries,OcrOptions options,OcrLayoutEngine layoutEngine,
                       OcrImageOptions imageOptions,List<OcrTableValidator> validators,boolean legacyTableFallback,
                       boolean recoverSpatialOrientation) {
        this.legacyTableFallback=legacyTableFallback;
        this.recoverSpatialOrientation=recoverSpatialOrientation;
        this.validators=List.copyOf(validators);
        this.imageOptions=Objects.requireNonNull(imageOptions);
        this.layoutEngine=layoutEngine;
        this.primary=Objects.requireNonNull(primary); this.retries=List.copyOf(retries); this.options=Objects.requireNonNull(options);
        if (this.retries.size()>4) throw new IllegalArgumentException("At most four retry engines per region");
    }
    public Output recognize(BufferedImage source, int page, double dpi, String language, int psm) throws IOException {
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("OCR cancelled");
        new Request(source,page,dpi,language,psm,options.content()); // validate before allocating preprocessing images
        if (!primary.supportedContent().contains(options.content()))
            throw new IOException("Engine " + primary.id() + " does not support " + options.content());
        var initial = OcrPreprocessor.prepare(source, dpi, options,imageOptions);
        BufferedImage initialImage = initial.image();
        Result initialResult = primary.recognize(new Request(initialImage,page,dpi,language,psm,options.content()));
        if(initialResult.words().size()>20_000)throw new IOException("OCR token budget exceeded (20,000 tokens per page)");
        for(var w:initialResult.words()){var b=w.box();if(b.x()<0||b.y()<0||!Double.isFinite(b.x()+b.width())||!Double.isFinite(b.y()+b.height())||b.x()+b.width()>initialImage.getWidth()+1||b.y()+b.height()>initialImage.getHeight()+1)throw new IOException("Engine returned out-of-image coordinates: "+primary.id());}
        // The primary engine may already have recognized sideways text
        // correctly. Rotate only its analysis geometry and the prepared view
        // when ordered line evidence independently supports one direction.
        var orientation=recoverSpatialOrientation&&imageOptions.quarterTurnsClockwise()==0&&!initial.dewarped()
                &&(long)initialImage.getWidth()*initialImage.getHeight()<=12_000_000L
                ?OcrSpatialOrientation.propose(initialResult.words()).filter(p->p.clockwiseQuarterTurns()!=0)
                :Optional.<OcrSpatialOrientation.Proposal>empty();
        // The engine's existing +/-1 px tolerance is not widened by rotating;
        // reject a proposal whose inverse would be outside the original view.
        if(orientation.isPresent()&&initialResult.words().stream().anyMatch(w->
                w.box().x()+w.box().width()>initialImage.getWidth()||w.box().y()+w.box().height()>initialImage.getHeight()))
            orientation=Optional.empty();
        int turns=orientation.map(OcrSpatialOrientation.Proposal::clockwiseQuarterTurns).orElse(0);
        final var prepared=turns==0?initial:OcrPreprocessor.rotatePrepared(initial,turns);
        final BufferedImage image=prepared.image();
        final Result result=turns==0?initialResult:OcrSpatialOrientation.rotate(initialResult,initialImage.getWidth(),initialImage.getHeight(),turns);
        List<String> warnings=new ArrayList<>();
        if(turns!=0)warnings.add("Spatial orientation: analysis rotated "+turns*90+" degrees from "+orientation.orElseThrow().supportingPairs()+
                "/"+orientation.orElseThrow().eligiblePairs()+" ordered OCR word pairs; original source observations retained");
        if(prepared.dewarped())warnings.add("Curved-page rectification applied; source boxes enclose sampled inverse-mapped edges, polygons approximate curved boundaries");
        if(options.tableRegions()||imageOptions.normalizeIllumination())warnings.addAll(OcrImageQuality.assess(image).warnings());
        if (result.words().isEmpty()) warnings.add("No text recognized; page requires review");
        OcrLayout layout=layoutEngine==null?OcrLayout.empty():layoutEngine.analyze(image,result);
        Set<Integer> validationTokens=new HashSet<>();List<OcrLayout.Grid> validated=new ArrayList<>();
        for(var table:layout.tables()) {
            List<OcrTableValidator.Issue> issues=new ArrayList<>();for(var validator:validators)issues.addAll(validator.validate(table));
            for(var issue:issues) {
                warnings.add(issue.code()+": "+issue.message());
                for(var cell:table.cells())if((issue.row()<0||issue.row()>=cell.row()&&issue.row()<cell.row()+cell.rowSpan())
                        &&(issue.column()<0||issue.column()>=cell.column()&&issue.column()<cell.column()+cell.columnSpan()))validationTokens.addAll(cell.tokenIndices());
            }
            validated.add(new OcrLayout.Grid(table.kind(),table.box(),table.rows(),table.columns(),table.cells(),table.warnings(),issues));
        }
        layout=new OcrLayout(layout.blocks(),validated,layout.warnings(),layout.nestedTables());
        List<OcrEvidence.Field> fields=new ArrayList<>();
        Map<Integer,Optional<Result>> batched=batchRetries(result,image,validationTokens,page,dpi,language,warnings);
        int retried=0;
        for (int tokenIndex=0;tokenIndex<result.words().size();tokenIndex++) {
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("OCR cancelled");
            Word word=result.words().get(tokenIndex);boolean semanticIssue=validationTokens.contains(tokenIndex);
            Box box=word.box();
            if (box.x()<0 || box.y()<0 || box.x()+box.width()>image.getWidth()+1 || box.y()+box.height()>image.getHeight()+1)
                throw new IOException("Engine returned out-of-image coordinates: " + primary.id());
            List<OcrEvidence.Observation> observations=new ArrayList<>();
            observations.add(new OcrEvidence.Observation(result.engine(),word.text(),word.confidence(),psm,word.confidenceScope()));
            boolean uncertain=semanticIssue || word.confidence()<options.minimumConfidence() || word.confidenceScope()!=ConfidenceScope.WORD;
            boolean disagreement=false, failed=false;
            if (uncertain && (!primary.id().equals("trocr") || !retries.isEmpty()) && retried<options.maxRetryRegions() && box.width()>0 && box.height()>0
                    && (semanticIssue || word.confidence()<options.minimumConfidence() || !retries.isEmpty())) {
                retried++;
                BufferedImage crop=crop(image,box);
                List<OcrEngine> engines=retries.isEmpty()?List.of(primary):retries;
                for (OcrEngine engine:engines) {
                    if (!engine.supportedContent().contains(options.content())) { failed=true; continue; }
                    try {
                        var entry=batched.get(tokenIndex);
                        if(entry!=null && entry.isEmpty()){failed=true;continue;}
                        Result retry=entry==null?null:entry.get();
                        if(retry==null)retry=engine.recognize(new Request(crop,page,dpi,language,options.retryPsm(),options.content()));
                        if (retry.words().stream().anyMatch(w -> w.box().x()<0 || w.box().y()<0
                                || w.box().x()+w.box().width()>crop.getWidth()+1
                                || w.box().y()+w.box().height()>crop.getHeight()+1))
                            throw new IOException("Retry returned out-of-crop coordinates");
                        String text=String.join(" ",retry.words().stream().map(Word::text).toList()).trim();
                        double confidence=retry.words().stream().mapToDouble(Word::confidence).min().orElse(-1);
                        ConfidenceScope scope=retry.words().stream().allMatch(w -> w.confidenceScope()==ConfidenceScope.WORD)
                                ? ConfidenceScope.WORD : ConfidenceScope.LINE;
                        observations.add(new OcrEvidence.Observation(retry.engine(),text,confidence,options.retryPsm(),scope));
                        if (!text.equals(word.text().trim())) disagreement=true;
                    } catch (IOException e) { failed=true; warnings.add("Region retry failed for engine " + engine.id()); }
                }
            }
            boolean verified=!semanticIssue && uncertain && observations.size()>1 && !disagreement && !failed
                    && observations.stream().skip(1).anyMatch(o->o.confidence()>=options.minimumConfidence() && o.confidenceScope()==ConfidenceScope.WORD);
            OcrEvidence.Status status=semanticIssue || disagreement || failed || (uncertain&&!verified)
                    ? OcrEvidence.Status.REVIEW_REQUIRED : verified?OcrEvidence.Status.CONFIRMED:OcrEvidence.Status.SINGLE_PASS;
            String reason=semanticIssue?"Table validation remains unresolved; raw text retained":disagreement?"Engine/segmentation disagreement; original retained"
                    :failed?"Retry unavailable or failed":uncertain&&!verified?"Low/unknown or line-level confidence; independent word validation required"
                    :verified?"Retry agrees; engine scores are not calibrated probabilities":"Single engine observation";
            fields.add(new OcrEvidence.Field(word.text(),prepared.sourceBox(box),word.confidence(),status,observations,reason,word.confidenceScope(),word.granularity(),prepared.sourcePolygon(box)));
        }
        warnings.addAll(layout.warnings());
        List<Box> regions=!layout.tables().isEmpty()?layout.tables().stream().map(OcrLayout.Grid::box).toList()
                :legacyTableFallback&&options.tableRegions()?TableRegionDetector.detect(result.words()):List.of();
        if (legacyTableFallback && options.tableRegions() && regions.isEmpty()) warnings.add("No supported table region detected; full-page reconstruction retained");
        boolean transformed=!imageOptions.documentCorners().isEmpty()||imageOptions.quarterTurnsClockwise()!=0
                ||prepared.angle()!=0||prepared.dewarped()||turns!=0;
        double pointScale=72/dpi;
        List<Box> analysisBoxes=transformed?result.words().stream().map(w->{
            Box b=w.box();return new Box(b.x()*pointScale,b.y()*pointScale,b.width()*pointScale,b.height()*pointScale);
        }).toList():List.of();
        return new Output(result.words(),regions,new OcrEvidence(page,dpi,result.engine(),fields,
                regions.stream().map(prepared::sourceBox).toList(),warnings,layout.mapGeometry(prepared::sourceBox,prepared::sourcePolygon),analysisBoxes),layout);
    }

    private static BufferedImage crop(BufferedImage image,Box box) {
        int x=Math.max(0,(int)Math.floor(box.x())-3), y=Math.max(0,(int)Math.floor(box.y())-3);
        int width=Math.min(image.getWidth()-x,(int)Math.ceil(box.x()+box.width())+3-x);
        int height=Math.min(image.getHeight()-y,(int)Math.ceil(box.y()+box.height())+3-y);
        return image.getSubimage(x,y,width,height);
    }

    // Only group same-page, same-provider retries. Keep the original retry
    // count and retain per-token boundaries, including empty OCR pages.
    private Map<Integer,Optional<Result>> batchRetries(Result result,BufferedImage image,Set<Integer> flagged,
            int page,double dpi,String language,List<String> warnings) throws IOException {
        int limit=options.maxRetryRegions();
        if(!(primary instanceof TesseractOcrEngine tess)||!retries.isEmpty()||limit<2||limit>32||
                options.retryPsm()!=7||Boolean.getBoolean("extractpdf4j.ocr.disableBatch"))return Map.of();
        var crops=new ArrayList<BufferedImage>();
        var indices=new ArrayList<Integer>();
        long pixels=0;
        for(int i=0;i<result.words().size()&&crops.size()<limit;i++) {
            Word w=result.words().get(i);
            if(!flagged.contains(i)&&w.confidence()>=options.minimumConfidence())continue;
            if(w.box().width()<=0||w.box().height()<=0)continue;
            var region=crop(image,w.box());
            pixels+=(long)region.getWidth()*region.getHeight();
            if(pixels>2_000_000)return Map.of();
            indices.add(i);
            crops.add(region);
        }
        if(crops.size()<2)return Map.of();
        try {
            var req=new Request(crops.get(0),page,dpi,language,7,options.content());
            var pages=tess.retryBatch(req,crops);
            Map<Integer,Optional<Result>> out=new HashMap<>();
            for(int i=0;i<pages.size();i++)out.put(indices.get(i),Optional.of(pages.get(i)));
            return out;
        } catch(IOException e) {
            if(Thread.currentThread().isInterrupted())throw e;
            warnings.add("Batch unavailable. Keeping primary evidence for review");
            Map<Integer,Optional<Result>> unavailable=new HashMap<>();
            for(int i:indices)unavailable.put(i,Optional.empty());
            return unavailable;
        }
    }
}
