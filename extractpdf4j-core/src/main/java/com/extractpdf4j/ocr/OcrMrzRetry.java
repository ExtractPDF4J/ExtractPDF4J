package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import java.io.IOException;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

/** Dedicated local printed-MRZ retry. Candidate evidence is separate from the primary page; never overwrites observed text. */
public final class OcrMrzRetry {
    private OcrMrzRetry(){}
    public record Candidate(Box sourceRegion,List<Field> fields,List<Validation> validations,OcrEvidence evidence) {
        public Candidate {fields=List.copyOf(fields);validations=List.copyOf(validations);}
        public boolean checksumVerified(){return validations.stream().anyMatch(v->Set.of("MRZ_TD1","MRZ_TD2","MRZ_TD3").contains(v.code())&&v.status()==ValidationStatus.PASSED);}
    }
    public static Optional<Candidate> tryRead(BufferedImage image,double dpi,Page page,OcrEngine engine,long maxPixels)throws IOException {
        if(!engine.supportedContent().contains(Content.PRINTED))return Optional.empty();
        boolean suspected=page.classification().type()==Type.PASSPORT||page.classification().type()==Type.IDENTITY_DOCUMENT
                ||page.validations().stream().anyMatch(v->v.code().startsWith("MRZ_"));
        boolean alreadyValid=page.validations().stream().anyMatch(v->Set.of("MRZ_TD1","MRZ_TD2","MRZ_TD3").contains(v.code())&&v.status()==ValidationStatus.PASSED);
        if(!suspected||alreadyValid)return Optional.empty();
        double pointToPixel=dpi/72;
        int y=(int)(image.getHeight()*.55),bottom=image.getHeight(),w=image.getWidth();
        var candidateTokens=page.validations().stream().filter(v->v.code().startsWith("MRZ_"))
                .flatMap(v->v.tokenIndices().stream()).filter(i->i>=0&&i<page.evidence().fields().size()).distinct().toList();
        if(!candidateTokens.isEmpty()) {
            double min=Double.POSITIVE_INFINITY,max=0,medianHeight=0;
            for(int i:candidateTokens){var b=page.evidence().fields().get(i).sourceBox();min=Math.min(min,b.y());max=Math.max(max,b.y()+b.height());medianHeight=Math.max(medianHeight,b.height());}
            y=Math.max(0,(int)Math.floor((min-medianHeight*2)*pointToPixel));
            bottom=Math.min(image.getHeight(),(int)Math.ceil((max+medianHeight*2)*pointToPixel));
        }
        if(bottom-y<10)return Optional.empty();
        int h=bottom-y;
        double factor=Math.min(2,Math.max(1,1300.0/w));
        if((long)Math.ceil(w*factor)*Math.ceil(h*factor)>maxPixels)factor=1;
        if((long)w*h>maxPixels)return Optional.empty();
        BufferedImage crop=new BufferedImage((int)(w*factor),(int)(h*factor),BufferedImage.TYPE_BYTE_GRAY);
        var graphics=crop.createGraphics();graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.drawImage(image,0,0,crop.getWidth(),crop.getHeight(),0,y,w,bottom,null);graphics.dispose();
        Result result;
        try{result=engine.recognize(new Request(crop,page.number(),dpi*factor,"eng",6,Content.PRINTED));}
        finally{crop.flush();}
        List<OcrEvidence.Field> observations=new ArrayList<>();
        if(result.words().size()>20_000)throw new IOException("MRZ retry token budget exceeded");
        for(Word word:result.words()) {
            Box b=word.box();
            if(b.x()<0||b.y()<0||b.x()+b.width()>w*factor+1||b.y()+b.height()>h*factor+1)continue;
            Box source=new Box(b.x()/factor/pointToPixel,(y+b.y()/factor)/pointToPixel,b.width()/factor/pointToPixel,b.height()/factor/pointToPixel);
            observations.add(new OcrEvidence.Field(word.text(),source,word.confidence(),OcrEvidence.Status.REVIEW_REQUIRED,
                    List.of(new OcrEvidence.Observation(result.engine(),word.text(),word.confidence(),6,word.confidenceScope())),
                    "Dedicated MRZ crop retry; compare original evidence",word.confidenceScope(),word.granularity()));
        }
        var evidence=new OcrEvidence(page.number(),dpi,result.engine(),observations,List.of(),List.of("Separate MRZ crop retry; not a replacement for primary OCR"));
        Page decoded=new OcrDocumentAnalyzer().analyze(evidence);
        return Optional.of(new Candidate(new Box(0,y/pointToPixel,w/pointToPixel,h/pointToPixel),
                decoded.fields().stream().filter(f->f.key().startsWith("mrz_")).toList(),
                decoded.validations().stream().filter(v->v.code().startsWith("MRZ_")).toList(),evidence));
    }
}
