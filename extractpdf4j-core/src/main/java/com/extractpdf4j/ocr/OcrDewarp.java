package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/** Conservative column-wise curved-text rectification for a common book-page curl.
 * The inverse mapping is y_source = y_rectified + shift(x); it never synthesizes text.
 * Strongly curved, vertical, nonuniform or occluded content is not assumed rectifiable.
 */
public final class OcrDewarp {
    private OcrDewarp(){}
    public record Warp(int width,int height,double quadratic,double linear,int anchors,double fitError) {
        public Warp {
            if(width<1||height<1||!Double.isFinite(quadratic)||!Double.isFinite(linear)||!Double.isFinite(fitError)||anchors<3
                    ||Math.abs(quadratic)+Math.abs(linear)>height*.10)throw new IllegalArgumentException("Invalid or excessive dewarp");
        }
        public double shift(double x){double t=(x-width/2.0)/(width/2.0);return quadratic*t*t+linear*t;}
        public OcrImageOptions.Point source(double x,double y){return new OcrImageOptions.Point(x,y+shift(x));}
        public BufferedImage rectify(BufferedImage source){
            if(source.getWidth()!=width||source.getHeight()!=height)throw new IllegalArgumentException("Dewarp dimensions differ");
            BufferedImage output=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
            for(int x=0;x<width;x++){
                double offset=shift(x);
                for(int y=0;y<height;y++){
                    double v=y+offset;
                    if(v<0||v>height-1){output.setRGB(x,y,0xffffff);continue;}
                    int lo=(int)v;double f=v-lo;int rgb1=source.getRGB(x,lo),rgb2=source.getRGB(x,Math.min(height-1,lo+1)),rgb=0;
                    for(int bit=16;bit>=0;bit-=8)rgb|=(int)Math.round(((rgb1>>bit)&255)*(1-f)+((rgb2>>bit)&255)*f)<<bit;
                    output.setRGB(x,y,rgb);
                }
            }
            return output;
        }
    }
    private record Anchor(double x,double shift,double correlation){}
    /** Estimate a smooth common curvature from independent horizontal ink projections.
     * Requires multiple well-correlated strips on both sides, a strong quadratic fit,
     * and a measurable improvement over linear skew. Uncertain pages are left untouched.
     */
    public static Optional<Warp> detect(BufferedImage source){
        int ow=source.getWidth(),oh=source.getHeight();
        double scale=Math.min(1,1000.0/Math.max(ow,oh));
        int w=(int)(ow*scale),h=(int)(oh*scale);
        if(w<180||h<180)return Optional.empty();
        BufferedImage small=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_GRAY);
        var g=small.createGraphics();g.drawImage(source,0,0,w,h,null);g.dispose();
        try {
            final int strips=9;
            double[][] projection=new double[strips][h];
            int[] ink=new int[strips];
            int margin=Math.max(5,(int)(h*.08));
            int[] hist=new int[256];
            for(int y=0;y<h;y+=2)for(int x=0;x<w;x+=2)hist[small.getRGB(x,y)&255]++;
            long n=0;for(int v:hist)n+=v;long sum=0;int background=255;
            for(int v=0;v<256;v++){sum+=hist[v];if(sum>=n*.72){background=v;break;}}
            int threshold=Math.max(30,Math.min(195,background-45));
            for(int i=0;i<strips;i++){
                int x0=i*w/strips+3,x1=(i+1)*w/strips-3;
                for(int y=margin;y<h-margin;y++){
                    int count=0;for(int x=x0;x<x1;x++)if((small.getRGB(x,y)&255)<threshold)count++;
                    projection[i][y]=count/(double)Math.max(1,x1-x0);ink[i]+=count;
                }
                projection[i]=smooth(projection[i]);
            }
            int c=strips/2;
            if(ink[c]<100)return Optional.empty();
            // A mostly full-width line produces multiple nonblank rows in the central strip.
            int peakCount=0;
            for(int y=margin+3;y<h-margin-3;y++)if(projection[c][y]>.04&&projection[c][y]>=projection[c][y-1]&&projection[c][y]>projection[c][y+1])peakCount++;
            if(peakCount<4)return Optional.empty();
            int maxShift=Math.min(65,Math.max(6,(int)(h*.06)));
            List<Anchor> anchors=new ArrayList<>();
            anchors.add(new Anchor(0,0,1));
            for(int i=0;i<strips;i++)if(i!=c&&ink[i]>Math.max(60,ink[c]*.18)){
                double best=-1;int offset=0;
                double[] correlations=new double[maxShift*2+1];
                for(int s=-maxShift;s<=maxShift;s++){
                    double corr=correlation(projection[c],projection[i],s,margin+maxShift,h-margin-maxShift);
                    correlations[s+maxShift]=corr;if(corr>best){best=corr;offset=s;}
                }
                double competing=-1;
                for(int s=-maxShift;s<=maxShift;s++)if(Math.abs(s-offset)>5)competing=Math.max(competing,correlations[s+maxShift]);
                if(best>=.40&&best-competing>=.035&&Math.abs(offset)<maxShift){
                    double x=(i+.5)/strips*2-1;
                    anchors.add(new Anchor(x,offset,best));
                }
            }
            if(anchors.size()<6||anchors.stream().filter(a->a.x<-.20).count()<2||anchors.stream().filter(a->a.x>.20).count()<2)return Optional.empty();
            // least squares y=a*x^2+b*x with origin at centre strip.
            double sx4=0,sx3=0,sx2=0,syx2=0,syx=0;
            for(var a:anchors){double x=a.x,y=a.shift;sx4+=x*x*x*x;sx3+=x*x*x;sx2+=x*x;syx2+=y*x*x;syx+=y*x;}
            double det=sx4*sx2-sx3*sx3;if(Math.abs(det)<1e-6)return Optional.empty();
            double quadratic=(syx2*sx2-syx*sx3)/det,linear=(syx*sx4-syx2*sx3)/det;
            double err=0,linearErr=0,b=syx/sx2;
            for(var a:anchors){double x=a.x,y=a.shift;err+=Math.pow(y-(quadratic*x*x+linear*x),2);linearErr+=Math.pow(y-b*x,2);}
            double rmse=Math.sqrt(err/anchors.size());
            if(Math.abs(quadratic)<3.0||Math.abs(quadratic)+Math.abs(linear)>maxShift*1.35||rmse>Math.max(1.8,Math.abs(quadratic)*.14)||err>linearErr*.30)return Optional.empty();
            // Guard against substantial cropping of ink at the source boundaries.
            if(Math.abs(quadratic)+Math.abs(linear)>h*.075)return Optional.empty();
            int lostInk=0;
            for(int x=0;x<w;x++){
                double t=(x-w/2.0)/(w/2.0),shift=quadratic*t*t+linear*t;
                int lost=(int)Math.ceil(Math.abs(shift));
                int from=shift>=0?0:h-lost,to=shift>=0?lost:h;
                for(int y=from;y<to;y++)if((small.getRGB(x,y)&255)<threshold&&++lostInk>12)return Optional.empty();
            }
            return Optional.of(new Warp(ow,oh,quadratic/scale,linear/scale,anchors.size(),rmse/scale));
        }finally{small.flush();}
    }
    private static double[] smooth(double[] a){
        double[] out=new double[a.length];
        for(int i=1;i<a.length-1;i++)out[i]=(a[i-1]+2*a[i]+a[i+1])/4;
        return out;
    }
    private static double correlation(double[] a,double[] b,int offset,int start,int end){
        if(end<=start+20)return -1;
        double ab=0,aa=0,bb=0,sa=0,sb=0;int n=end-start;
        for(int y=start;y<end;y++){double x=a[y],z=b[y+offset];sa+=x;sb+=z;aa+=x*x;bb+=z*z;ab+=x*z;}
        double av=aa-sa*sa/n,bv=bb-sb*sb/n;
        return av>1e-8&&bv>1e-8?(ab-sa*sb/n)/Math.sqrt(av*bv):-1;
    }
}
