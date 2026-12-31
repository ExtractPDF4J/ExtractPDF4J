package com.extractpdf4j.intelligence;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Exact numeric interpretation of unambiguous observed scientific notation.
 * This is derived metadata, not replacement source text or a guessed unit. */
public final class SemanticScientificNotation {
    private SemanticScientificNotation(){}
    private static final String MANTISSA="([+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+))";
    private static final Pattern E=Pattern.compile(MANTISSA+"[eE]([+-]?[0-9]{1,3})");
    private static final Pattern TIMES=Pattern.compile(MANTISSA+" ?[×·] ?10\\^([+-]?[0-9]{1,3})");
    private static final Pattern POWER=Pattern.compile("10\\^([+-]?[0-9]{1,3})");
    public record NumericInterpretation(IntelligenceValue.Observed source,BigDecimal exactValue,String method){}
    public static Optional<NumericInterpretation> interpret(IntelligenceValue value){
        if(!(value instanceof IntelligenceValue.Observed o))return Optional.empty();
        return exact(o.observedText()).map(n->new NumericInterpretation(o,n,"exact-observed-scientific-notation"));
    }
    public static Optional<BigDecimal> exact(String text){
        if(text==null||text.length()>128)return Optional.empty();
        String s=ValueNormalization.text(text);
        var m=E.matcher(s);if(!m.matches())m=TIMES.matcher(s);
        try{
            if(m.matches())return bounded(m.group(1),m.group(2));
            var p=POWER.matcher(s);if(p.matches())return bounded("1",p.group(1));
        }catch(NumberFormatException|ArithmeticException e){return Optional.empty();}
        return Optional.empty();
    }
    private static Optional<BigDecimal> bounded(String mantissa,String exponent){
        int e=Integer.parseInt(exponent);if(Math.abs(e)>100)return Optional.empty();var v=new BigDecimal(mantissa).scaleByPowerOfTen(e);return Optional.of(v.scale()<0?v.setScale(0):v);
    }
}
