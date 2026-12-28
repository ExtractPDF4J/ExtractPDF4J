package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import static com.extractpdf4j.ocr.OcrDocument.*;
import static com.extractpdf4j.ocr.OcrEngine.Box;

/** Local multimodal token-classification suggestions. No generated text or automatic acceptance. */
public final class OcrMultimodalTagger {
    public record Tag(int index,String label,double score){
        public Tag{if(index<0||label==null||!label.matches("[A-Za-z0-9_-]{1,80}")||!Double.isFinite(score)||score<0||score>1)throw new IllegalArgumentException("Invalid token tag");}
    }
    @FunctionalInterface public interface Provider {List<Tag> classify(BufferedImage image,String observedTokens)throws IOException;}
    private final Provider provider;private final Map<String,String> labels;
    public OcrMultimodalTagger(Provider provider,Map<String,String> labels){
        this.provider=Objects.requireNonNull(provider);this.labels=Map.copyOf(labels);
        if(labels.isEmpty()||labels.values().stream().anyMatch(s->!s.matches("[a-z][a-z0-9_]{0,79}")))throw new IllegalArgumentException("Explicit canonical label mapping required");
    }
    public static OcrMultimodalTagger configured(){
        String path=System.getProperty("extractpdf4j.semantic.model",""),license=System.getProperty("extractpdf4j.semantic.license","");
        String nativePath=System.getProperty("extractpdf4j.semantic.nativeModel","");
        if(!nativePath.isBlank()){
            if(license.isBlank())throw new IllegalArgumentException("Document local semantic model training/rights basis");
            try{var model=OcrNativeMultimodalModel.load(Path.of(nativePath));return new OcrMultimodalTagger(model,model.labelMap());}
            catch(IOException e){throw new IllegalArgumentException("Cannot load native semantic coefficient model",e);}
        }
        if(path.isBlank()||license.isBlank())throw new IllegalArgumentException("Provision a local fine-tuned multimodal model and document the operator's license basis");
        Map<String,String> labels=new HashMap<>();
        for(String entry:System.getProperty("extractpdf4j.semantic.labels","").split(",")){
            String[] parts=entry.split("=",-1);if(parts.length==2&&!parts[0].isBlank())labels.put(parts[0].strip(),parts[1].strip());
        }
        return new OcrMultimodalTagger((image,tokens)->{
            List<Tag> tags=new ArrayList<>();
            for(String[] line:LocalDocumentModel.run("semantic",Path.of(path),image,tokens,.8)){
                if(line.length!=3)throw new IOException("Invalid semantic response");
                tags.add(new Tag(Integer.parseInt(line[0]),line[1],Double.parseDouble(line[2])));
            }return tags;
        },labels);
    }
    public Page suggest(BufferedImage image,double dpi,Page page){
        var tokens=page.evidence().fields();
        if(tokens.isEmpty())return page;
        if(tokens.size()>2000||tokens.stream().anyMatch(t->t.rawText().length()>256))return notice(page,"Multimodal token input budget exceeded");
        // Explicit reading order, not the provider's incidental token enumeration.
        LinkedHashSet<Integer> order=new LinkedHashSet<>();
        page.evidence().layout().blocks().stream().sorted(Comparator.comparingInt(OcrLayout.Block::readingOrder)).forEach(b->order.addAll(b.tokenIndices()));
        for(int i=0;i<tokens.size();i++)order.add(i);
        double pw=image.getWidth()*72/dpi,ph=image.getHeight()*72/dpi;
        StringBuilder input=new StringBuilder();
        for(int i:order){
            var t=tokens.get(i);Box b=t.sourceBox();
            if(t.rawText().isBlank())continue;
            input.append(i).append('\t').append(norm(b.x(),pw)).append('\t').append(norm(b.y(),ph)).append('\t')
                    .append(norm(b.x()+b.width(),pw)).append('\t').append(norm(b.y()+b.height(),ph)).append('\t')
                    .append(Base64.getEncoder().encodeToString(t.rawText().getBytes(StandardCharsets.UTF_8))).append('\n');
        }
        try{
            Map<Integer,Tag> tags=new HashMap<>();
            for(Tag t:provider.classify(image,input.toString())){
                if(t.index()>=tokens.size()||tags.putIfAbsent(t.index(),t)!=null)throw new IOException("Invalid/repeated token reference");
            }
            List<Field> fields=new ArrayList<>(page.fields());List<Validation> validations=new ArrayList<>(page.validations());
            List<Integer> run=new ArrayList<>();String key=null;int previous=-1;
            for(int i:order){
                Tag t=tags.get(i);String label=t==null?"":t.label().replaceFirst("^[BI]-","");
                String k=t==null||t.score()<.8?null:labels.get(label);
                boolean continuation=k!=null&&k.equals(key)&&t.label().startsWith("I-")&&previous>=0&&adjacent(tokens.get(previous).sourceBox(),tokens.get(i).sourceBox());
                if(!continuation){append(fields,validations,key,run,tokens);run=new ArrayList<>();key=null;}
                if(k!=null&&(!t.label().startsWith("I-")||continuation)){key=k;run.add(i);}
                previous=i;
            }
            append(fields,validations,key,run,tokens);
            var preparation=new ArrayList<>(page.preparation());preparation.add("Local multimodal token classifier: suggestions only; operator-supplied model and license; accuracy unverified");
            return new Page(page.number(),page.classification(),page.text(),fields,validations,page.evidence(),page.artifacts(),preparation,page.mrzRetry(),page.recoveryAttempts());
        }catch(IOException|RuntimeException e){return notice(page,"Local multimodal model unavailable or invalid; existing evidence retained");}
    }
    private static int norm(double v,double size){return (int)Math.round(Math.max(0,Math.min(1000,v*1000/size)));}
    private static boolean adjacent(Box a,Box b){
        double height=Math.max(a.height(),b.height());
        return Math.abs(a.y()+a.height()/2-b.y()-b.height()/2)<=height*.65&&b.x()<=a.x()+a.width()+3*height&&b.x()+b.width()>=a.x()-3*height;
    }
    private static void append(List<Field> fields,List<Validation> validations,String key,List<Integer> ids,List<OcrEvidence.Field> tokens){
        if(key==null||ids.isEmpty())return;
        String value=String.join(" ",ids.stream().map(i->tokens.get(i).rawText()).toList()).strip();
        if(value.isBlank()||fields.stream().anyMatch(f->f.key().equals(key)&&f.value().equals(value)))return;
        double x=Double.POSITIVE_INFINITY,y=x,r=0,b=0,confidence=100;
        for(int i:ids){var t=tokens.get(i);Box box=t.sourceBox();x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());confidence=Math.min(confidence,t.confidence());}
        fields.add(new Field(key,key,value,new Box(x,y,r-x,b-y),ids,confidence,true,"multimodal_token_suggestion"));
        validations.add(new Validation("MULTIMODAL_REVIEW",ValidationStatus.UNVERIFIED,"Model-proposed field; verify source and conflicts",ids));
    }
    private static Page notice(Page p,String note){var prep=new ArrayList<>(p.preparation());prep.add(note);var validations=new ArrayList<>(p.validations());validations.add(new Validation("MULTIMODAL_UNAVAILABLE",ValidationStatus.UNVERIFIED,note,List.of()));return new Page(p.number(),p.classification(),p.text(),p.fields(),validations,p.evidence(),p.artifacts(),prep,p.mrzRetry(),p.recoveryAttempts());}
}
