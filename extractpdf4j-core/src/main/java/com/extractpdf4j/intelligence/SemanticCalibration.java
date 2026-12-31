package com.extractpdf4j.intelligence;

import java.util.*;

/** Explicit, opt-in calibration from externally labelled outcomes.
 * No probability is fabricated for an unsupported or unrepresented stratum.
 * Training family identifiers are retained to reject evaluation leakage. */
public final class SemanticCalibration {
    private SemanticCalibration(){}
    public record Example(String family,SemanticConfidence.Dimension dimension,SemanticConfidence.Support support,
                          Double rawScore,boolean correct){
        public Example{
            if(family==null||family.isBlank()||dimension==null||support==null||
                    rawScore!=null&&(!Double.isFinite(rawScore)||rawScore<0||rawScore>100))
                throw new IllegalArgumentException("Invalid calibration example");
            if(rawScore!=null&&dimension!=SemanticConfidence.Dimension.OCR_RECOGNITION&&dimension!=SemanticConfidence.Dimension.LABEL_VALUE_ASSOCIATION)
                throw new IllegalArgumentException("Score belongs to its own dimension");
        }
    }
    public record Stratum(SemanticConfidence.Dimension dimension,SemanticConfidence.Support support,int scoreBand){}
    public record Estimate(double probability,int labelled,int correct,double lower95,double upper95){}
    public record Metrics(int labelled,int covered,int correct,double coverage,Double brier,Double expectedCalibrationError){}
    public static final class Model {
        private final Map<Stratum,Estimate> estimates;
        private final Set<String> trainingFamilies;
        private Model(Map<Stratum,Estimate> estimates,Set<String> families){
            this.estimates=Map.copyOf(estimates);this.trainingFamilies=Set.copyOf(families);
        }
        public Map<Stratum,Estimate> estimates(){return estimates;}
        public Set<String> trainingFamilies(){return trainingFamilies;}
        public Optional<Estimate> predict(SemanticConfidence.Assessment a){
            Double score=a.minimumRawOcrConfidence()!=null&&a.minimumRawOcrConfidence()>=0?a.minimumRawOcrConfidence():
                    a.heuristicAssociationSupport()==null?null:a.heuristicAssociationSupport().doubleValue();
            return Optional.ofNullable(estimates.get(stratum(a.dimension(),a.support(),score)));
        }
        public Optional<Estimate> predict(Example e){return Optional.ofNullable(estimates.get(stratum(e.dimension(),e.support(),e.rawScore())));}
        public Metrics evaluate(Collection<Example> examples){
            int n=0,covered=0,correct=0;double brier=0;
            var bins=new TreeMap<Integer,int[]>();var sums=new TreeMap<Integer,Double>();
            for(var e:examples){
                if(trainingFamilies.contains(e.family()))throw new IllegalArgumentException("Calibration/evaluation family overlap");
                n++;var estimate=predict(e);if(estimate.isEmpty())continue;
                double p=estimate.get().probability();covered++;if(e.correct())correct++;
                brier+=Math.pow(p-(e.correct()?1:0),2);
                int bin=Math.min(9,(int)(10*p));var counts=bins.computeIfAbsent(bin,k->new int[2]);counts[0]++;counts[1]+=e.correct()?1:0;sums.merge(bin,p,Double::sum);
            }
            double ece=0;for(var e:bins.entrySet())ece+=Math.abs(e.getValue()[1]-sums.get(e.getKey()));
            return new Metrics(n,covered,correct,n==0?0:(double)covered/n,covered==0?null:brier/covered,covered==0?null:ece/covered);
        }
    }
    /** Fixed score bands, minimum sample count AND minimum distinct families.
     * Beta(1,1) posterior mean is not raw OCR confidence. Wilson intervals
     * describe labelled sample uncertainty. Fit parameters are explicit. */
    public static Model fit(Collection<Example> examples,int minimumExamples,int minimumFamilies){
        if(minimumExamples<10||minimumFamilies<2||examples.size()>1_000_000)throw new IllegalArgumentException("Insufficient calibration sampling policy");
        var groups=new LinkedHashMap<Stratum,List<Example>>();var families=new HashSet<String>();
        for(var e:examples){families.add(e.family());groups.computeIfAbsent(stratum(e.dimension(),e.support(),e.rawScore()),k->new ArrayList<>()).add(e);}
        var estimates=new LinkedHashMap<Stratum,Estimate>();
        for(var e:groups.entrySet()){
            var values=e.getValue();int n=values.size();
            if(n<minimumExamples||values.stream().map(Example::family).distinct().count()<minimumFamilies)continue;
            int k=(int)values.stream().filter(Example::correct).count();double p=(double)k/n,z=1.959963984540054,den=1+z*z/n;
            double center=(p+z*z/(2*n))/den,half=z*Math.sqrt(p*(1-p)/n+z*z/(4.0*n*n))/den;
            estimates.put(e.getKey(),new Estimate((k+1.0)/(n+2),n,k,Math.max(0,center-half),Math.min(1,center+half)));
        }
        return new Model(estimates,families);
    }
    private static Stratum stratum(SemanticConfidence.Dimension dimension,SemanticConfidence.Support support,Double raw){
        return new Stratum(dimension,support,raw==null?-1:Math.min(4,(int)(raw/20)));
    }
}
