package com.extractpdf4j.intelligence;

import java.math.BigDecimal;
import java.util.*;

/** Exact, non-mutating comparison of an independently observed total and
 * a caller-selected calculation. It does not infer which operands belong
 * to a total. No tolerance or currency conversion is assumed. */
public final class Reconciliation {
    private Reconciliation(){}
    public enum Status { MATCH, MISMATCH, UNRESOLVED }
    public enum Reason { EXACT_COMPARISON, MISSING_OR_INVALID_VALUE, DIFFERENT_OBSERVATION_SETS,
        REUSED_EVIDENCE, INCOMPATIBLE_UNITS }
    public record Result(Status status,Reason reason,IntelligenceValue observed,IntelligenceValue calculated,
                         Optional<BigDecimal> difference) {}
    public static Result compare(IntelligenceValue observed,IntelligenceValue calculated){
        Objects.requireNonNull(observed);Objects.requireNonNull(calculated);
        if(!(observed instanceof IntelligenceValue.Observed)||!(calculated instanceof IntelligenceValue.Derived))
            return unresolved(observed,calculated,Reason.MISSING_OR_INVALID_VALUE);
        var a=observed.normalized().orElseThrow();var b=calculated.normalized().orElseThrow();
        if(a.decimal().isEmpty()||b.decimal().isEmpty()||a.type()!=b.type()||!Objects.equals(a.currency(),b.currency())||
                a.type()==ValueNormalization.Type.MONEY&&a.currency()==null)
            return unresolved(observed,calculated,Reason.INCOMPATIBLE_UNITS);
        var refs=new ArrayList<>(observed.evidenceRefs());refs.addAll(calculated.evidenceRefs());
        if(refs.stream().map(EvidenceCatalog.Ref::observationSetId).distinct().count()!=1)
            return unresolved(observed,calculated,Reason.DIFFERENT_OBSERVATION_SETS);
        if(new HashSet<>(refs).size()!=refs.size())return unresolved(observed,calculated,Reason.REUSED_EVIDENCE);
        var delta=a.decimal().orElseThrow().subtract(b.decimal().orElseThrow());
        return new Result(delta.signum()==0?Status.MATCH:Status.MISMATCH,Reason.EXACT_COMPARISON,
                observed,calculated,Optional.of(delta));
    }
    private static Result unresolved(IntelligenceValue a,IntelligenceValue b,Reason reason){
        return new Result(Status.UNRESOLVED,reason,a,b,Optional.empty());
    }
}
