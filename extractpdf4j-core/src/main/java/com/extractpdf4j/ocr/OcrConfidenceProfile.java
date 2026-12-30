package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Optional empirical field-correctness profile fitted on independently reviewed documents.
 * Provider scores remain raw; an absent/inapplicable or undersampled bin returns no estimate. */
public final class OcrConfidenceProfile {
    public record Bin(int lowerInclusive,int upperExclusive,int samples,int correct){
        public Bin {if(lowerInclusive<0||upperExclusive>101||lowerInclusive>=upperExclusive||samples<1||correct<0||correct>samples)throw new IllegalArgumentException("Invalid calibration bin");}
    }
    public record Estimate(String profileId,String engineVersion,String domain,double empiricalAccuracy,double lower95,double upper95,int samples){}
    private final String profileId,engine,engineVersion,domain;
    private final List<Bin> bins;
    public OcrConfidenceProfile(String profileId,String engine,String engineVersion,String domain,List<Bin> bins){
        for(String value:List.of(profileId,engine,engineVersion,domain))if(value.isBlank()||value.length()>100||value.contains(","))throw new IllegalArgumentException("Invalid calibration metadata");
        this.profileId=profileId;this.engine=engine;this.engineVersion=engineVersion;this.domain=domain;
        this.bins=bins.stream().sorted(Comparator.comparingInt(Bin::lowerInclusive)).toList();
        if(this.bins.size()>20||this.bins.isEmpty())throw new IllegalArgumentException("Invalid bin count");
        for(int i=1;i<this.bins.size();i++)if(this.bins.get(i-1).upperExclusive()>this.bins.get(i).lowerInclusive())throw new IllegalArgumentException("Overlapping calibration bins");
    }
    public static OcrConfidenceProfile load(Path path)throws IOException{
        if(Files.size(path)>32_768)throw new IOException("Calibration profile exceeds limit");
        var lines=Files.readAllLines(path);
        try{
            if(lines.size()<3||!lines.get(0).startsWith("profile,"))throw new IllegalArgumentException("Missing calibration profile metadata");
            String[] meta=lines.get(0).split(",",-1);
            if(meta.length!=5||!lines.get(1).equals("lower,upper,samples,correct"))throw new IllegalArgumentException("Invalid calibration header");
            var bins=new ArrayList<Bin>();
            for(int i=2;i<lines.size();i++){
                String[] v=lines.get(i).split(",",-1);if(v.length!=4)throw new IllegalArgumentException("Invalid calibration row");
                bins.add(new Bin(Integer.parseInt(v[0]),Integer.parseInt(v[1]),Integer.parseInt(v[2]),Integer.parseInt(v[3])));
            }
            return new OcrConfidenceProfile(meta[1],meta[2],meta[3],meta[4],bins);
        }catch(IllegalArgumentException e){throw new IOException("Invalid calibration profile",e);}
    }
    public Optional<Estimate> estimate(OcrDocument.Page page,OcrDocument.Field field){
        // A raw-token profile does not calibrate inferred or corrected values.
        if(Set.of("numeric_retry","currency_context").contains(field.association()))return Optional.empty();
        if(page.recoveryAttempts().stream().anyMatch(OcrPageRecovery.Attempt::selected)||!page.evidence().engine().equals(engine)||field.minimumOcrConfidence()<0||field.tokenIndices().isEmpty())return Optional.empty();
        for(int i:field.tokenIndices()){
            if(i<0||i>=page.evidence().fields().size()||page.evidence().fields().get(i).confidenceScope()!=OcrEngine.ConfidenceScope.WORD)return Optional.empty();
        }
        return bins.stream().filter(b->b.samples()>=30&&field.minimumOcrConfidence()>=b.lowerInclusive()&&field.minimumOcrConfidence()<b.upperExclusive()).findFirst().map(b->{
            double n=b.samples(),p=b.correct()/n,z=1.96,z2=z*z,den=1+z2/n,center=(p+z2/(2*n))/den;
            double margin=z*Math.sqrt(p*(1-p)/n+z2/(4*n*n))/den;
            return new Estimate(profileId,engineVersion,domain,p,Math.max(0,center-margin),Math.min(1,center+margin),b.samples());
        });
    }
}
