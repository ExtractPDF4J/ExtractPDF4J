package com.extractpdf4j.ocr;

import org.apache.pdfbox.pdmodel.PDDocument;
import com.extractpdf4j.intelligence.ValueNormalization;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Exact, spatially aligned text-layer corroboration of an existing rendered
 * word. Never promotes native-only text or substitutes a differing literal.
 * The original OCR confidence and conflicting attempts remain available. */
public final class OcrNativeWordConsensus {
    private OcrNativeWordConsensus(){}
    private record NativeWord(String text,Box box){}
    private static final int LIMIT=12000;
    public static OcrDocument.Page recover(PDDocument pdf,OcrDocument.Page page,OcrDocumentAnalyzer analyzer,
                                           OcrPageRecovery.Checkpoint checkpoint)throws IOException{
        var evidence=page.evidence();
        var physical=pdf.getPage(page.number()-1);
        var crop=physical.getCropBox();
        if(physical.getRotation()!=0||crop.getLowerLeftX()!=0||crop.getLowerLeftY()!=0||
                !evidence.analysisBoxes().isEmpty()||evidence.fields().size()>4000)return page;
        var targets=new LinkedHashSet<Integer>();
        for(var table:evidence.layout().tables())if(table.kind()==OcrLayout.Kind.RULED_TABLE)
            for(var cell:table.cells())for(int i:cell.tokenIndices()){
                var f=evidence.fields().get(i);
                if(f.status()==OcrEvidence.Status.REVIEW_REQUIRED&&f.granularity()==Granularity.WORD&&
                        f.confidenceScope()==ConfidenceScope.WORD&&f.rawText().codePointCount(0,f.rawText().length())>=3&&
                        f.rawText().codePoints().allMatch(Character::isLetter)&&
                        f.observations().stream().noneMatch(o->o.confidence()>=65&&!f.rawText().equals(o.text())))targets.add(i);
            }
        if(targets.size()>64)return page;
        // Expand exact corroboration to moderately confident rendered numeric
        // literals in structured cells and label/value candidates. This is
        // format-independent; native text must still agree exactly at the
        // rendered word's own location. Do not replace or repair any digit.
        var numeric=new LinkedHashSet<Integer>();
        evidence.layout().tables().stream().filter(t->t.kind()==OcrLayout.Kind.RULED_TABLE)
                .forEach(t->t.cells().forEach(c->numeric.addAll(c.tokenIndices())));
        page.fields().forEach(f->numeric.addAll(f.tokenIndices()));
        for(int i:numeric){
            if(targets.size()>=64)break;
            if(i<0||i>=evidence.fields().size())continue;
            var f=evidence.fields().get(i);
            if(f.confidence()>=65&&f.confidence()<90&&f.granularity()==Granularity.WORD&&
                    f.confidenceScope()==ConfidenceScope.WORD&&
                    ValueNormalization.normalize(f.rawText(),ValueNormalization.Type.MONEY).isPresent()&&
                    f.observations().stream().noneMatch(o->o.confidence()>=65&&!f.rawText().equals(o.text())))targets.add(i);
        }
        if(targets.isEmpty())return page;
        checkpoint.run();
        var nativeWords=new ArrayList<NativeWord>();int[] processed={0};
        var stripper=new PDFTextStripper(){
            @Override protected void processTextPosition(TextPosition p){if(++processed[0]<=LIMIT)super.processTextPosition(p);}
            @Override protected void writeString(String ignored,List<TextPosition> positions){
                for(var p:positions){
                    String raw=p.getUnicode();
                    if(raw==null||raw.isBlank()||p.getDir()!=0||raw.codePoints().anyMatch(Character::isWhitespace))continue;
                    Box b=new Box(p.getXDirAdj(),p.getYDirAdj()-p.getHeightDir(),p.getWidthDirAdj(),p.getHeightDir());
                    if(b.width()>0&&b.height()>0&&nativeWords.size()<LIMIT)nativeWords.add(new NativeWord(raw,b));
                }
            }
        };
        stripper.setStartPage(page.number());stripper.setEndPage(page.number());stripper.setSortByPosition(true);stripper.setSuppressDuplicateOverlappingText(false);
        stripper.getText(pdf);checkpoint.run();
        if(processed[0]>LIMIT||nativeWords.size()>=LIMIT)return page;
        var fields=new ArrayList<>(evidence.fields());int confirmed=0;
        for(int i:targets){
            var f=fields.get(i);
            // Use all native glyphs whose centers occupy the existing
            // rendered word box. No lexical search or arbitrary substring:
            // adjacent text-layer runs can legitimately have no space.
            var b=f.sourceBox();
            var glyphs=nativeWords.stream().filter(w->b.contains(w.box().x()+w.box().width()/2,w.box().y()+w.box().height()/2))
                    .sorted(Comparator.comparingDouble(w->w.box().x())).toList();
            if(glyphs.isEmpty())continue;
            String literal=String.join("",glyphs.stream().map(NativeWord::text).toList());
            Box nativeBox=glyphs.stream().map(NativeWord::box).reduce(OcrNativeWordConsensus::union).orElseThrow();
            if(!literal.equals(f.rawText())||!aligned(b,nativeBox)||fields.stream().anyMatch(v->v!=f&&aligned(v.sourceBox(),nativeBox)))continue;
            // A duplicate/overlaid glyph run, distinct baselines or
            // abnormal gap is not a uniquely corroborating source.
            boolean unique=true;
            for(int j=1;j<glyphs.size();j++){
                var a=glyphs.get(j-1).box();var z=glyphs.get(j).box();
                if(z.x()<a.x()+.5*a.width()||z.x()-a.x()-a.width()>Math.max(2,a.height()*.6)||
                        Math.abs(z.y()+z.height()-a.y()-a.height())>2){unique=false;break;}
            }
            if(!unique)continue;
            var observations=new ArrayList<>(f.observations());
            observations.add(new OcrEvidence.Observation("pdfbox-native-text",literal,-1,0,ConfidenceScope.WORD));
            fields.set(i,new OcrEvidence.Field(f.rawText(),f.sourceBox(),f.confidence(),OcrEvidence.Status.CONFIRMED,observations,
                    "Exact rendered word and independently positioned PDF text agree; original raw OCR score and disagreement retained",
                    f.confidenceScope(),f.granularity(),f.sourcePolygon()));confirmed++;
        }
        if(confirmed==0)return page;
        var revised=new OcrEvidence(evidence.page(),evidence.dpi(),evidence.engine(),fields,evidence.tableRegions(),evidence.warnings(),evidence.layout());
        var next=analyzer.analyze(revised);var attempts=new ArrayList<>(page.recoveryAttempts());
        attempts.add(new OcrPageRecovery.Attempt("PRIMARY_BEFORE_NATIVE_WORD_CONSENSUS",false,evidence,page.fields(),page.classification()));
        attempts.add(new OcrPageRecovery.Attempt("NATIVE_WORD_CONSENSUS",true,next.evidence(),next.fields(),next.classification()));
        var notes=new ArrayList<>(page.preparation());notes.add("Exact PDF text-layer corroboration of "+confirmed+" rendered words; raw OCR confidence unchanged");
        return next.withRecovery(attempts).withPreparation(notes);
    }
    private static Box union(Box a,Box b){double x=Math.min(a.x(),b.x()),y=Math.min(a.y(),b.y());return new Box(x,y,Math.max(a.x()+a.width(),b.x()+b.width())-x,Math.max(a.y()+a.height(),b.y()+b.height())-y);}
    static boolean aligned(Box a,Box b){
        double ix=Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()));
        double iy=Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));
        return ix>=.8*Math.min(a.width(),b.width())&&iy>=.8*Math.min(a.height(),b.height())&&
                Math.abs(a.x()-b.x())<=Math.max(2,.12*Math.max(a.width(),b.width()))&&
                Math.abs(a.x()+a.width()-b.x()-b.width())<=Math.max(2,.12*Math.max(a.width(),b.width()))&&
                Math.abs(a.y()+a.height()-b.y()-b.height())<=Math.max(3,.4*Math.max(a.height(),b.height()));
    }
}
