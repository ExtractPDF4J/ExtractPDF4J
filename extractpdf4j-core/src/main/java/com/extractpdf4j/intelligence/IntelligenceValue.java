package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.OcrEngine.Box;
import com.extractpdf4j.ocr.OcrEvidence;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Explicit, immutable value states. Observed and derived values are created
 * only by checked factories; unresolved candidates never expose a value.
 */
public sealed interface IntelligenceValue permits IntelligenceValue.Observed,IntelligenceValue.Derived,IntelligenceValue.Unresolved {
    enum State { OBSERVED,DERIVED,UNRESOLVED }
    enum Operation { SUM,SUBTRACT,MULTIPLY }
    enum Reason {
        ABSENT_VALUE,MISSING_EVIDENCE,INVALID_EVIDENCE,OUTSIDE_SOURCE_ENVELOPE,
        SOURCE_TEXT_MISMATCH,AMBIGUOUS_SOURCE_SPAN,AMBIGUOUS_ASSOCIATION,AMBIGUOUS_SOURCE_GEOMETRY,
        UNCERTAIN_OBSERVATION,UNSUPPORTED_NORMALIZATION,INVALID_DERIVATION,
        MIXED_CURRENCY,UNKNOWN_CURRENCY,REUSED_EVIDENCE,DIFFERENT_OBSERVATION_SETS
    }
    State state();
    String method();
    List<EvidenceCatalog.Ref> evidenceRefs();
    Optional<ValueNormalization.Normalized> normalized();

    /** UTF-16 range within an immutable raw OCR token. A line-level token's
     * full box remains its source geometry; no fabricated sub-token box. */
    record Piece(EvidenceCatalog.Ref ref,int startInclusive,int endExclusive) {
        public Piece {
            Objects.requireNonNull(ref);if(startInclusive<0||endExclusive<=startInclusive)
                throw new IllegalArgumentException("Invalid source text range");
        }
    }
    final class Observed implements IntelligenceValue {
        private final String observedText,method;
        private final ValueNormalization.Normalized normalized;
        private final List<Piece> pieces;
        private final List<EvidenceCatalog.Entry> source;
        private final Box sourceBox;
        private Observed(String observedText,String method,ValueNormalization.Normalized normalized,
                         List<Piece> pieces,List<EvidenceCatalog.Entry> source,Box sourceBox){
            this.observedText=observedText;this.method=method;this.normalized=normalized;
            this.pieces=List.copyOf(pieces);this.source=List.copyOf(source);this.sourceBox=sourceBox;
        }
        public State state(){return State.OBSERVED;}
        public String method(){return method;}
        public String observedText(){return observedText;}
        public List<Piece> pieces(){return pieces;}
        public List<EvidenceCatalog.Entry> source(){return source;}
        public int page(){return source.get(0).ref().page();}
        public Box sourceBox(){return sourceBox;}
        /** Raw engine score minimum, not calibrated probability. */
        public double minimumRawConfidence(){return source.stream().mapToDouble(EvidenceCatalog.Entry::confidence).min().orElse(-1);}
        public List<EvidenceCatalog.Ref> evidenceRefs(){return source.stream().map(EvidenceCatalog.Entry::ref).toList();}
        public Optional<ValueNormalization.Normalized> normalized(){return Optional.of(normalized);}
    }
    final class Derived implements IntelligenceValue {
        private final Operation operation;
        private final List<Observed> inputs;
        private final ValueNormalization.Normalized normalized;
        private Derived(Operation operation,List<Observed> inputs,ValueNormalization.Normalized normalized){
            this.operation=operation;this.inputs=List.copyOf(inputs);this.normalized=normalized;
        }
        public State state(){return State.DERIVED;}
        public String method(){return "exact-decimal-v1";}
        public Operation operation(){return operation;}
        public List<Observed> inputs(){return inputs;}
        public Optional<ValueNormalization.Normalized> normalized(){return Optional.of(normalized);}
        public List<EvidenceCatalog.Ref> evidenceRefs(){return inputs.stream().flatMap(x->x.evidenceRefs().stream()).toList();}
        public double minimumRawConfidence(){return inputs.stream().mapToDouble(Observed::minimumRawConfidence).min().orElse(-1);}
    }
    final class Unresolved implements IntelligenceValue {
        private final Reason reason;
        private final String candidate,method;
        private final List<EvidenceCatalog.Ref> refs;
        private Unresolved(Reason reason,String candidate,String method,List<EvidenceCatalog.Ref> refs){
            this.reason=Objects.requireNonNull(reason);this.candidate=candidate;this.method=method;this.refs=List.copyOf(refs);
        }
        public State state(){return State.UNRESOLVED;}
        public Reason reason(){return reason;}
        public String method(){return method;}
        /** Non-asserted diagnostic candidate, never an extracted value. */
        public Optional<String> candidate(){return Optional.ofNullable(candidate);}
        public List<EvidenceCatalog.Ref> evidenceRefs(){return refs;}
        public Optional<ValueNormalization.Normalized> normalized(){return Optional.empty();}
    }

    static IntelligenceValue resolve(EvidenceCatalog catalog,int page,List<Integer> indices,Box declaredEnvelope,
                                     String candidate,String method,ValueNormalization.Type type,boolean associationUncertain){
        return resolveInternal(catalog,page,indices,declaredEnvelope,candidate,method,type,associationUncertain,false);
    }
    /** Opt-in explicit recognition corroboration: unchanged literal and
     * raw confidence, a strong agreeing retry, no reliable contradiction.
     * No earlier API path uses this additional rule. */
    static IntelligenceValue resolveCorroborated(EvidenceCatalog catalog,int page,List<Integer> indices,Box declaredEnvelope,
                                     String candidate,String method,ValueNormalization.Type type,boolean associationUncertain){
        return resolveInternal(catalog,page,indices,declaredEnvelope,candidate,method,type,associationUncertain,true);
    }
    static boolean corroborated(EvidenceCatalog.Entry entry){
        if(entry.status()!=OcrEvidence.Status.CONFIRMED||entry.confidence()<50||entry.confidenceScope()!=com.extractpdf4j.ocr.OcrEngine.ConfidenceScope.WORD)return false;
        String raw=ValueNormalization.text(entry.rawText());
        var agreeing=entry.alternatives().stream().filter(a->a.text()!=null&&a.engine()!=null&&
                a.confidenceScope()==com.extractpdf4j.ocr.OcrEngine.ConfidenceScope.WORD&&ValueNormalization.text(a.text()).equals(raw)).toList();
        return agreeing.stream().anyMatch(a->a.confidence()>=90)&&agreeing.stream().map(a->a.engine()+":"+a.psm()).distinct().count()>=2&&
                entry.alternatives().stream().noneMatch(a->a.text()==null||a.engine()==null||a.confidence()>=65&&
                        !ValueNormalization.text(a.text()).isEmpty()&&!ValueNormalization.text(a.text()).equals(raw));
    }
    private static IntelligenceValue resolveInternal(EvidenceCatalog catalog,int page,List<Integer> indices,Box declaredEnvelope,
                                     String candidate,String method,ValueNormalization.Type type,boolean associationUncertain,boolean useCorroboration){
        Objects.requireNonNull(catalog);Objects.requireNonNull(indices);Objects.requireNonNull(type);
        String provenance=method==null||method.isBlank()?"unspecified":method;
        var refs=new ArrayList<EvidenceCatalog.Ref>();var sources=new ArrayList<EvidenceCatalog.Entry>();
        var seen=new HashSet<Integer>();
        for(Integer i:indices){
            if(i==null||!seen.add(i))return unresolved(Reason.INVALID_EVIDENCE,candidate,provenance,refs);
            var source=catalog.get(page,i);
            if(source.isEmpty())return unresolved(Reason.MISSING_EVIDENCE,candidate,provenance,refs);
            sources.add(source.get());refs.add(source.get().ref());
        }
        if(candidate==null||ValueNormalization.text(candidate).isEmpty())
            return unresolved(Reason.ABSENT_VALUE,null,provenance,refs);
        if(sources.isEmpty()||declaredEnvelope==null||method==null||method.isBlank())
            return unresolved(Reason.MISSING_EVIDENCE,candidate,provenance,refs);
        for(var entry:sources){
            if(!containsHalf(declaredEnvelope,entry.sourceBox()))
                return unresolved(Reason.OUTSIDE_SOURCE_ENVELOPE,candidate,provenance,refs);
        }
        // Preserve source-provided order rather than geometry-reordering
        // rotated or multi-script evidence. Match exact NFC/whitespace words.
        record Word(EvidenceCatalog.Entry entry,int start,int end,String normalized) {}
        var wordPattern=Pattern.compile("[^\\p{javaWhitespace}\\p{Z}]+");
        var words=new ArrayList<Word>();
        for(var entry:sources){
            var m=wordPattern.matcher(entry.rawText());
            while(m.find())words.add(new Word(entry,m.start(),m.end(),Normalizer.normalize(m.group(),Normalizer.Form.NFC)));
        }
        var wanted=Arrays.asList(ValueNormalization.text(candidate).split(" "));
        int start=-1;
        for(int i=0;i+wanted.size()<=words.size();i++){
            boolean same=true;
            for(int j=0;j<wanted.size();j++)if(!wanted.get(j).equals(words.get(i+j).normalized())){same=false;break;}
            if(same){
                if(start!=-1)return unresolved(Reason.AMBIGUOUS_SOURCE_SPAN,candidate,provenance,refs);
                start=i;
            }
        }
        if(start<0)return unresolved(Reason.SOURCE_TEXT_MISMATCH,candidate,provenance,refs);
        var matched=words.subList(start,start+wanted.size());
        var pieces=new ArrayList<Piece>();var selected=new ArrayList<EvidenceCatalog.Entry>();
        for(var w:matched){
            if(!pieces.isEmpty()&&pieces.get(pieces.size()-1).ref().equals(w.entry().ref())){
                var prev=pieces.remove(pieces.size()-1);
                pieces.add(new Piece(prev.ref(),prev.startInclusive(),w.end()));
            }else{
                pieces.add(new Piece(w.entry().ref(),w.start(),w.end()));selected.add(w.entry());
            }
        }
        var selectedRefs=selected.stream().map(EvidenceCatalog.Entry::ref).toList();
        if(associationUncertain)return unresolved(Reason.AMBIGUOUS_ASSOCIATION,candidate,provenance,selectedRefs);
        // An inline association may not assemble arbitrary tokens across
        // lines. Validate in the upright frame when supplied; if absent,
        // an apparent multi-line/rotated span must wait for layout recovery.
        if("legacy_field:inline".equals(provenance)&&!commonHorizontalBand(selected))
            return unresolved(Reason.AMBIGUOUS_SOURCE_GEOMETRY,candidate,provenance,selectedRefs);
        if(selected.stream().anyMatch(e->uncertain(e)&&!(useCorroboration&&(corroborated(e)||SemanticTables.visualCaret(e)||SemanticTables.nativeWord(e)))))
            return unresolved(Reason.UNCERTAIN_OBSERVATION,candidate,provenance,selectedRefs);
        // Material monetary assertions require the existing strong OCR evidence
        // tier (90), or independent agreement/native corroboration. A single
        // moderately confident digit recognition is not reliable financial proof.
        // Raw scores are not calibrated probabilities; this is a conservative
        // abstention guard, not an automatic correction or accuracy guarantee.
        if(type==ValueNormalization.Type.MONEY&&selected.stream().anyMatch(e->
                e.confidence()<90&&!corroborated(e)&&!SemanticTables.nativeWord(e)))
            return unresolved(Reason.UNCERTAIN_OBSERVATION,candidate,provenance,selectedRefs);
        var raw=new ArrayList<String>();
        for(int i=0;i<pieces.size();i++){
            var part=pieces.get(i);raw.add(selected.get(i).rawText().substring(part.startInclusive(),part.endExclusive()));
        }
        String observed=String.join(" ",raw);
        var normalized=ValueNormalization.normalize(observed,type);
        if(normalized.isEmpty())return unresolved(Reason.UNSUPPORTED_NORMALIZATION,candidate,provenance,selectedRefs);
        return new Observed(observed,provenance,normalized.get(),pieces,selected,union(selected.stream().map(EvidenceCatalog.Entry::sourceBox).toList()));
    }
    static IntelligenceValue unresolved(Reason reason,String candidate,String method,List<EvidenceCatalog.Ref> refs){
        return new Unresolved(reason,candidate,method==null||method.isBlank()?"unspecified":method,refs.stream().distinct().toList());
    }
    private static boolean commonHorizontalBand(List<EvidenceCatalog.Entry> entries){
        if(entries.size()<2)return true;
        boolean upright=entries.stream().allMatch(e->e.analysisBox()!=null);
        double top=Double.NEGATIVE_INFINITY,bottom=Double.POSITIVE_INFINITY,minHeight=Double.POSITIVE_INFINITY;
        for(var e:entries){
            Box b=upright?e.analysisBox():e.sourceBox();
            top=Math.max(top,b.y());bottom=Math.min(bottom,b.y()+b.height());minHeight=Math.min(minHeight,b.height());
        }
        return minHeight>0&&bottom-top>=.5*minHeight;
    }
    private static boolean uncertain(EvidenceCatalog.Entry entry){
        if(entry.status()==OcrEvidence.Status.REVIEW_REQUIRED||entry.confidence()<65||
                entry.confidenceScope()==com.extractpdf4j.ocr.OcrEngine.ConfidenceScope.UNKNOWN)return true;
        String source=ValueNormalization.text(entry.rawText());
        // A reliable contrary observation should not be silently overwritten.
        return entry.alternatives().stream().anyMatch(a->a.text()==null||a.engine()==null||
                Double.isFinite(a.confidence())&&a.confidence()>=65&&!ValueNormalization.text(a.text()).isEmpty()&&
                        !ValueNormalization.text(a.text()).equals(source));
    }
    private static boolean containsHalf(Box envelope,Box token){
        if(token.width()<=0||token.height()<=0||envelope.width()<=0||envelope.height()<=0)return false;
        double w=Math.max(0,Math.min(envelope.x()+envelope.width(),token.x()+token.width())-Math.max(envelope.x(),token.x()));
        double h=Math.max(0,Math.min(envelope.y()+envelope.height(),token.y()+token.height())-Math.max(envelope.y(),token.y()));
        return w*h>=.5*token.width()*token.height();
    }
    private static Box union(List<Box> boxes){
        double x=Double.POSITIVE_INFINITY,y=x,r=Double.NEGATIVE_INFINITY,b=r;
        for(var box:boxes){x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());}
        return new Box(x,y,r-x,b-y);
    }

    /**
     * Explicit exact financial derivation. Never accepts an unresolved
     * or previously derived input, reuses evidence, invents currency, or
     * overwrites an observed total. A failed calculation is unresolved.
     */
    static IntelligenceValue derive(Operation operation,List<? extends IntelligenceValue> inputs){
        Objects.requireNonNull(operation);Objects.requireNonNull(inputs);
        var refs=inputs.stream().filter(Objects::nonNull).flatMap(v->v.evidenceRefs().stream()).toList();
        String method="exact-decimal-v1";
        if(inputs.size()<2||inputs.size()>100||operation!=Operation.SUM&&inputs.size()!=2||
                inputs.stream().anyMatch(x->!(x instanceof Observed)))
            return unresolved(Reason.INVALID_DERIVATION,null,method,refs);
        var observed=inputs.stream().map(Observed.class::cast).toList();
        if(refs.stream().map(EvidenceCatalog.Ref::observationSetId).distinct().count()!=1)
            return unresolved(Reason.DIFFERENT_OBSERVATION_SETS,null,method,refs);
        if(new HashSet<>(refs).size()!=refs.size())return unresolved(Reason.REUSED_EVIDENCE,null,method,refs);
        var values=observed.stream().map(v->v.normalized().orElseThrow()).toList();
        if(values.stream().anyMatch(v->v.decimal().isEmpty()))return unresolved(Reason.INVALID_DERIVATION,null,method,refs);
        var money=values.stream().filter(v->v.type()==ValueNormalization.Type.MONEY).toList();
        if(money.stream().anyMatch(v->v.currency()==null||Set.of("XXX","XTS").contains(v.currency())))
            return unresolved(Reason.UNKNOWN_CURRENCY,null,method,refs);
        String currency=money.isEmpty()?null:money.get(0).currency();
        if(money.stream().anyMatch(v->!v.currency().equals(currency))||
                operation==Operation.MULTIPLY&&money.size()>1||
                operation!=Operation.MULTIPLY&&!money.isEmpty()&&money.size()!=values.size())
            return unresolved(Reason.MIXED_CURRENCY,null,method,refs);
        var numbers=values.stream().map(v->v.decimal().orElseThrow()).toList();
        BigDecimal result=switch(operation){
            case SUM -> numbers.stream().reduce(BigDecimal.ZERO,BigDecimal::add);
            case SUBTRACT -> numbers.get(0).subtract(numbers.get(1));
            case MULTIPLY -> numbers.get(0).multiply(numbers.get(1));
        };
        return new Derived(operation,observed,new ValueNormalization.Normalized(currency==null?ValueNormalization.Type.DECIMAL:
                ValueNormalization.Type.MONEY,result.toPlainString(),currency));
    }
}
