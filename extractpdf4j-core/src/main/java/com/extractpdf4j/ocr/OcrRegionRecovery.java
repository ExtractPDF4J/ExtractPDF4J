package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Optional mixed-content crop recognition. All crop transcriptions are independent review
 * candidates with source coordinates; a neural observation never silently replaces the primary text.
 */
public final class OcrRegionRecovery {
    private OcrRegionRecovery(){}
    private record Crop(int x,int y,int w,int h){}
    public static OcrDocument.Page recover(BufferedImage image,double dpi,OcrDocument.Page page,OcrEngine provider,
            String language,OcrDocumentAnalyzer analyzer,OcrPageRecovery.Checkpoint checkpoint)throws IOException{
        if(!provider.supportedContent().contains(Content.MIXED))throw new IllegalArgumentException("Mixed-content OCR provider required");
        var crops=candidates(image,dpi,page.evidence());
        var attempts=new ArrayList<>(page.recoveryAttempts());
        var notes=new ArrayList<>(page.preparation());
        int completed=0;
        for(var crop:crops){
            checkpoint.run();
            try{
                var sub=image.getSubimage(crop.x,crop.y,crop.w,crop.h);
                var options=new OcrOptions(false,false,false,75,0,7,2_000_000,Content.MIXED);
                var result=new OcrPipeline(provider,List.of(),options,new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false)
                        .recognize(sub,page.number(),dpi,language,6).evidence();
                if(result.fields().isEmpty())continue;
                double dx=crop.x*72/dpi,dy=crop.y*72/dpi;
                java.util.function.Function<Box,Box> move=b->new Box(b.x()+dx,b.y()+dy,b.width(),b.height());
                java.util.function.Function<OcrImageOptions.Point,OcrImageOptions.Point> movePoint=p->new OcrImageOptions.Point(p.x()+dx,p.y()+dy);
                var fields=result.fields().stream().map(f->new OcrEvidence.Field(f.rawText(),move.apply(f.sourceBox()),f.confidence(),
                        OcrEvidence.Status.REVIEW_REQUIRED,f.observations(),"Independent mixed-content crop observation; verify with source",f.confidenceScope(),f.granularity(),f.sourcePolygon().stream().map(movePoint).toList())).toList();
                var layout=result.layout().mapGeometry(move,b->List.of(movePoint.apply(new OcrImageOptions.Point(b.x(),b.y())),movePoint.apply(new OcrImageOptions.Point(b.x()+b.width(),b.y())),movePoint.apply(new OcrImageOptions.Point(b.x()+b.width(),b.y()+b.height())),movePoint.apply(new OcrImageOptions.Point(b.x(),b.y()+b.height()))));
                var translated=new OcrEvidence(page.number(),dpi,result.engine(),fields,result.tableRegions().stream().map(move).toList(),result.warnings(),layout);
                var candidate=analyzer.analyze(translated);
                attempts.add(new OcrPageRecovery.Attempt("MIXED_CONTENT_REGION",false,candidate.evidence(),candidate.fields(),candidate.classification()));completed++;
            }catch(IOException e){if(Thread.currentThread().isInterrupted())throw e;notes.add("Mixed-content crop provider unavailable; original evidence retained");break;}
        }
        if(completed>0)notes.add("Independent mixed-content crop observations available for review ("+completed+")");
        return page.withRecovery(attempts).withPreparation(notes);
    }
    private static List<Crop> candidates(BufferedImage image,double dpi,OcrEvidence evidence){
        var out=new ArrayList<Crop>();double scale=dpi/72;
        // First take weak existing OCR lines, preserving their surrounding context.
        var fields=evidence.fields();
        var weak=fields.stream().filter(f->f.confidence()<65||f.status()==OcrEvidence.Status.REVIEW_REQUIRED).sorted(Comparator.comparingDouble(OcrEvidence.Field::confidence)).limit(16).toList();
        for(var f:weak){
            var b=f.sourceBox();var bounds=new Box(b.x(),b.y(),b.width(),b.height());
            for(var other:fields){
                var a=other.sourceBox();
                if(Math.abs(a.y()+a.height()/2-(b.y()+b.height()/2))>Math.max(a.height(),b.height())*.75)continue;
                if(a.x()>b.x()+b.width()+b.height()*5||a.x()+a.width()<b.x()-b.height()*5)continue;
                double x=Math.min(bounds.x(),a.x()),y=Math.min(bounds.y(),a.y());
                bounds=new Box(x,y,Math.max(bounds.x()+bounds.width(),a.x()+a.width())-x,Math.max(bounds.y()+bounds.height(),a.y()+a.height())-y);
            }
            int padding=(int)Math.max(8,b.height()*scale*.8);
            add(out,clip(image,(int)(bounds.x()*scale)-padding,(int)(bounds.y()*scale)-padding,(int)Math.ceil((bounds.x()+bounds.width())*scale)+padding,(int)Math.ceil((bounds.y()+bounds.height())*scale)+padding));
            if(out.size()==2)break;
        }
        // Bounded thumbnail scan for text-like horizontal runs with ink but no primary tokens.
        int step=Math.max(1,(int)Math.ceil(Math.max(image.getWidth(),image.getHeight())/650.0));
        int w=image.getWidth()/step,h=image.getHeight()/step;
        if(w<40||h<40)return out;
        boolean[][] covered=new boolean[h][w];
        for(var f:fields){
            var b=f.sourceBox();
            int x0=Math.max(0,(int)(b.x()*scale/step)-2),x1=Math.min(w,(int)Math.ceil((b.x()+b.width())*scale/step)+2);
            int y0=Math.max(0,(int)(b.y()*scale/step)-2),y1=Math.min(h,(int)Math.ceil((b.y()+b.height())*scale/step)+2);
            for(int y=y0;y<y1;y++)Arrays.fill(covered[y],Math.min(x0,w),Math.max(Math.min(x0,w),x1),true);
        }
        // Estimate local paper brightness from the upper percentile of bounded
        // thumbnail tiles. This admits pale or colored pen strokes against
        // their own background instead of relying on a global black cutoff.
        int tile=24,tilesX=(w+tile-1)/tile,tilesY=(h+tile-1)/tile;
        int[][] background=new int[tilesY][tilesX];
        int[][] gray=new int[h][w];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int rgb=image.getRGB(x*step,y*step);
            gray[y][x]=(((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;
        }
        for(int ty=0;ty<tilesY;ty++)for(int tx=0;tx<tilesX;tx++){
            int[] histogram=new int[256];int count=0;
            for(int y=ty*tile;y<Math.min(h,(ty+1)*tile);y++)
                for(int x=tx*tile;x<Math.min(w,(tx+1)*tile);x++){histogram[gray[y][x]]++;count++;}
            int cumulative=0;
            for(int value=0;value<256;value++){
                cumulative+=histogram[value];
                if(cumulative>=count*.80){background[ty][tx]=value;break;}
            }
        }
        int start=-1,left=w,right=0,ink=0,lastText=-1;
        for(int y=3;y<=h-3;y++){
            int count=0,l=w,r=0,transitions=0;boolean previous=false;
            for(int x=3;x<w-3;x++){
                int bg=background[y/tile][x/tile];
                boolean dark=y<h-3&&!covered[y][x]&&gray[y][x]<=220&&gray[y][x]<=bg-23;
                if(dark){count++;l=Math.min(l,x);r=Math.max(r,x);}
                if(dark&&!previous)transitions++;previous=dark;
            }
            boolean textLike=count>=4&&count<w*.5&&transitions>=3&&r-l>=12;
            if(textLike){if(start<0)start=y;left=Math.min(left,l);right=Math.max(right,r);ink+=count;lastText=y;}
            // Bridge a short break between disconnected pen strokes, but
            // never join separated lines without a bounded ink run.
            if(!textLike&&start>=0&&(y-lastText>2||y==h-3)){
                int rows=lastText-start+1;
                if(rows>=3&&rows<=Math.max(14,h/12)&&right-left>=18&&ink/(double)(rows*Math.max(1,right-left))<.55){
                    add(out,clip(image,(left-5)*step,(start-5)*step,(right+6)*step,(lastText+6)*step));
                    if(out.size()>=3)break;
                }
                start=-1;left=w;right=0;ink=0;lastText=-1;
            }
        }
        return out;
    }
    private static Crop clip(BufferedImage image,int x0,int y0,int x1,int y1){
        x0=Math.max(0,x0);y0=Math.max(0,y0);x1=Math.min(image.getWidth(),x1);y1=Math.min(image.getHeight(),y1);
        return new Crop(x0,y0,x1-x0,y1-y0);
    }
    private static void add(List<Crop> crops,Crop c){
        if(c.w<20||c.h<10||(long)c.w*c.h>2_000_000)return;
        for(var p:crops){long area=(long)Math.max(0,Math.min(p.x+p.w,c.x+c.w)-Math.max(p.x,c.x))*Math.max(0,Math.min(p.y+p.h,c.y+c.h)-Math.max(p.y,c.y));if(area>.4*Math.min((long)p.w*p.h,(long)c.w*c.h))return;}
        crops.add(c);
    }
}
