package com.extractpdf4j.ocr;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import java.awt.image.BufferedImage;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.Box;

/** Bounded local detection of machine-readable codes and isolated square form-mark candidates. */
public final class OcrVisualArtifacts {
    private OcrVisualArtifacts() {}
    public enum Kind { BARCODE, CHECKBOX, MARK_CANDIDATE, VISUAL_REGION_CANDIDATE }
    public record Artifact(Kind kind,String subtype,String value,Box sourceBox,List<OcrImageOptions.Point> landmarks,
                           List<Integer> labelTokenIndices,boolean requiresReview) {
        public Artifact {landmarks=List.copyOf(landmarks);labelTokenIndices=List.copyOf(labelTokenIndices);}
    }
    private static final long MAX_SCAN_PIXELS=5_000_000;
    public static List<Artifact> detect(BufferedImage image,double dpi,OcrEvidence evidence) {
        var out=new ArrayList<Artifact>();
        double scale=72/dpi;
        // Scan a whole-page thumbnail and, on larger pages, four overlapping original-resolution tiles.
        int w=image.getWidth(),h=image.getHeight();
        readBarcodes(image,0,0,w,h,scale,out);
        if((long)w*h>MAX_SCAN_PIXELS) {
            int overlapX=w/12,overlapY=h/12;
            for(int y:new int[]{0,Math.max(0,h/2-overlapY)})for(int x:new int[]{0,Math.max(0,w/2-overlapX)}) {
                if(out.size()>=64)break;
                readBarcodes(image,x,y,Math.min(w-x,w/2+overlapX),Math.min(h-y,h/2+overlapY),scale,out);
            }
        }
        checkboxes(image,scale,evidence,out);
        labelledMarks(image,scale,evidence,out);
        out.addAll(OcrVisualRegions.detect(image,dpi,evidence));
        return List.copyOf(out);
    }
    private static void readBarcodes(BufferedImage image,int x,int y,int w,int h,double unit,List<Artifact> out) {
        double factor=Math.min(1,Math.sqrt(MAX_SCAN_PIXELS/((double)w*h)));
        int sw=Math.max(1,(int)(w*factor)),sh=Math.max(1,(int)(h*factor));
        BufferedImage small=new BufferedImage(sw,sh,BufferedImage.TYPE_INT_RGB);
        var g=small.createGraphics();g.drawImage(image,0,0,sw,sh,x,y,x+w,y+h,null);g.dispose();
        int[] pixels=small.getRGB(0,0,sw,sh,null,0,sw);small.flush();
        var bitmap=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(sw,sh,pixels)));
        Map<DecodeHintType,Object> hints=Map.of(DecodeHintType.TRY_HARDER,true,DecodeHintType.ALSO_INVERTED,true);
        Result[] results;
        try {results=new GenericMultipleBarcodeReader(new MultiFormatReader()).decodeMultiple(bitmap,hints);}
        catch(NotFoundException e){return;}
        for(Result result:results) {
            if(out.size()>=64||result.getText()==null||result.getText().length()>8192)continue;
            var points=result.getResultPoints();if(points==null||points.length==0)continue;
            List<OcrImageOptions.Point> landmarks=Arrays.stream(points).filter(Objects::nonNull)
                    .map(p->new OcrImageOptions.Point((x+p.getX()/factor)*unit,(y+p.getY()/factor)*unit)).toList();
            if(landmarks.isEmpty())continue;
            double left=landmarks.stream().mapToDouble(OcrImageOptions.Point::x).min().orElseThrow(),right=landmarks.stream().mapToDouble(OcrImageOptions.Point::x).max().orElseThrow();
            double top=landmarks.stream().mapToDouble(OcrImageOptions.Point::y).min().orElseThrow(),bottom=landmarks.stream().mapToDouble(OcrImageOptions.Point::y).max().orElseThrow();
            Box box=new Box(left,top,right-left,bottom-top);
            String format=result.getBarcodeFormat().name(),value=result.getText();
            if(out.stream().anyMatch(a->a.kind()==Kind.BARCODE&&a.subtype().equals(format)&&a.value().equals(value)
                    &&Math.abs(a.sourceBox().x()-left)<Math.max(15,box.width()*.3)&&Math.abs(a.sourceBox().y()-top)<Math.max(15,box.height()*.3)))continue;
            // Decoder landmarks are not precise symbol edges, especially for 1D barcodes.
            out.add(new Artifact(Kind.BARCODE,format,value,box,landmarks,List.of(),false));
        }
    }
    /** A labelled ink region is only a candidate; text or decoration may be present. */
    private static void labelledMarks(BufferedImage image,double scale,OcrEvidence evidence,List<Artifact> out) {
        for(int i=0;i<evidence.fields().size()&&out.size()<128;i++) {
            var f=evidence.fields().get(i);
            String label=f.rawText().strip().toLowerCase(Locale.ROOT).replaceAll("[:.]+$","");
            String subtype=Set.of("signature","signed","sign here","holder signature").contains(label)?"SIGNATURE_CANDIDATE":
                    Set.of("stamp","seal","official stamp","official seal").contains(label)?"STAMP_OR_SEAL_CANDIDATE":null;
            if(subtype==null)continue;
            Box b=f.sourceBox();
            // Consider both writing below a prompt and inline form responses.
            for(boolean inline:new boolean[]{false,true}) {
                int x=Math.max(0,(int)Math.ceil((inline?b.x()+b.width()+2:b.x())/scale));
                int y=Math.max(0,(int)Math.ceil((inline?b.y()-b.height():b.y()+b.height())/scale));
                int w=Math.min(image.getWidth()-x,(int)Math.ceil(Math.max(b.width()*2,90)/scale));
                int h=Math.min(image.getHeight()-y,(int)Math.ceil(45/scale));
                if(w<5||h<5)continue;
                Box region=new Box(x*scale,y*scale,w*scale,h*scale);
                boolean overlapsText=false;
                for(int j=0;j<evidence.fields().size();j++)if(j!=i) {
                    var other=evidence.fields().get(j).sourceBox();
                    if(region.contains(other.x()+other.width()/2,other.y()+other.height()/2)){overlapsText=true;break;}
                }
                if(overlapsText)continue;
                int step=Math.max(1,Math.max(w,h)/250),n=0,ink=0;int minX=w,minY=h,maxX=0,maxY=0;
                for(int yy=0;yy<h;yy+=step)for(int xx=0;xx<w;xx+=step) {
                    int rgb=image.getRGB(x+xx,y+yy),gray=(((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;n++;
                    int saturation=Math.max((rgb>>16)&255,Math.max((rgb>>8)&255,rgb&255))
                            -Math.min((rgb>>16)&255,Math.min((rgb>>8)&255,rgb&255));
                    if(gray<125 || (saturation>=90 && gray<190)){ink++;minX=Math.min(minX,xx);minY=Math.min(minY,yy);maxX=Math.max(maxX,xx);maxY=Math.max(maxY,yy);}
                }
                if(n==0||ink/(double)n<.015||ink/(double)n>.55||maxX-minX<8||maxY-minY<5)continue;
                Box mark=new Box((x+minX)*scale,(y+minY)*scale,(maxX-minX+step)*scale,(maxY-minY+step)*scale);
                out.add(new Artifact(Kind.MARK_CANDIDATE,subtype,"INK_OBSERVED",mark,List.of(),List.of(i),true));
                break;
            }
        }
    }
    private static void checkboxes(BufferedImage image,double unit,OcrEvidence evidence,List<Artifact> out) {
        int w=image.getWidth(),h=image.getHeight();double factor=Math.min(1,1600.0/Math.max(w,h));
        int sw=Math.max(1,(int)(w*factor)),sh=Math.max(1,(int)(h*factor));
        BufferedImage small=new BufferedImage(sw,sh,BufferedImage.TYPE_BYTE_GRAY);
        var g=small.createGraphics();g.drawImage(image,0,0,sw,sh,null);g.dispose();
        int size=sw*sh;byte[] state=new byte[size];
        var scan=new LuminanceRows(small);
        for(int yy=0;yy<sh;yy++) {
            int[] row=scan.read(yy);
            for(int xx=0;xx<sw;xx++)if(row[xx]<115)state[yy*sw+xx]=1;
        }
        small.flush();
        int[] queue=new int[size];
        double pointsPerPixel=unit/factor;
        int minSide=Math.max(7,(int)Math.ceil(5/pointsPerPixel)),maxSide=Math.min(100,(int)Math.floor(24/pointsPerPixel));
        if(minSide>maxSide)return;
        for(int seed=0;seed<size&&out.size()<128;seed++) {
            if(state[seed]!=1)continue;
            int head=0,tail=1;queue[0]=seed;state[seed]=2;
            int minX=seed%sw,maxX=minX,minY=seed/sw,maxY=minY;
            while(head<tail) {
                int p=queue[head++],px=p%sw,py=p/sw;
                minX=Math.min(minX,px);maxX=Math.max(maxX,px);minY=Math.min(minY,py);maxY=Math.max(maxY,py);
                if(px>0&&state[p-1]==1){state[p-1]=2;queue[tail++]=p-1;}
                if(px+1<sw&&state[p+1]==1){state[p+1]=2;queue[tail++]=p+1;}
                if(py>0&&state[p-sw]==1){state[p-sw]=2;queue[tail++]=p-sw;}
                if(py+1<sh&&state[p+sw]==1){state[p+sw]=2;queue[tail++]=p+sw;}
            }
            int bw=maxX-minX+1,bh=maxY-minY+1;
            if(bw<minSide||bh<minSide||bw>maxSide||bh>maxSide||Math.min(bw,bh)*1.25<Math.max(bw,bh))continue;
            int edge=Math.max(1,Math.min(bw,bh)/7),top=0,bottom=0,left=0,right=0,ink=0,interior=0;
            for(int xx=minX;xx<=maxX;xx++) {
                for(int d=0;d<edge;d++){if(state[(minY+d)*sw+xx]>0){top++;break;}}
                for(int d=0;d<edge;d++){if(state[(maxY-d)*sw+xx]>0){bottom++;break;}}
            }
            for(int yy=minY;yy<=maxY;yy++) {
                for(int d=0;d<edge;d++){if(state[yy*sw+minX+d]>0){left++;break;}}
                for(int d=0;d<edge;d++){if(state[yy*sw+maxX-d]>0){right++;break;}}
            }
            if(top<bw*.8||bottom<bw*.8||left<bh*.8||right<bh*.8)continue;
            for(int yy=minY+edge;yy<=maxY-edge;yy++)for(int xx=minX+edge;xx<=maxX-edge;xx++){interior++;if(state[yy*sw+xx]>0)ink++;}
            double density=interior==0?1:ink/(double)interior;if(density>.7)continue;
            Box box=new Box(minX*pointsPerPixel,minY*pointsPerPixel,bw*pointsPerPixel,bh*pointsPerPixel);
            List<Integer> labels=new ArrayList<>();
            // Only publish a checkbox candidate if a nearby source text label exists.
            for(int i=0;i<evidence.fields().size();i++) {
                var b=evidence.fields().get(i).sourceBox();
                if(b.x()>=box.x()+box.width()&&b.x()-box.x()-box.width()<Math.max(35,box.width()*4)
                        &&Math.abs(b.y()+b.height()/2-box.y()-box.height()/2)<box.height()*.7)labels.add(i);
            }
            // A right-hand checkbox can have its prompt on the left.
            // Accept only the closest same-row word, with no competing right label.
            if(labels.isEmpty()) {
                int closest=-1;
                double gap=Math.max(20,box.width()*2);
                for(int i=0;i<evidence.fields().size();i++) {
                    Box b=evidence.fields().get(i).sourceBox();
                    double dx=box.x()-b.x()-b.width();
                    if(dx>=0 && dx<gap && Math.abs(b.y()+b.height()/2-box.y()-box.height()/2)<box.height()*.5) {
                        closest=i;
                        gap=dx;
                    }
                }
                if(closest>=0)labels.add(closest);
            }
            if(labels.isEmpty())continue;
            if(out.stream().anyMatch(a->a.kind()==Kind.BARCODE&&a.sourceBox().contains(box.x()+box.width()/2,box.y()+box.height()/2)))continue;
            out.add(new Artifact(Kind.CHECKBOX,"SQUARE_CANDIDATE",density>.07?"MARKED_CANDIDATE":density<.025?"EMPTY_CANDIDATE":"UNCERTAIN",
                    box,List.of(),labels,true));
        }
    }
}
