package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Local, non-generative recovery transforms. Every candidate preserves pixel-to-source geometry. */
public final class OcrImageEnhancement {
    private OcrImageEnhancement(){}
    public enum Strategy { LOCAL_CONTRAST, DETAIL, UPSCALE }
    public record Enhanced(BufferedImage image,double scaleX,double scaleY,Strategy strategy) implements AutoCloseable {
        @Override public void close(){image.flush();}
    }
    public static Enhanced upscale(BufferedImage source,int desiredScale,long maxPixels){
        int w=source.getWidth(),h=source.getHeight(),factor=Math.min(3,Math.max(1,desiredScale));
        while(factor>1&&(long)w*h*factor*factor>maxPixels)factor--;
        if((long)w*h>maxPixels)throw new IllegalArgumentException("Image enhancement exceeds pixel budget");
        BufferedImage larger=new BufferedImage(w*factor,h*factor,BufferedImage.TYPE_INT_RGB);
        var g=larger.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(source,0,0,larger.getWidth(),larger.getHeight(),null);g.dispose();
        return new Enhanced(larger,factor,factor,Strategy.UPSCALE);
    }
    public static Enhanced enhance(BufferedImage source,Strategy strategy,boolean upscale,long maxPixels) {
        if(strategy==Strategy.UPSCALE)return upscale(source,upscale?2:1,maxPixels);
        int w=source.getWidth(),h=source.getHeight();
        if((long)w*h>maxPixels)throw new IllegalArgumentException("Image enhancement exceeds pixel budget");
        // Use only a bounded background grid, so memory does not scale as a double array per source pixel.
        int gw=Math.min(96,w),gh=Math.min(96,h);int[][] background=new int[gh][gw];
        int[] hist=new int[256];int step=Math.max(1,Math.max(w,h)/900);
        for(int y=0;y<h;y+=step)for(int x=0;x<w;x+=step)hist[gray(source.getRGB(x,y))]++;
        int dark=percentile(hist,.025),light=percentile(hist,.94);
        for(int gy=0;gy<gh;gy++)for(int gx=0;gx<gw;gx++){
            int cx=(int)((gx+.5)*w/gw),cy=(int)((gy+.5)*h/gh);
            int rx=Math.max(2,w/gw*2),ry=Math.max(2,h/gh*2);
            int[] samples=new int[25];int n=0;
            for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++)
                samples[n++]=pixel(source,cx+i*rx/2,cy+j*ry/2);
            Arrays.sort(samples);background[gy][gx]=samples[20];
        }
        BufferedImage output=new BufferedImage(w,h,BufferedImage.TYPE_BYTE_GRAY);
        int range=Math.max(24,light-dark);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int v=pixel(source,x,y);
            int bg=background[Math.min(gh-1,y*gh/h)][Math.min(gw-1,x*gw/w)];
            // Normalize uneven bright paper, but retain dark-on-dark content through global stretching.
            int adjusted=clamp((v-dark)*255/range);
            if(bg>=80&&light>=80) {
                int local=clamp((int)Math.round(255+(v-bg)*255.0/range));
                adjusted=(2*local+adjusted)/3;
            }
            if(strategy==Strategy.DETAIL&&x>0&&y>0&&x<w-1&&y<h-1){
                int a=pixel(source,x-1,y),b=pixel(source,x+1,y),c=pixel(source,x,y-1),d=pixel(source,x,y+1);
                int min=Math.min(Math.min(a,b),Math.min(c,d)),max=Math.max(Math.max(a,b),Math.max(c,d));
                // Isolated impulse only; avoid a generic median filter erasing fine strokes.
                if(max-min<18&&(v<min-70||v>max+70))adjusted=clamp(adjusted+((a+b+c+d)/4-v)*255/range);
                else adjusted=clamp(adjusted+(int)((v-(a+b+c+d)/4.0)*.65));
            }
            output.setRGB(x,y,0xff000000|adjusted*0x010101);
        }
        if(upscale&&w<=1600&&h<=2200&&(long)w*h*4<=maxPixels){
            BufferedImage larger=new BufferedImage(w*2,h*2,BufferedImage.TYPE_BYTE_GRAY);
            var g=larger.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(output,0,0,w*2,h*2,null);g.dispose();output.flush();
            return new Enhanced(larger,2,2,strategy);
        }
        return new Enhanced(output,1,1,strategy);
    }
    private static int percentile(int[] hist,double target){long total=0,sum=0;for(int n:hist)total+=n;for(int i=0;i<256;i++){sum+=hist[i];if(sum>=Math.max(1,total*target))return i;}return 255;}
    private static int clamp(int n){return Math.max(0,Math.min(255,n));}
    private static int pixel(BufferedImage im,int x,int y){return gray(im.getRGB(Math.max(0,Math.min(im.getWidth()-1,x)),Math.max(0,Math.min(im.getHeight()-1,y))));}
    private static int gray(int rgb){return (((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;}
}
