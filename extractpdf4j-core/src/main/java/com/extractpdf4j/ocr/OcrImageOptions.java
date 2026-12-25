package com.extractpdf4j.ocr;

import java.util.List;

/** Explicit image preparation. Corners are TL,TR,BR,BL in original rendered-image pixels. */
public record OcrImageOptions(int quarterTurnsClockwise, boolean normalizeIllumination, List<Point> documentCorners,boolean dewarp) {
    public OcrImageOptions(int quarterTurnsClockwise,boolean normalizeIllumination,List<Point> documentCorners){this(quarterTurnsClockwise,normalizeIllumination,documentCorners,false);}
    public record Point(double x,double y) {
        public Point {if(!Double.isFinite(x)||!Double.isFinite(y))throw new IllegalArgumentException("Invalid image coordinate");}
    }
    public OcrImageOptions {
        documentCorners=List.copyOf(documentCorners);
        if(quarterTurnsClockwise<0||quarterTurnsClockwise>3||(!documentCorners.isEmpty()&&documentCorners.size()!=4))
            throw new IllegalArgumentException("Use 0..3 quarter turns and zero or four document corners");
    }
    public static OcrImageOptions none(){return new OcrImageOptions(0,false,List.of());}
    public static OcrImageOptions photo(){return new OcrImageOptions(0,true,List.of());}
}
