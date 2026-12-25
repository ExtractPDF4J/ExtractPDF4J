package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;

/** Diagnostic image measurements, not calibrated OCR accuracy predictions. */
public final class OcrImageQuality {
    private OcrImageQuality() {}
    public record Report(double contrast,double edgeEnergy,List<String> warnings) {
        public Report {warnings=List.copyOf(warnings);}
    }
    public static Report assess(BufferedImage image) {
        int step=Math.max(1,Math.max(image.getWidth(),image.getHeight())/700);double sum=0,squares=0,edges=0;int n=0;
        for(int y=step;y<image.getHeight();y+=step)for(int x=step;x<image.getWidth();x+=step){int v=gray(image.getRGB(x,y));sum+=v;squares+=(double)v*v;edges+=Math.abs(v-gray(image.getRGB(x-step,y)))+Math.abs(v-gray(image.getRGB(x,y-step)));n++;}
        double contrast=n==0?0:Math.sqrt(Math.max(0,squares/n-Math.pow(sum/n,2))),energy=n==0?0:edges/(2*n);
        List<String> warnings=new ArrayList<>();if(contrast<12)warnings.add("Low global image contrast or near-blank page; recognition requires review");
        if(contrast>=12&&energy<.5)warnings.add("Few sharp edges detected; possible blur or slowly varying background");
        return new Report(contrast,energy,warnings);
    }
    private static int gray(int rgb){return (((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;}
}
