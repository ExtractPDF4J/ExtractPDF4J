package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Conservative automatic photographic-page proposals. Only accept a prominent bright quadrilateral
 * against a darker local background (including smooth illumination gradients). No arbitrary crop for ordinary white scans. Orientation uses a
 * bounded local Tesseract OSD probe when requested; uncertainty leaves the image unchanged.
 */
public final class OcrAdaptivePreparation {
    private OcrAdaptivePreparation() {}
    public record Decision(OcrImageOptions options,List<String> transformations) {
        public Decision {transformations=List.copyOf(transformations);}
    }
    public static Decision propose(BufferedImage source,OcrImageOptions explicit,boolean autoBoundary,boolean autoOrientation) {
        List<String> notes=new ArrayList<>();
        List<OcrImageOptions.Point> corners=explicit.documentCorners();
        if(autoBoundary&&corners.isEmpty()) {
            corners=quadrilateral(source);
            if(!corners.isEmpty())notes.add("Automatic bright-page quadrilateral; perspective correction applied");
        }
        boolean illumination=explicit.normalizeIllumination();
        if(autoBoundary&&!illumination&&!corners.isEmpty()) {
            illumination=true;notes.add("Local illumination normalization on detected photographic page");
        }
        int turns=explicit.quarterTurnsClockwise();
        if(autoOrientation&&turns==0) {
            OptionalInt orientation=orientation(source);
            if(orientation.isPresent()&&orientation.getAsInt()!=0) {
                turns=orientation.getAsInt();notes.add("Local Tesseract orientation probe selected rotation "+turns*90+" degrees");
            } else if(orientation.isEmpty())notes.add("Orientation probe unavailable or inconclusive; no rotation applied");
        }
        return new Decision(new OcrImageOptions(turns,illumination,corners,explicit.dewarp()),notes);
    }
    static List<OcrImageOptions.Point> quadrilateral(BufferedImage image) {
        double scale=Math.min(1,400.0/Math.max(image.getWidth(),image.getHeight()));
        int w=Math.max(1,(int)(image.getWidth()*scale)),h=Math.max(1,(int)(image.getHeight()*scale));
        if(w<30||h<30)return List.of();
        BufferedImage small=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g=small.createGraphics();g.drawImage(image,0,0,w,h,null);g.dispose();
        // PDFBox returns TYPE_BYTE_GRAY samples. Reading those via getRGB
        // gamma-expands already encoded PDF luminance, compressing the
        // contrast between pale paper and its backdrop. Use the raster value
        // for grayscale inputs, but keep display luminance for RGB photos.
        boolean graySource=image.getColorModel().getNumColorComponents()==1;
        int n=w*h;byte[] state=new byte[n];int[] luminance=new int[n];int borderCount=0,borderSum=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int value=graySource?small.getRaster().getSample(x,y,0):(small.getRGB(x,y)&255);
            luminance[y*w+x]=value;
            if(value>=170)state[y*w+x]=1;
            if(x<3||x>=w-3||y<3||y>=h-3){borderSum+=value;borderCount++;}
        }
        // A uniformly dark background is the easy case. In a photograph with a
        // smooth shadow the border can be light enough to defeat an absolute
        // threshold. Estimate the local backdrop from all four outside edges.
        // Refuse inconsistent edge estimates, so an ordinary white scan or
        // a busy background does not become a page-cropping suggestion.
        if(borderCount>0&&borderSum/(double)borderCount<=155) {
            var absolute=componentCorners(state,w,h,scale);
            if(!absolute.isEmpty()){small.flush();return absolute;}
        }
        byte[] relative=new byte[n];
        double[] top=new double[w],bottom=new double[w],left=new double[h],right=new double[h];
        for(int x=0;x<w;x++)for(int b=0;b<3;b++){
            top[x]+=luminance[b*w+x]/3.0;
            bottom[x]+=luminance[(h-1-b)*w+x]/3.0;
        }
        for(int y=0;y<h;y++)for(int b=0;b<3;b++){
            left[y]+=luminance[y*w+b]/3.0;
            right[y]+=luminance[y*w+w-1-b]/3.0;
        }
        for(int y=3;y<h-3;y++)for(int x=3;x<w-3;x++){
            double u=x/(double)(w-1),v=y/(double)(h-1);
            double vertical=top[x]*(1-v)+bottom[x]*v;
            double horizontal=left[y]*(1-u)+right[y]*u;
            if(Math.abs(vertical-horizontal)<=20 &&
                    luminance[y*w+x]>=Math.max(vertical,horizontal)+18)
                relative[y*w+x]=1;
        }
        var corners=componentCorners(relative,w,h,scale);
        // A candidate touching the inner safety band can be an ordinary page
        // with an artificial border: never remove source content in that case.
        if(corners.stream().anyMatch(p->p.x()*scale<=4||p.y()*scale<=4||
                p.x()*scale>=w-5||p.y()*scale>=h-5))corners=List.of();
        small.flush();return corners;
    }

    private static List<OcrImageOptions.Point> componentCorners(byte[] state,int w,int h,double scale) {
        int n=w*h;
        int[] queue=new int[n];int maxCount=0;int[] best=null;
        for(int seed=0;seed<n;seed++)if(state[seed]==1) {
            int head=0,tail=1;queue[0]=seed;state[seed]=2;
            int[] extremes={seed,seed,seed,seed};boolean edge=false;
            while(head<tail) {
                int p=queue[head++],x=p%w,y=p/w;
                if(x<2||y<2||x>=w-2||y>=h-2)edge=true;
                if(x+y<extremes[0]%w+extremes[0]/w)extremes[0]=p;
                if(x-y>extremes[1]%w-extremes[1]/w)extremes[1]=p;
                if(x+y>extremes[2]%w+extremes[2]/w)extremes[2]=p;
                if(x-y<extremes[3]%w-extremes[3]/w)extremes[3]=p;
                if(x>0&&state[p-1]==1){state[p-1]=2;queue[tail++]=p-1;}
                if(x+1<w&&state[p+1]==1){state[p+1]=2;queue[tail++]=p+1;}
                if(y>0&&state[p-w]==1){state[p-w]=2;queue[tail++]=p-w;}
                if(y+1<h&&state[p+w]==1){state[p+w]=2;queue[tail++]=p+w;}
            }
            if(!edge&&tail>maxCount){maxCount=tail;best=extremes;}
        }
        if(best==null||maxCount<n*.20||maxCount>n*.93)return List.of();
        double area=0;
        for(int i=0;i<4;i++) {
            int p=best[i],q=best[(i+1)%4],r=best[(i+2)%4];
            int px=p%w,py=p/w,qx=q%w,qy=q/w,rx=r%w,ry=r/w;
            if(Math.hypot(qx-px,qy-py)<Math.min(w,h)*.18||(qx-px)*(ry-qy)-(qy-py)*(rx-qx)<=0)return List.of();
            area+=(double)px*qy-(double)py*qx;
        }
        area/=2;
        // Refuse rounded, irregular, heavily occluded or very sparse bright components.
        if(area<n*.20||maxCount<area*.78||maxCount>area*1.08)return List.of();
        List<OcrImageOptions.Point> corners=new ArrayList<>();
        for(int p:best)corners.add(new OcrImageOptions.Point(p%w/scale,p/w/scale));
        return List.copyOf(corners);
    }
    static OptionalInt orientation(BufferedImage source) {
        String text=probe(source).orElse("");
        var rotate=Pattern.compile("(?m)^Rotate:\\s*(0|90|180|270)\\s*$").matcher(text);
        var confidence=Pattern.compile("(?m)^Orientation confidence:\\s*([0-9]+(?:\\.[0-9]+)?)\\s*$").matcher(text);
        if(!rotate.find()||!confidence.find()||Double.parseDouble(confidence.group(1))<10)return OptionalInt.empty();
        return OptionalInt.of(Integer.parseInt(rotate.group(1))/90);
    }
    static Optional<String> probe(BufferedImage source) {
        java.nio.file.Path input=null,out=null;Process process=null;
        try {
            input=Files.createTempFile("epdf-osd-",".png");out=Files.createTempFile("epdf-osd-",".txt");
            double factor=Math.min(1,1400.0/Math.max(source.getWidth(),source.getHeight()));
            int w=Math.max(1,(int)(source.getWidth()*factor)),h=Math.max(1,(int)(source.getHeight()*factor));
            BufferedImage small=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_GRAY);
            var g=small.createGraphics();g.drawImage(source,0,0,w,h,null);g.dispose();
            try {if(!ImageIO.write(small,"png",input.toFile()))return Optional.empty();}finally{small.flush();}
            process=new ProcessBuilder(System.getProperty("tesseract.bin","tesseract"),input.toString(),"stdout","--psm","0","-l","osd")
                    .redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if(!process.waitFor(8,TimeUnit.SECONDS)||process.exitValue()!=0||Files.size(out)>8192)return Optional.empty();
            return Optional.of(Files.readString(out));
        }catch(IOException|NumberFormatException e){return Optional.empty();}
        catch(InterruptedException e){Thread.currentThread().interrupt();return Optional.empty();}
        finally {
            if(process!=null&&process.isAlive()){process.descendants().forEach(ProcessHandle::destroyForcibly);process.destroyForcibly();}
            try{if(input!=null)Files.deleteIfExists(input);}catch(IOException ignored){}
            try{if(out!=null)Files.deleteIfExists(out);}catch(IOException ignored){}
        }
    }
}
