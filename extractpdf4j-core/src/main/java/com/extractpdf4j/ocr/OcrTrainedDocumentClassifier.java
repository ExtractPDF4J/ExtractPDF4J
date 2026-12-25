package com.extractpdf4j.ocr;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Supervised local text classifier: learned TF-IDF class centroids with open-set rejection.
 * Train with representative labeled OCR text, not document templates. Similarity is not a calibrated
 * probability, and a learned suggestion never replaces a confident rule-based classification.
 */
public final class OcrTrainedDocumentClassifier {
    private static final Pattern TOKEN=Pattern.compile("[\\p{L}\\p{M}]{2,}");
    public record Example(OcrDocument.Type type,String text){
        public Example{if(type==null||type==OcrDocument.Type.UNKNOWN||type==OcrDocument.Type.MIXED||text==null||text.isBlank()||text.length()>100_000)throw new IllegalArgumentException("Invalid classifier example");}
    }
    public record Prediction(OcrDocument.Type type,double similarity,double margin,List<String> matchedFeatures){
        public Prediction{matchedFeatures=List.copyOf(matchedFeatures);}
    }
    private final Map<String,Double> weights;
    private final Map<OcrDocument.Type,Map<String,Double>> centroids;
    private final double minSimilarity,minMargin;
    private OcrTrainedDocumentClassifier(Map<String,Double> weights,Map<OcrDocument.Type,Map<String,Double>> centroids,double minSimilarity,double minMargin){
        this.weights=Map.copyOf(weights);this.centroids=Map.copyOf(centroids);this.minSimilarity=minSimilarity;this.minMargin=minMargin;
    }
    public static OcrTrainedDocumentClassifier train(List<Example> examples,double minSimilarity,double minMargin){
        if(examples==null||examples.size()<4||examples.size()>2000||!Double.isFinite(minSimilarity)||!Double.isFinite(minMargin)||minSimilarity<=0||minSimilarity>1||minMargin<=0||minMargin>1)throw new IllegalArgumentException("Invalid classifier training settings");
        var df=new HashMap<String,Integer>();var docs=new ArrayList<Map<String,Integer>>();
        var counts=new EnumMap<OcrDocument.Type,Integer>(OcrDocument.Type.class);
        for(var example:examples){
            var features=features(example.text());docs.add(features);features.keySet().forEach(k->df.merge(k,1,Integer::sum));counts.merge(example.type(),1,Integer::sum);
            if(df.size()>100_000)throw new IllegalArgumentException("Classifier feature budget exceeded");
        }
        if(counts.size()<2||counts.values().stream().anyMatch(n->n<2))throw new IllegalArgumentException("Provide at least two examples per class and two classes");
        var weights=new HashMap<String,Double>();
        df.forEach((k,v)->weights.put(k,1+Math.log((examples.size()+1.0)/(v+1.0))));
        var sums=new EnumMap<OcrDocument.Type,Map<String,Double>>(OcrDocument.Type.class);
        for(int i=0;i<examples.size();i++){
            var v=vector(docs.get(i),weights);var sum=sums.computeIfAbsent(examples.get(i).type(),k->new HashMap<>());
            v.forEach((k,x)->sum.merge(k,x,Double::sum));
        }
        var centroids=new EnumMap<OcrDocument.Type,Map<String,Double>>(OcrDocument.Type.class);
        sums.forEach((k,v)->centroids.put(k,Map.copyOf(normalized(v))));
        return new OcrTrainedDocumentClassifier(weights,centroids,minSimilarity,minMargin);
    }
    public Optional<Prediction> predict(String text){
        var features=features(text);
        var vector=vector(features,weights);
        // Reject largely out-of-vocabulary documents rather than normalizing a single coincident token.
        long known=features.keySet().stream().filter(weights::containsKey).count();
        if(known<4||known*3<features.size())return Optional.empty();
        var ranked=centroids.entrySet().stream().map(e->Map.entry(e.getKey(),dot(vector,e.getValue())))
                .sorted(Comparator.<Map.Entry<OcrDocument.Type,Double>>comparingDouble(Map.Entry::getValue).reversed().thenComparing(e->e.getKey().name())).toList();
        var first=ranked.get(0);double margin=first.getValue()-ranked.get(1).getValue();
        if(first.getValue()<minSimilarity||margin<minMargin)return Optional.empty();
        var matched=vector.keySet().stream().filter(k->k.startsWith("w:")&&centroids.get(first.getKey()).containsKey(k))
                .sorted(Comparator.<String>comparingDouble(k->vector.get(k)*centroids.get(first.getKey()).get(k)).reversed().thenComparing(k->k)).limit(5).map(k->k.substring(2)).toList();
        return Optional.of(new Prediction(first.getKey(),Math.min(1,first.getValue()),margin,matched));
    }
    public OcrDocument.Page suggest(OcrDocument.Page page){
        if(page.classification().type()!=OcrDocument.Type.UNKNOWN&&page.classification().type()!=OcrDocument.Type.FORM)return page;
        var prediction=predict(page.text());
        if(prediction.isEmpty())return page;
        var p=prediction.get();
        var signals=new ArrayList<>(page.classification().signals());
        signals.add("Locally trained classifier suggestion; cosine similarity "+String.format(Locale.ROOT,"%.3f",p.similarity())+", margin "+String.format(Locale.ROOT,"%.3f",p.margin())+"; observed features "+p.matchedFeatures());
        var validations=new ArrayList<>(page.validations());
        validations.add(new OcrDocument.Validation("LEARNED_CLASSIFICATION_REVIEW",OcrDocument.ValidationStatus.UNVERIFIED,"Review learned document classification; similarity is not a calibrated probability",List.of()));
        return new OcrDocument.Page(page.number(),new OcrDocument.Classification(p.type(),signals),page.text(),page.fields(),validations,page.evidence(),page.artifacts(),page.preparation(),page.mrzRetry(),page.recoveryAttempts());
    }
    private static Map<String,Integer> features(String text){
        Objects.requireNonNull(text);var map=new HashMap<String,Integer>();
        var matcher=TOKEN.matcher(Normalizer.normalize(text.substring(0,Math.min(text.length(),100_000)),Normalizer.Form.NFKC).toLowerCase(Locale.ROOT));
        int words=0;
        while(matcher.find()&&words++<5000){
            String word=matcher.group();if(word.length()>64)continue;
            map.merge("w:"+word,1,Integer::sum);
            String marked="^"+word+"$";int[] cps=marked.codePoints().toArray();
            for(int i=0;i+3<=cps.length;i++)map.merge("g:"+new String(cps,i,3),1,Integer::sum);
        }
        return map;
    }
    private static Map<String,Double> vector(Map<String,Integer> counts,Map<String,Double> weights){
        var map=new HashMap<String,Double>();counts.forEach((k,v)->{if(weights.containsKey(k))map.put(k,(1+Math.log(v))*weights.get(k)*(k.startsWith("w:")?2:1));});return normalized(map);
    }
    private static Map<String,Double> normalized(Map<String,Double> v){
        double length=Math.sqrt(v.values().stream().mapToDouble(x->x*x).sum());
        if(length>0)v.replaceAll((k,x)->x/length);return v;
    }
    private static double dot(Map<String,Double> a,Map<String,Double> b){return a.entrySet().stream().mapToDouble(e->e.getValue()*b.getOrDefault(e.getKey(),0.0)).sum();}
}
