package com.extractpdf4j.intelligence;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

/** Lossless, explicitly typed parsing only; no OCR glyph substitutions,
 * date guessing, currency inference, rounding, fuzzy matching or tolerance. */
public final class ValueNormalization {
    private ValueNormalization(){}
    public enum Type { TEXT, DECIMAL, MONEY, ISO_DATE, CURRENCY_CODE }
    public record Normalized(Type type,String value,String currency) {
        public Normalized {
            Objects.requireNonNull(type);Objects.requireNonNull(value);
            if(currency!=null&&type!=Type.MONEY)throw new IllegalArgumentException("Currency only on money");
        }
        public Optional<BigDecimal> decimal(){
            return type==Type.DECIMAL||type==Type.MONEY?Optional.of(new BigDecimal(value)):Optional.empty();
        }
    }
    private static final Pattern SPACE=Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private static final Pattern DECIMAL=Pattern.compile("[+-]?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]+)?");
    private static final Pattern MONEY=Pattern.compile("(?:(?<code>[A-Z]{3}) )?(?<number>[+-]?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]+)?)");
    public static String text(String raw){
        return SPACE.matcher(Normalizer.normalize(Objects.requireNonNull(raw),Normalizer.Form.NFC)).replaceAll(" ").strip();
    }
    public static Optional<Normalized> normalize(String raw,Type type){
        Objects.requireNonNull(type);
        String s=text(raw);
        if(s.isEmpty())return Optional.empty();
        try{
            return switch(type){
                case TEXT -> Optional.of(new Normalized(type,s,null));
                case DECIMAL -> decimal(s).map(n->new Normalized(type,n.toPlainString(),null));
                case MONEY -> {
                    var m=MONEY.matcher(s);
                    if(!m.matches())yield Optional.empty();
                    String code=m.group("code");
                    if(code!=null&&!validCurrency(code))yield Optional.empty();
                    yield decimal(m.group("number")).map(n->new Normalized(type,n.toPlainString(),code));
                }
                case ISO_DATE -> {
                    if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))yield Optional.empty();
                    yield Optional.of(new Normalized(type,LocalDate.parse(s).toString(),null));
                }
                case CURRENCY_CODE -> validCurrency(s)?Optional.of(new Normalized(type,s,null)):Optional.empty();
            };
        }catch(DateTimeParseException|ArithmeticException ex){return Optional.empty();}
    }
    private static boolean validCurrency(String code){
        if(!code.matches("[A-Z]{3}"))return false;
        try{Currency.getInstance(code);return true;}catch(IllegalArgumentException ex){return false;}
    }
    private static Optional<BigDecimal> decimal(String s){
        // Bound exact arithmetic on untrusted OCR strings, not a recognition limit.
        if(s.length()>128||!DECIMAL.matcher(s).matches())return Optional.empty();
        try{return Optional.of(new BigDecimal(s.replace(",","")));}catch(NumberFormatException ex){return Optional.empty();}
    }
}
