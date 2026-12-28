package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;

/** Bounded visual features shared by training and prediction; no OCR text/labels are used. */
public final class OcrRegionFeatures {
    public static final int DIMENSIONS=40;
    private OcrRegionFeatures(){}
    public static double[] extract(BufferedImage image){
        int w=72,h=36;double[][] gray=new double[h][w];double mean=0,sq=0,sat=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int rgb=image.getRGB(Math.min(image.getWidth()-1,(int)((x+.5)*image.getWidth()/w)),Math.min(image.getHeight()-1,(int)((y+.5)*image.getHeight()/h)));
            int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
            double v=(.299*r+.587*g+.114*b)/255.;gray[y][x]=v;mean+=v;sq+=v*v;
            sat+=(Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b)))/255.;
        }
        mean/=w*h;sq/=w*h;sat/=w*h;double sd=Math.sqrt(Math.max(0,sq-mean*mean));
        double threshold=Math.min(.85,Math.max(.15,mean-.45*sd));
        int[] rows=new int[h],cols=new int[w];boolean[][] ink=new boolean[h][w];
        double horizontal=0,vertical=0,diag=0,dark=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            ink[y][x]=gray[y][x]<threshold;if(ink[y][x]){rows[y]++;cols[x]++;dark++;}
            if(x>0)horizontal+=Math.abs(gray[y][x]-gray[y][x-1]);
            if(y>0)vertical+=Math.abs(gray[y][x]-gray[y-1][x]);
            if(x>0&&y>0)diag+=Math.abs(gray[y][x]-gray[y-1][x-1]);
        }
        double[] v=new double[DIMENSIONS];v[0]=Math.log1p((double)image.getWidth()/image.getHeight());v[1]=mean;v[2]=sd;v[3]=sat;v[4]=dark/(w*h);
        v[5]=horizontal/(w*h);v[6]=vertical/(w*h);v[7]=diag/(w*h);
        int rowLong=0,colLong=0,rowBlank=0,colBlank=0;double longestH=0,longestV=0,runSum=0,runCount=0;
        for(int y=0;y<h;y++){if(rows[y]>.7*w)rowLong++;if(rows[y]==0)rowBlank++;int run=0;for(int x=0;x<=w;x++){if(x<w&&ink[y][x])run++;else if(run>0){longestH=Math.max(longestH,run);runCount++;runSum+=run;run=0;}}}
        for(int x=0;x<w;x++){if(cols[x]>.7*h)colLong++;if(cols[x]==0)colBlank++;int run=0;for(int y=0;y<=h;y++){if(y<h&&ink[y][x])run++;else{longestV=Math.max(longestV,run);run=0;}}}
        v[8]=(double)rowLong/h;v[9]=(double)colLong/w;v[10]=(double)rowBlank/h;v[11]=(double)colBlank/w;v[12]=longestH/w;v[13]=longestV/h;v[14]=runCount/(w*h);v[15]=runCount==0?0:runSum/runCount/w;
        double rc=0,cc=0;for(int q:rows)rc+=Math.pow((double)q/w-v[4],2)/h;for(int q:cols)cc+=Math.pow((double)q/h-v[4],2)/w;
        v[16]=Math.sqrt(rc);v[17]=Math.sqrt(cc);
        // Four by four occupancy tiles plus six projection features.
        for(int gy=0;gy<4;gy++)for(int gx=0;gx<4;gx++){int count=0,total=0;for(int y=gy*h/4;y<(gy+1)*h/4;y++)for(int x=gx*w/4;x<(gx+1)*w/4;x++){total++;if(ink[y][x])count++;}v[18+gy*4+gx]=(double)count/total;}
        for(int i=0;i<3;i++){double r=0,c=0;for(int y=i*h/3;y<(i+1)*h/3;y++)r+=rows[y];for(int x=i*w/3;x<(i+1)*w/3;x++)c+=cols[x];v[34+i]=r/(w*h/3.);v[37+i]=c/(w*h/3.);}
        return v;
    }
}
