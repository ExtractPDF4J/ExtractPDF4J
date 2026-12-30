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
        if(autoBoundary && !illumination && unevenPaper(source)) {
            illumination=true;
            notes.add("Uneven paper brightness detected without a page border, normalizing illumination");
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
    /**
     * Default parser path: rectify only a strongly supported photographic
     * boundary. Explicit image options take precedence, and an ordinary scan
     * with uneven illumination alone is left unchanged. No extra OCR pass.
     */
    public static Decision proposePhotograph(BufferedImage source,OcrImageOptions explicit){
        if(explicit.quarterTurnsClockwise()!=0||explicit.normalizeIllumination()||
                !explicit.documentCorners().isEmpty()||explicit.dewarp())
            return new Decision(explicit,List.of());
        var corners=quadrilateral(source);
        if(corners.isEmpty())return new Decision(explicit,List.of());
        return new Decision(new OcrImageOptions(0,true,corners,false),
                List.of("Automatic bright-page quadrilateral; perspective correction applied",
                        "Local illumination normalization on detected photographic page"));
    }

    // Sample a fixed grid of tile upper quartiles. Text occupies a minority
    // of each paper tile. Require a broad gradient, not a single dark logo.
    static boolean unevenPaper(BufferedImage source) {
        int w=source.getWidth(),h=source.getHeight();
        if(Math.min(w,h)<128)return false;
        int[] tiles=new int[64],samples=new int[64];
        int chromatic=0;
        for(int tile=0;tile<64;tile++) {
            for(int k=0;k<64;k++) {
                int x=(tile%8)*8+k%8,y=(tile/8)*8+k/8;
                int rgb=source.getRGB((int)((x+.5)*w/64),(int)((y+.5)*h/64));
                int r=(rgb>>16)&255,g=(rgb>>8)&255,b=rgb&255;
                if(Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))>36)chromatic++;
                samples[k]=(30*r+59*g+11*b)/100;
            }
            Arrays.sort(samples);
            tiles[tile]=samples[48];
        }
        Arrays.sort(tiles);
        return chromatic<410 && tiles[9]>=95 && tiles[54]>=210 && tiles[54]-tiles[9]>=36;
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
            if(!absolute.isEmpty()){
                var refined=refineBoundary(absolute,luminance,w,h,scale);
                if(!refined.isEmpty()){small.flush();return refined;}
            }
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
        var refined=refineBoundary(corners,luminance,w,h,scale);
        small.flush();return refined;
    }

    private record EdgeSample(double t,double offset){}
    private record EdgeLine(double x,double y,double dx,double dy){}
    /**
     * A thresholded bright component is only a seed: under a shadow it can
     * stop well inside the paper. Search outward along edge normals for the
     * dark-to-light paper boundary, then fit a supported straight line.
     * Refuse weak/ambiguous edges rather than using an inward crop.
     */
    private static List<OcrImageOptions.Point> refineBoundary(List<OcrImageOptions.Point> seed,
            int[] luminance,int w,int h,double scale) {
        if(seed.size()!=4)return List.of();
        List<EdgeLine> edges=new ArrayList<>(4);
        int radius=Math.max(6,(int)(Math.min(w,h)*.20));
        for(int i=0;i<4;i++){
            var p=seed.get(i);var q=seed.get((i+1)%4);
            double x=p.x()*scale,y=p.y()*scale,dx=(q.x()-p.x())*scale,dy=(q.y()-p.y())*scale;
            double length=Math.hypot(dx,dy),nx=-dy/length,ny=dx/length;
            List<EdgeSample> samples=new ArrayList<>();
            for(int k=0;k<25;k++){
                double t=.08+.84*k/24.0,sx=x+t*dx,sy=y+t*dy;
                double best=9;int offset=0;
                for(int j=-radius;j<=4;j++){
                    double dark=sample(luminance,w,h,sx+(j-2)*nx,sy+(j-2)*ny);
                    double light=sample(luminance,w,h,sx+(j+2)*nx,sy+(j+2)*ny);
                    if(dark<0||light<0)continue;
                    double gradient=light-dark;
                    if(gradient>best){best=gradient;offset=j;}
                }
                if(best>9)samples.add(new EdgeSample(t,offset));
            }
            // Deterministic, bounded robust fit; isolated letters or shadow
            // transitions cannot win without supporting the length of the edge.
            List<EdgeSample> best=List.of();double bestError=Double.POSITIVE_INFINITY;
            for(int a=0;a<samples.size();a++)for(int b=a+1;b<samples.size();b++){
                EdgeSample first=samples.get(a),last=samples.get(b);
                if(last.t()-first.t()<.4)continue;
                double slope=(last.offset()-first.offset())/(last.t()-first.t());
                double intercept=first.offset()-slope*first.t();
                List<EdgeSample> inliers=new ArrayList<>();double error=0;
                for(var v:samples){
                    double residual=Math.abs(v.offset()-(intercept+slope*v.t()));
                    if(residual<=2.5){inliers.add(v);error+=residual;}
                }
                if(inliers.size()>best.size()||inliers.size()==best.size()&&error<bestError){best=inliers;bestError=error;}
            }
            if(best.size()<15||best.get(0).t()>.28||best.get(best.size()-1).t()<.72)return List.of();
            double meanT=best.stream().mapToDouble(EdgeSample::t).average().orElseThrow();
            double meanOffset=best.stream().mapToDouble(EdgeSample::offset).average().orElseThrow();
            double numerator=0,denominator=0;
            for(var v:best){numerator+=(v.t()-meanT)*(v.offset()-meanOffset);denominator+=Math.pow(v.t()-meanT,2);}
            double slope=numerator/denominator,intercept=meanOffset-slope*meanT;
            // Retain a small outside safety margin for antialiasing and edge ink.
            intercept-=2;
            edges.add(new EdgeLine(x+intercept*nx,y+intercept*ny,dx+slope*nx,dy+slope*ny));
        }
        List<OcrImageOptions.Point> corners=new ArrayList<>(4);
        for(int i=0;i<4;i++){
            var a=edges.get((i+3)%4);var b=edges.get(i);
            double det=a.dx()*b.dy()-a.dy()*b.dx();
            if(Math.abs(det)<1)return List.of();
            double t=((b.x()-a.x())*b.dy()-(b.y()-a.y())*b.dx())/det;
            double x=a.x()+t*a.dx(),y=a.y()+t*a.dy();
            if(x<1||y<1||x>w-2||y>h-2)return List.of();
            corners.add(new OcrImageOptions.Point(x/scale,y/scale));
        }
        // Reject malformed intersections and any fitted boundary that cuts
        // appreciably inside the original connected paper component.
        for(int i=0;i<4;i++){
            var a=corners.get(i);var b=corners.get((i+1)%4);
            var c=corners.get((i+2)%4);
            double dx=b.x()-a.x(),dy=b.y()-a.y(),length=Math.hypot(dx,dy);
            if(length<Math.min(w,h)*.18/scale||dx*(c.y()-b.y())-dy*(c.x()-b.x())<=0)return List.of();
            for(var p:seed)if((dx*(p.y()-a.y())-dy*(p.x()-a.x()))/length < -3/scale)return List.of();
        }
        return List.copyOf(corners);
    }
    private static double sample(int[] luminance,int w,int h,double x,double y){
        int ix=(int)Math.round(x),iy=(int)Math.round(y);
        return ix<0||iy<0||ix>=w||iy>=h?-1:luminance[iy*w+ix];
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
    private record Orientation(int turns,double confidence) {}

    private static Optional<Orientation> proposal(String text) {
        var rotate=Pattern.compile("(?m)^Rotate: +([0-9]+) *$").matcher(text);
        var confidence=Pattern.compile("(?m)^Orientation confidence: +([0-9]+(?:[.][0-9]+)?) *$").matcher(text);
        if(!rotate.find()||!confidence.find())return Optional.empty();
        try {
            int degrees=Integer.parseInt(rotate.group(1));
            double score=Double.parseDouble(confidence.group(1));
            if(degrees>270 || degrees%90!=0 || !Double.isFinite(score))return Optional.empty();
            return Optional.of(new Orientation(degrees/90,score));
        } catch(NumberFormatException invalid) {
            return Optional.empty();
        }
    }

    static OptionalInt orientation(BufferedImage source) {
        return selectOrientation(probe(source).orElse(""),turns->probe(source,turns).orElse(""));
    }

    static OptionalInt selectOrientation(String observed,java.util.function.IntFunction<String> confirm) {
        var first=proposal(observed);
        if(first.isEmpty())return OptionalInt.empty();
        var candidate=first.get();
        if(candidate.confidence()>=10)return OptionalInt.of(candidate.turns());
        if(candidate.turns()==0 || candidate.confidence()<3 || Thread.currentThread().isInterrupted())
            return OptionalInt.empty();
        // Require the proposed upright view to agree after resampling.
        // Probe the bounded preview only. Apply geometry once to the original.
        var second=proposal(confirm.apply(candidate.turns()));
        if(second.isEmpty() || second.get().turns()!=0 || second.get().confidence()<3 ||
                second.get().confidence()+candidate.confidence()<9)return OptionalInt.empty();
        return OptionalInt.of(candidate.turns());
    }

    static Optional<String> probe(BufferedImage source) {return probe(source,0);}

    private static Optional<String> probe(BufferedImage source,int turns) {
        java.nio.file.Path input=null,out=null;Process process=null;
        try {
            input=Files.createTempFile("epdf-osd-",".png");out=Files.createTempFile("epdf-osd-",".txt");
            double factor=Math.min(turns==0?1:1.3,(turns==0?1400.0:1800.0)/Math.max(source.getWidth(),source.getHeight()));
            int w=Math.max(1,(int)(source.getWidth()*factor)),h=Math.max(1,(int)(source.getHeight()*factor));
            BufferedImage small=new BufferedImage(turns%2==0?w:h,turns%2==0?h:w,BufferedImage.TYPE_BYTE_GRAY);
            var g=small.createGraphics();
            if(turns!=0) {
                g.translate(small.getWidth()/2.0,small.getHeight()/2.0);
                g.rotate(turns*Math.PI/2);
                g.translate(-w/2.0,-h/2.0);
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            }
            g.drawImage(source,0,0,w,h,null);
            g.dispose();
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
