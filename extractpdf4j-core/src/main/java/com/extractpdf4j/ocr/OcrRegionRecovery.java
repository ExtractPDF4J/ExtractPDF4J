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
    private static final int MAX_CROPS=6;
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
        // If a neural line spans multiple ruled cells, retry the intersecting
        // areas independently. Never guess how its words map to the grid.
        Set<OcrEvidence.Field> spanning=new HashSet<>();
        for(var f:weak){
            if(f.granularity()!=Granularity.LINE)continue;
            var b=f.sourceBox();
            var cells=evidence.layout().tables().stream().filter(t->t.kind()==OcrLayout.Kind.RULED_TABLE)
                    .flatMap(t->t.cells().stream()).map(OcrLayout.Cell::box)
                    .filter(c->substantialLineIntersection(b,c)).distinct().toList();
            if(cells.size()<2)continue;
            spanning.add(f);
            int padding=(int)Math.max(4,b.height()*scale*.3);
            for(Box cell:cells){
                var region=clip(image,(int)(b.x()*scale)-padding,(int)(b.y()*scale)-padding,
                        (int)Math.ceil((b.x()+b.width())*scale)+padding,(int)Math.ceil((b.y()+b.height())*scale)+padding);
                add(out,withinCell(region,cell,scale));
                if(out.size()>=4)break;
            }
            if(out.size()>=4)break;
        }
        int weakLimit=Math.min(MAX_CROPS,out.size()+2);
        for(var f:weak){
            if(spanning.contains(f))continue;
            var b=f.sourceBox();var bounds=new Box(b.x(),b.y(),b.width(),b.height());
            Box cell=cellAt(evidence.layout(),b.x()+b.width()/2,b.y()+b.height()/2);
            for(var other:fields){
                var a=other.sourceBox();
                if(Math.abs(a.y()+a.height()/2-(b.y()+b.height()/2))>Math.max(a.height(),b.height())*.75)continue;
                if(!Objects.equals(cell,cellAt(evidence.layout(),a.x()+a.width()/2,a.y()+a.height()/2)))continue;
                if(a.x()>b.x()+b.width()+b.height()*2.5||a.x()+a.width()<b.x()-b.height()*2.5)continue;
                double x=Math.min(bounds.x(),a.x()),y=Math.min(bounds.y(),a.y());
                bounds=new Box(x,y,Math.max(bounds.x()+bounds.width(),a.x()+a.width())-x,Math.max(bounds.y()+bounds.height(),a.y()+a.height())-y);
            }
            int padding=(int)Math.max(8,b.height()*scale*.8);
            add(out,withinCell(clip(image,(int)(bounds.x()*scale)-padding,(int)(bounds.y()*scale)-padding,(int)Math.ceil((bounds.x()+bounds.width())*scale)+padding,(int)Math.ceil((bounds.y()+bounds.height())*scale)+padding),cell,scale));
            if(out.size()>=weakLimit)break;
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
        int start=-1,lastText=-1;
        int[] columns=new int[w];
        for(int y=3;y<=h-3;y++){
            int count=0,l=w,r=0,transitions=0;boolean previous=false;
            for(int x=3;x<w-3;x++){
                int bg=background[y/tile][x/tile];
                boolean dark=y<h-3&&!covered[y][x]&&gray[y][x]<=220&&gray[y][x]<=bg-23;
                if(dark){count++;l=Math.min(l,x);r=Math.max(r,x);}
                if(dark&&!previous)transitions++;previous=dark;
            }
            boolean textLike=count>=4&&count<w*.5&&transitions>=3&&r-l>=12;
            if(textLike){
                if(start<0)start=y;
                for(int x=l;x<=r;x++)if(!covered[y][x]&&gray[y][x]<=220&&gray[y][x]<=background[y/tile][x/tile]-23)columns[x]++;
                lastText=y;
            }
            // Bridge a short break between disconnected pen strokes, but
            // never join separated lines without a bounded ink run.
            if(!textLike&&start>=0&&(y-lastText>2||y==h-3)){
                int rows=lastText-start+1;
                if(rows>=3&&rows<=Math.max(14,h/12)){
                    // Separate wide gutters rather than treating every line across the page
                    // as one crop. Small word/pen gaps remain connected.
                    int gap=Math.max(12,rows*3),left=-1,right=-1,ink=0;
                    for(int x=0;x<=w;x++){
                        if(x<w&&columns[x]>0){
                            if(left>=0&&x-right>gap){
                                addInkRun(out,image,evidence,scale,step,start,lastText,left,right,ink);
                                left=-1;ink=0;
                            }
                            if(left<0)left=x;
                            right=x;ink+=columns[x];
                        }
                        if(x==w&&left>=0)addInkRun(out,image,evidence,scale,step,start,lastText,left,right,ink);
                        if(out.size()>=MAX_CROPS)break;
                    }
                    if(out.size()>=MAX_CROPS)break;
                }
                start=-1;lastText=-1;Arrays.fill(columns,0);
            }
        }
        return out;
    }
    private static void addInkRun(List<Crop> out,BufferedImage image,OcrEvidence evidence,double scale,int step,
                                  int top,int bottom,int left,int right,int ink){
        int rows=bottom-top+1;
        if(right-left<18||ink/(double)(rows*(right-left+1))>=.55)return;
        Box cell=cellAt(evidence.layout(),(left+right)*step/(2*scale),(top+bottom)*step/(2*scale));
        add(out,withinCell(clip(image,(left-5)*step,(top-5)*step,(right+6)*step,(bottom+6)*step),cell,scale));
    }
    private static boolean substantialLineIntersection(Box line,Box cell){
        double width=Math.max(0,Math.min(line.x()+line.width(),cell.x()+cell.width())-Math.max(line.x(),cell.x()));
        double height=Math.max(0,Math.min(line.y()+line.height(),cell.y()+cell.height())-Math.max(line.y(),cell.y()));
        return width>=Math.max(3,Math.min(line.width(),cell.width())*.2)
                &&height>=Math.min(line.height(),cell.height())*.5;
    }
    /** Source-space cell interiors prevent retries from mixing neighbouring amounts/labels.
     * Unknown layout remains eligible for the independent spatial-gutter heuristic. */
    private static Box cellAt(OcrLayout layout,double x,double y){
        return layout.tables().stream().filter(t->t.kind()==OcrLayout.Kind.RULED_TABLE)
                .flatMap(t->t.cells().stream()).map(OcrLayout.Cell::box)
                .filter(b->b.contains(x,y)).min(Comparator.comparingDouble(b->b.width()*b.height())).orElse(null);
    }
    private static Crop withinCell(Crop crop,Box cell,double scale){
        if(cell==null)return crop;
        // Keep ruled lines out of the crop where possible; never cross a source cell boundary.
        int x=Math.max(crop.x,(int)Math.ceil(cell.x()*scale)+2),y=Math.max(crop.y,(int)Math.ceil(cell.y()*scale)+2);
        int right=Math.min(crop.x+crop.w,(int)Math.floor((cell.x()+cell.width())*scale)-2);
        int bottom=Math.min(crop.y+crop.h,(int)Math.floor((cell.y()+cell.height())*scale)-2);
        return new Crop(x,y,right-x,bottom-y);
    }
    private static Crop clip(BufferedImage image,int x0,int y0,int x1,int y1){
        x0=Math.max(0,x0);y0=Math.max(0,y0);x1=Math.min(image.getWidth(),x1);y1=Math.min(image.getHeight(),y1);
        return new Crop(x0,y0,x1-x0,y1-y0);
    }
    private static void add(List<Crop> crops,Crop c){
        if(crops.size()>=MAX_CROPS||c.w<20||c.h<10||(long)c.w*c.h>2_000_000)return;
        for(var p:crops){long area=(long)Math.max(0,Math.min(p.x+p.w,c.x+c.w)-Math.max(p.x,c.x))*Math.max(0,Math.min(p.y+p.h,c.y+c.h)-Math.max(p.y,c.y));if(area>.4*Math.min((long)p.w*p.h,(long)c.w*c.h))return;}
        crops.add(c);
    }
}
