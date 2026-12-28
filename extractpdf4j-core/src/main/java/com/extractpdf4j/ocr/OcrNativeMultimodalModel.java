package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Compact trainable image/geometry/text token model, native Java and offline.
 * Explicit features are not LayoutLMv3; output is a review-only source label.
 */
public final class OcrNativeMultimodalModel implements OcrMultimodalTagger.Provider {
    public static final String SCHEMA="semantic_visual_text_v1";
    public static final int DIMENSIONS=128;
    public record Token(int index,int x,int y,int right,int bottom,String text){
        public Token{
            if(index<0||x<0||y<0||right<x||bottom<y||right>1000||bottom>1000||text==null||text.isBlank()||text.length()>256)
                throw new IllegalArgumentException("Invalid observed token");
        }
    }
    private final OcrLinearModel model;
    public OcrNativeMultimodalModel(OcrLinearModel model){
        this.model=Objects.requireNonNull(model);
        if(!model.schema().equals(SCHEMA)||model.dimensions()!=DIMENSIONS||
                model.labels().stream().anyMatch(s->!s.equals("O")&&!s.matches("[BI]-[a-z][a-z0-9_]{0,60}")))
            throw new IllegalArgumentException("Invalid native semantic model");
    }
    public static OcrNativeMultimodalModel load(Path path)throws IOException{return new OcrNativeMultimodalModel(OcrLinearModel.load(path,SCHEMA,DIMENSIONS));}
    public Map<String,String> labelMap(){
        var result=new HashMap<String,String>();for(String l:model.labels())if(!l.equals("O"))result.put(l.substring(2),l.substring(2));return Map.copyOf(result);
    }
    public OcrLinearModel.Prediction predict(BufferedImage image,List<Token> tokens,int index){return model.predict(features(image,tokens,index));}
    @Override public List<OcrMultimodalTagger.Tag> classify(BufferedImage image,String tsv)throws IOException{
        List<Token> tokens=parse(tsv);List<OcrMultimodalTagger.Tag> tags=new ArrayList<>();
        for(int i=0;i<tokens.size();i++){
            var p=predict(image,tokens,i);
            if(!p.label().equals("O")&&p.score()>=.8&&p.margin()>=.20)tags.add(new OcrMultimodalTagger.Tag(tokens.get(i).index,p.label(),p.score()));
        }
        return List.copyOf(tags);
    }
    public static List<Token> parse(String tsv)throws IOException{
        if(tsv.length()>2_000_000)throw new IOException("Semantic input size");
        List<Token> tokens=new ArrayList<>();Set<Integer> ids=new HashSet<>();
        try{
            for(String line:tsv.split("\n")){
                if(line.isBlank())continue;
                String[] p=line.split("\t",-1);if(p.length!=6||tokens.size()>=2000)throw new IOException("Semantic token limit");
                Token t=new Token(Integer.parseInt(p[0]),Integer.parseInt(p[1]),Integer.parseInt(p[2]),Integer.parseInt(p[3]),Integer.parseInt(p[4]),new String(Base64.getDecoder().decode(p[5]),StandardCharsets.UTF_8));
                if(!ids.add(t.index))throw new IOException("Duplicate token index");tokens.add(t);
            }
        }catch(RuntimeException e){throw new IOException("Invalid observed token input",e);}
        return List.copyOf(tokens);
    }
    public static double[] features(BufferedImage image,List<Token> tokens,int index){
        Token t=tokens.get(index);String text=t.text;double[] f=new double[DIMENSIONS];int length=text.length();
        int digits=0,letters=0,upper=0;for(char c:text.toCharArray()){if(Character.isDigit(c))digits++;if(Character.isLetter(c))letters++;if(Character.isUpperCase(c))upper++;}
        f[0]=Math.min(1,length/25.);f[1]=(double)digits/length;f[2]=(double)letters/length;f[3]=(double)upper/length;
        f[4]=text.matches(".*[$£€].*")?1:0;f[5]=text.matches(".*[./-].*")?1:0;f[6]=text.endsWith(":")?1:0;
        f[7]=t.x/1000.;f[8]=t.y/1000.;f[9]=(t.right-t.x)/1000.;f[10]=(t.bottom-t.y)/1000.;
        // Pixel evidence: local ink density, contrast, saturation and two
        // directional edge magnitudes in the token and its surrounding region.
        visual(image,t.x,t.y,t.right,t.bottom,f,11);
        visual(image,Math.max(0,t.x-30),Math.max(0,t.y-15),Math.min(1000,t.right+30),Math.min(1000,t.bottom+15),f,16);
        String norm=normalize(text);hash(f,"self:"+norm);
        for(int i=Math.max(0,index-5);i<=Math.min(tokens.size()-1,index+5);i++){
            if(i==index)continue;Token n=tokens.get(i);
            double dy=Math.abs((n.y+n.bottom-t.y-t.bottom)/2.);
            if(dy<=Math.max(5,Math.max(n.bottom-n.y,t.bottom-t.y)*.8)){
                String side=n.x<t.x?"left":"right";int dist=Math.abs(i-index);
                hash(f,side+":"+normalize(n.text));hash(f,side+":"+Math.min(3,dist)+":"+normalize(n.text));
                if(dist==1){f[21+(i<index?0:1)]=Math.min(1,Math.abs(n.right-t.x)/100.);f[23+(i<index?0:1)]=n.text.endsWith(":")?1:0;}
            }else if(dy<100&&Math.abs(n.x-t.x)<70)hash(f,(n.y<t.y?"above:":"below:")+normalize(n.text));
        }
        return f;
    }
    private static String normalize(String s){
        // Avoid memorizing exact account IDs/names. Numeric values map to
        // shape patterns, contextual labels remain lexical features.
        String normalized=s.toLowerCase(Locale.ROOT).replaceAll("\\p{N}+","#").replaceAll("[^\\p{L}#:$./-]","");
        return normalized.substring(0,Math.min(64,normalized.length()));
    }
    private static void hash(double[] f,String s){int h=s.hashCode();int index=25+Math.floorMod(h,DIMENSIONS-25);f[index]+=((h>>>16)&1)==0?1:-1;}
    private static void visual(BufferedImage image,int x,int y,int r,int b,double[] f,int offset){
        double mean=0,sq=0,sat=0,dark=0,edge=0;double prev=0;int n=0;
        for(int yy=0;yy<8;yy++)for(int xx=0;xx<16;xx++){
            int px=Math.max(0,Math.min(image.getWidth()-1,(int)((x+(r-x)*(xx+.5)/16)*image.getWidth()/1000)));
            int py=Math.max(0,Math.min(image.getHeight()-1,(int)((y+(b-y)*(yy+.5)/8)*image.getHeight()/1000)));
            int c=image.getRGB(px,py),red=c>>16&255,green=c>>8&255,blue=c&255;double v=(.299*red+.587*green+.114*blue)/255;
            mean+=v;sq+=v*v;sat+=(Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue)))/255.;if(v<.5)dark++;
            if(xx>0)edge+=Math.abs(v-prev);prev=v;n++;
        }
        mean/=n;f[offset]=mean;f[offset+1]=Math.sqrt(Math.max(0,sq/n-mean*mean));f[offset+2]=sat/n;f[offset+3]=dark/n;f[offset+4]=edge/n;
    }
}
