package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrRegionRouter.RegionKind;

/** Learned visual routing, with explicit abstention for unfamiliar/ambiguous regions. */
public final class OcrLearnedRegionClassifier implements OcrRegionRouter.Classifier {
    public static final String SCHEMA="region_visual_v1";
    private final OcrLinearModel model;
    public OcrLearnedRegionClassifier(OcrLinearModel model){
        if(!model.schema().equals(SCHEMA)||model.dimensions()!=OcrRegionFeatures.DIMENSIONS||
                !List.of("PRINTED","HANDWRITING","TABLE","DEGRADED","MIXED").containsAll(model.labels()))throw new IllegalArgumentException("Invalid region classifier");
        this.model=model;
    }
    public static OcrLearnedRegionClassifier load(Path path)throws IOException{return new OcrLearnedRegionClassifier(OcrLinearModel.load(path,SCHEMA,OcrRegionFeatures.DIMENSIONS));}
    public OcrLinearModel.Prediction predict(BufferedImage image){return model.predict(OcrRegionFeatures.extract(image));}
    @Override public RegionKind classify(BufferedImage crop,Box box,List<OcrEvidence.Field> overlapping,Content page){
        if(page==Content.HANDWRITTEN)return RegionKind.HANDWRITING;
        var result=predict(crop);
        if(result.score()<.65||result.margin()<.15)return OcrRegionRouter.conservative(crop,box,overlapping,page);
        return switch(result.label()){
            case "PRINTED" -> RegionKind.WEAK_PRINTED;case "HANDWRITING" -> RegionKind.HANDWRITING;
            case "TABLE" -> RegionKind.TABLE;case "DEGRADED" -> RegionKind.DEGRADED;default -> RegionKind.MIXED;
        };
    }
}
