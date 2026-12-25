package com.extractpdf4j.ocr;

import java.util.*;
import java.util.regex.Pattern;
import static com.extractpdf4j.ocr.OcrDocument.*;

/** Supervised, context-sensitive extractor for organization-specific single OCR token values.
 * Fit on annotated observed tokens. It never generates values or replaces existing fields;
 * all learned candidates are explicitly unverified. Multi-token entities require a richer provider.
 */
public final class OcrTrainedFieldTagger {
    private static final String OUTSIDE="__outside__";
    private static final Pattern KEY=Pattern.compile("[\\p{L}\\p{N}_]{1,64}");
    public record Example(OcrEvidence evidence,Map<Integer,String> annotations){
        public Example{
            Objects.requireNonNull(evidence);annotations=Map.copyOf(annotations);
            if(evidence.fields().size()>2000||annotations.entrySet().stream().anyMatch(e->e.getKey()<0||e.getKey()>=evidence.fields().size()||!KEY.matcher(e.getValue()).matches()||e.getValue().equals(OUTSIDE)))throw new IllegalArgumentException("Invalid field annotations");
        }
    }
    private record Prototype(String key,Set<String> features){}
    private final List<Prototype> prototypes;
    private final double minimum,margin;
    private OcrTrainedFieldTagger(List<Prototype> p,double minimum,double margin){prototypes=List.copyOf(p);this.minimum=minimum;this.margin=margin;}
    public static OcrTrainedFieldTagger train(List<Example> examples,double minimum,double margin){
        if(examples==null||examples.size()<2||examples.size()>100||!Double.isFinite(minimum)||!Double.isFinite(margin)||minimum<.25||minimum>1||margin<=0||margin>1)throw new IllegalArgumentException("Invalid tagger settings");
        var p=new ArrayList<Prototype>();var counts=new HashMap<String,Integer>();
        for(var ex:examples){
            var tokens=ex.evidence().fields();
            for(int i=0;i<tokens.size();i++){
                if(p.size()>=10_000)throw new IllegalArgumentException("Tagger training token limit exceeded");
                String key=ex.annotations().getOrDefault(i,OUTSIDE);
                p.add(new Prototype(key,features(tokens,i)));counts.merge(key,1,Integer::sum);
            }
        }
        if(counts.size()<2||counts.values().stream().anyMatch(n->n<2)||!counts.containsKey(OUTSIDE))throw new IllegalArgumentException("Provide at least two annotated examples per class and explicit negative context");
        return new OcrTrainedFieldTagger(p,minimum,margin);
    }
    public Page suggest(Page page){
        var tokens=page.evidence().fields();
        var claimed=new HashSet<Integer>();page.fields().forEach(f->claimed.addAll(f.tokenIndices()));
        page.evidence().layout().tables().forEach(t->t.cells().forEach(c->claimed.addAll(c.tokenIndices())));
        var suggestions=new ArrayList<>(page.fields());var validations=new ArrayList<>(page.validations());
        // Bound comparisons, even if a caller supplies a very large OCR page or model.
        int limit=Math.min(tokens.size(),Math.max(1,2_000_000/prototypes.size()));
        for(int i=0;i<limit;i++){
            if(claimed.contains(i))continue;
            var token=tokens.get(i);if(token.rawText().isBlank()||token.confidence()<45)continue;
            var f=features(tokens,i);
            var scores=new HashMap<String,Double>();
            for(var prototype:prototypes){
                long overlap=f.stream().filter(prototype.features::contains).count();
                double similarity=2.0*overlap/(f.size()+prototype.features.size());
                // Require an observed surrounding context match, not just value shape.
                if(prototype.key.equals(OUTSIDE)||f.stream().anyMatch(x->(x.startsWith("left:")||x.startsWith("right:"))&&prototype.features.contains(x)))
                    scores.merge(prototype.key,similarity,Math::max);
            }
            var ranking=scores.entrySet().stream().sorted(Comparator.<Map.Entry<String,Double>>comparingDouble(Map.Entry::getValue).reversed().thenComparing(Map.Entry::getKey)).toList();
            if(ranking.isEmpty())continue;
            var best=ranking.get(0);double runner=ranking.size()>1?ranking.get(1).getValue():0;
            if(best.getKey().equals(OUTSIDE)||best.getValue()<minimum||best.getValue()-runner<margin)continue;
            // Keep source text, geometry and token index exactly as observed, with no generated label.
            suggestions.add(new Field(best.getKey(),"",token.rawText(),token.sourceBox(),List.of(i),token.confidence(),true,"learned_context_candidate"));
            validations.add(new Validation("LEARNED_FIELD_REVIEW",ValidationStatus.UNVERIFIED,"Local trained field candidate; review the observed context",List.of(i)));
        }
        if(suggestions.size()==page.fields().size())return page;
        return new Page(page.number(),page.classification(),page.text(),suggestions,validations,page.evidence(),page.artifacts(),page.preparation(),page.mrzRetry(),page.recoveryAttempts());
    }
    private static Set<String> features(List<OcrEvidence.Field> tokens,int i){
        var token=tokens.get(i);String v=token.rawText();
        var result=new HashSet<String>();
        result.add("shape:"+v.replaceAll("\\p{L}+","L").replaceAll("\\p{N}+","D"));
        result.add("length:"+Math.min(5,v.length()/4));result.add("wordOrLine:"+token.granularity());
        for(int direction:new int[]{-1,1})for(int distance=1;distance<=2;distance++){
            int j=i+direction*distance;if(j<0||j>=tokens.size())continue;
            var n=tokens.get(j);
            double height=Math.max(token.sourceBox().height(),n.sourceBox().height());
            if(Math.abs(token.sourceBox().y()-n.sourceBox().y())>height*1.5)continue;
            String context=n.rawText().strip().toLowerCase(Locale.ROOT).replaceAll("\\p{N}+","#");
            if(context.length()<=64)result.add((direction<0?"left:":"right:")+distance+":"+context);
        }
        return Set.copyOf(result);
    }
}
