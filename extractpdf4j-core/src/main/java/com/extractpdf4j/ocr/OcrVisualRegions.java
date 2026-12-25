package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.Box;

/** Conservative source-linked visual candidates; no caption generation or visual-content inference.
 * Detects substantial colored texture and isolated axis-like drawings. Does not classify arbitrary
 * photographs, diagrams or charts; candidates are for review and never suppress OCR text.
 */
public final class OcrVisualRegions {
    private OcrVisualRegions(){}
    public static List<OcrVisualArtifacts.Artifact> detect(BufferedImage image,double dpi,OcrEvidence evidence){
        double scale=Math.min(1,640.0/Math.max(image.getWidth(),image.getHeight()));
        int w=(int)(image.getWidth()*scale),h=(int)(image.getHeight()*scale);
        if(w<80||h<80)return List.of();
        var small=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        var g=small.createGraphics();g.drawImage(image,0,0,w,h,null);g.dispose();
        try{
            double unit=72/(dpi*scale);
            boolean[][] mask=new boolean[h][w];
            var boxes=new ArrayList<Box>();
            evidence.fields().forEach(f->boxes.add(f.sourceBox()));evidence.layout().tables().forEach(t->boxes.add(t.box()));
            for(var b:boxes){
                int x0=clamp((int)Math.floor(b.x()/unit)-2,0,w),y0=clamp((int)Math.floor(b.y()/unit)-2,0,h);
                int x1=clamp((int)Math.ceil((b.x()+b.width())/unit)+2,0,w),y1=clamp((int)Math.ceil((b.y()+b.height())/unit)+2,0,h);
                for(int y=y0;y<y1;y++)Arrays.fill(mask[y],x0,Math.max(x0,x1),true);
            }
            var out=new ArrayList<OcrVisualArtifacts.Artifact>();
            // Group colored, varied tiles. An isolated solid colored logo is not sufficient.
            int tile=16,cols=w/tile,rows=h/tile;
            boolean[][] active=new boolean[rows][cols];
            for(int r=0;r<rows;r++)for(int c=0;c<cols;c++){
                int saturated=0,n=0,min=255,max=0;
                for(int y=r*tile;y<(r+1)*tile;y++)for(int x=c*tile;x<(c+1)*tile;x++){
                    if(mask[y][x])continue;int rgb=small.getRGB(x,y),a=(rgb>>16)&255,b=(rgb>>8)&255,d=rgb&255;
                    int lo=Math.min(a,Math.min(b,d)),hi=Math.max(a,Math.max(b,d)),gray=(a+b+d)/3;
                    if(hi-lo>26&&gray<240&&gray>20)saturated++;n++;min=Math.min(min,gray);max=Math.max(max,gray);
                }
                active[r][c]=n>160&&saturated>=n*.28&&max-min>=35;
            }
            for(int r=0;r<rows;r++)for(int c=0;c<cols;c++)if(active[r][c]){
                var queue=new ArrayDeque<Integer>();queue.add(r*cols+c);active[r][c]=false;
                int n=0,minX=c,maxX=c,minY=r,maxY=r;
                while(!queue.isEmpty()){
                    int q=queue.remove(),x=q%cols,y=q/cols;n++;minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);
                    for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){int xx=x+d[0],yy=y+d[1];if(xx>=0&&xx<cols&&yy>=0&&yy<rows&&active[yy][xx]){active[yy][xx]=false;queue.add(yy*cols+xx);}}
                }
                int bw=maxX-minX+1,bh=maxY-minY+1;
                if(n>=12&&bw>=3&&bh>=3&&n>=bw*bh*.5&&bw*bh<=rows*cols*.8)
                    out.add(artifact("COLORED_PICTURE_CANDIDATE",new Box(minX*tile*unit,minY*tile*unit,bw*tile*unit,bh*tile*unit)));
                if(out.size()>=8)return List.copyOf(out);
            }
            // Find long dark horizontal and vertical joined at a lower-left corner.
            // Require isolated ink in the plot interior and no table overlap.
            boolean[][] dark=new boolean[h][w];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(!mask[y][x]){
                int rgb=small.getRGB(x,y);dark[y][x]=(((rgb>>16)&255)+((rgb>>8)&255)+(rgb&255))/3<105;
            }
            int minAxis=Math.max(35,Math.min(w,h)/8);
            for(int y=minAxis;y<h-2;y++)for(int x=2;x<w-minAxis;x++){
                if(!dark[y][x]||dark[y][x-1])continue;
                int right=x;while(right+1<w&&dark[y][right+1])right++;
                if(right-x<minAxis){x=right;continue;}
                int top=y;while(top>0&&(dark[top-1][x]||dark[top-1][x+1]))top--;
                if(y-top<minAxis){x=right;continue;}
                int ink=0,n=0;
                for(int yy=top+4;yy<y-3;yy+=2)for(int xx=x+4;xx<right-3;xx+=2){n++;if(dark[yy][xx])ink++;}
                if(n>0&&ink>=n*.012&&ink<n*.36){
                    var box=new Box(x*unit,top*unit,(right-x+1)*unit,(y-top+1)*unit);
                    boolean duplicate=out.stream().anyMatch(a->overlaps(a.sourceBox(),box));
                    if(!duplicate)out.add(artifact("AXIS_DRAWING_CANDIDATE",box));
                    if(out.size()>=8)return List.copyOf(out);
                }
                x=right;
            }
            return List.copyOf(out);
        }finally{small.flush();}
    }
    private static boolean overlaps(Box a,Box b){
        return Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()))*Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()))>.3*Math.min(a.width()*a.height(),b.width()*b.height());
    }
    private static int clamp(int v,int min,int max){return Math.max(min,Math.min(max,v));}
    private static OcrVisualArtifacts.Artifact artifact(String subtype,Box b){
        return new OcrVisualArtifacts.Artifact(OcrVisualArtifacts.Kind.VISUAL_REGION_CANDIDATE,subtype,"REGION_OBSERVED",b,List.of(),List.of(),true);
    }
}
