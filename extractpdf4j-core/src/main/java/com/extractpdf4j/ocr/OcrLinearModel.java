package com.extractpdf4j.ocr;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Small deterministic, CPU-only supervised softmax model. Coefficients only; no serialized executable objects.
 * Scores are model scores, NOT calibrated OCR confidence. Training and evaluation are explicitly separate.
 */
public final class OcrLinearModel {
    public record Sample(String label,double[] features){
        public Sample{Objects.requireNonNull(label);features=features.clone();}
        @Override public double[] features(){return features.clone();}
    }
    public record Prediction(String label,double score,double margin){}
    private final String schema; private final List<String> labels;
    private final double[] mean,scale; private final double[][] weights;
    private OcrLinearModel(String schema,List<String> labels,double[] mean,double[] scale,double[][] weights){
        this.schema=schema;this.labels=List.copyOf(labels);this.mean=mean;this.scale=scale;this.weights=weights;
    }
    public List<String> labels(){return labels;}
    public String schema(){return schema;}
    public int dimensions(){return mean.length;}
    public static OcrLinearModel train(String schema,List<Sample> samples,int iterations,long seed){
        if(!schema.matches("[a-z0-9_-]{1,64}")||samples.size()<8||samples.size()>50000||iterations<1||iterations>200)
            throw new IllegalArgumentException("Invalid training settings");
        int d=samples.get(0).features.length;
        if(d<1||d>256)throw new IllegalArgumentException("Feature dimension");
        var labels=samples.stream().map(Sample::label).distinct().sorted().toList();
        if(labels.size()<2||labels.size()>40||labels.stream().anyMatch(l->!l.matches("[A-Za-z0-9_-]{1,64}")))throw new IllegalArgumentException("Invalid classes");
        if((long)samples.size()*d*labels.size()*iterations>4_000_000_000L)throw new IllegalArgumentException("Training operation budget");
        int n=samples.size(),k=labels.size();
        double[] mean=new double[d],scale=new double[d];int[] counts=new int[k];
        for(Sample s:samples){check(s.features,d);counts[labels.indexOf(s.label)]++;for(int j=0;j<d;j++)mean[j]+=s.features[j]/n;}
        for(int c:counts)if(c<2)throw new IllegalArgumentException("Each class needs at least two samples");
        for(Sample s:samples)for(int j=0;j<d;j++)scale[j]+=Math.pow(s.features[j]-mean[j],2)/n;
        for(int j=0;j<d;j++)scale[j]=Math.max(.05,Math.sqrt(scale[j]));
        double[][] x=new double[n][d+1];int[] y=new int[n];var order=new ArrayList<Integer>();
        for(int i=0;i<n;i++){order.add(i);y[i]=labels.indexOf(samples.get(i).label);x[i]=normalize(samples.get(i).features,mean,scale);}
        double[][] w=new double[k][d+1];Random rng=new Random(seed);
        for(int epoch=0;epoch<iterations;epoch++){
            Collections.shuffle(order,rng);double step=.06/Math.sqrt(1+epoch*.12);
            for(int i:order){
                double[] p=probabilities(w,x[i]);double balance=Math.min(4.,(double)n/(k*counts[y[i]]));
                for(int c=0;c<k;c++){
                    double error=(p[c]-(c==y[i]?1:0))*balance;
                    for(int j=0;j<=d;j++)w[c][j]-=step*(error*x[i][j]+(j==d?0:.0004*w[c][j]));
                }
            }
        }
        return new OcrLinearModel(schema,labels,mean,scale,w);
    }
    public Prediction predict(double[] features){
        check(features,mean.length);double[] p=probabilities(weights,normalize(features,mean,scale));
        int best=0;for(int i=1;i<p.length;i++)if(p[i]>p[best])best=i;
        double second=0;for(int i=0;i<p.length;i++)if(i!=best)second=Math.max(second,p[i]);
        return new Prediction(labels.get(best),p[best],p[best]-second);
    }
    private static double[] normalize(double[] f,double[] mean,double[] scale){
        double[] x=new double[f.length+1];for(int j=0;j<f.length;j++)x[j]=Math.max(-8,Math.min(8,(f[j]-mean[j])/scale[j]));x[f.length]=1;return x;
    }
    private static double[] probabilities(double[][] weights,double[] x){
        double[] p=new double[weights.length];double max=-Double.MAX_VALUE;
        for(int c=0;c<p.length;c++){for(int j=0;j<x.length;j++)p[c]+=weights[c][j]*x[j];max=Math.max(max,p[c]);}
        double sum=0;for(int c=0;c<p.length;c++){p[c]=Math.exp(p[c]-max);sum+=p[c];}
        for(int c=0;c<p.length;c++)p[c]/=sum;return p;
    }
    private static void check(double[] f,int d){
        if(f.length!=d)throw new IllegalArgumentException("Feature length");
        for(double value:f)if(!Double.isFinite(value)||Math.abs(value)>10000)throw new IllegalArgumentException("Invalid feature");
    }
    public void save(Path path)throws IOException{
        var lines=new ArrayList<String>();lines.add("EPDF_LINEAR_V1\t"+schema+"\t"+mean.length+"\t"+labels.size());
        lines.add(vector(mean));lines.add(vector(scale));
        for(int i=0;i<labels.size();i++)lines.add(labels.get(i)+"\t"+vector(weights[i]));
        Files.write(path,lines,StandardCharsets.UTF_8);
    }
    public static OcrLinearModel load(Path path,String expectedSchema,int expectedDimensions)throws IOException{
        if(!Files.isRegularFile(path)||Files.size(path)>1_000_000)throw new IOException("Invalid local coefficient model");
        try{
            List<String> lines=Files.readAllLines(path,StandardCharsets.UTF_8);String[] h=lines.get(0).split("\t");
            if(h.length!=4||!h[0].equals("EPDF_LINEAR_V1")||!h[1].equals(expectedSchema))throw new IOException("Model schema mismatch");
            int d=Integer.parseInt(h[2]),k=Integer.parseInt(h[3]);
            if(d!=expectedDimensions||d<1||d>256||k<2||k>40||lines.size()!=k+3)throw new IOException("Model dimensions");
            double[] mean=parse(lines.get(1),d),scale=parse(lines.get(2),d);
            if(Arrays.stream(scale).anyMatch(v->v<.000001))throw new IOException("Model scale");
            List<String> labels=new ArrayList<>();double[][] w=new double[k][];
            for(int i=0;i<k;i++){String[] row=lines.get(i+3).split("\t",2);if(row.length!=2||!row[0].matches("[A-Za-z0-9_-]{1,64}")||labels.contains(row[0]))throw new IOException("Model labels");labels.add(row[0]);w[i]=parse(row[1],d+1);}
            return new OcrLinearModel(expectedSchema,labels,mean,scale,w);
        }catch(RuntimeException e){throw new IOException("Invalid coefficient model",e);}
    }
    private static double[] parse(String line,int count){String[] v=line.split("\t",-1);if(v.length!=count)throw new IllegalArgumentException("Vector size");double[] out=new double[count];for(int i=0;i<count;i++)out[i]=Double.parseDouble(v[i]);check(out,count);return out;}
    private static String vector(double[] a){return String.join("\t",Arrays.stream(a).mapToObj(Double::toString).toList());}
}
