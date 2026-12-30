package com.extractpdf4j.ocr;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Source-linked pattern candidates in unlabelled prose. These are not inferred semantic facts. */
public final class OcrEntityExtractor {
    private OcrEntityExtractor(){}
    public enum Kind { EMAIL, URL, PHONE, IBAN, CURRENCY_AMOUNT, DATE }
    public record Entity(Kind kind,String observedText,Box sourceBox,List<Integer> tokenIndices,String validation,boolean requiresReview) {
        public Entity {tokenIndices=List.copyOf(tokenIndices);}
    }
    private record Rule(Kind kind,Pattern pattern){}
    private static final List<Rule> RULES=List.of(
            new Rule(Kind.EMAIL,Pattern.compile("(?i)(?<![\\w.+-])[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}(?![\\w.-])")),
            new Rule(Kind.URL,Pattern.compile("(?i)https?://[^\\s<>]+[^\\s<>.,;:!?)]")),
            new Rule(Kind.IBAN,Pattern.compile("(?<![A-Z0-9])[A-Z]{2}[0-9]{2}(?:[ ]?[A-Z0-9]){11,30}(?![A-Z0-9])")),
            new Rule(Kind.CURRENCY_AMOUNT,Pattern.compile("(?<![\\p{L}\\d])(?:NZD|AUD|USD|GBP|EUR|INR|CAD|JPY|CHF|[$£€₹])\\s*-?\\d+(?:,\\d{3})*(?:\\.\\d{1,4})?(?!\\d)")),
            new Rule(Kind.DATE,Pattern.compile("(?<!\\d)(?:\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{4})(?!\\d)")),
            new Rule(Kind.PHONE,Pattern.compile("(?<![\\d+])\\+\\d{1,3}(?:[ .()-]*\\d){7,13}(?![\\d])"))
    );
    public static List<Entity> extract(OcrEvidence evidence){
        var tokens=evidence.fields();
        var words=IntStream.range(0,tokens.size()).mapToObj(i->{
            var t=tokens.get(i);
            Box geometry=evidence.analysisBoxes().isEmpty()?t.sourceBox():evidence.analysisBoxes().get(i);
            return new Word(t.rawText(),t.confidence(),geometry,0,0,0,0);
        }).toList();
        List<Entity> entities=new ArrayList<>();
        for(var physical:GeometricLayoutEngine.lines(IntStream.range(0,words.size()).boxed().toList(),words)){
            var line=OcrTextOrder.logical(physical,words);
            StringBuilder text=new StringBuilder();List<int[]> spans=new ArrayList<>();
            for(int id:line){if(text.length()>0)text.append(' ');int start=text.length();text.append(words.get(id).text());spans.add(new int[]{start,text.length(),id});}
            if(text.length()>20_000)continue;
            for(Rule rule:RULES){
                var matcher=rule.pattern().matcher(text);
                while(matcher.find()&&entities.size()<2000){
                    String raw=matcher.group();String status="FORMAT_CANDIDATE";
                    if(rule.kind()==Kind.IBAN){
                        String compact=raw.replace(" ","");
                        // Ignore generic country-code-like words unless an IBAN label or checksum gives evidence.
                        boolean checksum=ibanChecksum(compact);
                        if(!checksum&&!text.toString().toUpperCase(Locale.ROOT).contains("IBAN"))continue;
                        status=checksum?"CHECKSUM_MATCH":"CHECKSUM_MISMATCH";
                    }
                    var ids=spans.stream().filter(s->s[0]<matcher.end()&&s[1]>matcher.start()).map(s->s[2]).toList();
                    if(ids.isEmpty())continue;
                    Box box=bounds(ids,tokens);
                    entities.add(new Entity(rule.kind(),raw,box,ids,status,true));
                }
            }
        }
        return List.copyOf(entities);
    }
    static boolean ibanChecksum(String value){
        if(!value.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}"))return false;
        String rearranged=value.substring(4)+value.substring(0,4);int remainder=0;
        for(char c:rearranged.toCharArray()){
            if(c>='0'&&c<='9')remainder=(remainder*10+c-'0')%97;
            else remainder=(remainder*100+c-'A'+10)%97;
        }
        return remainder==1;
    }
    private static Box bounds(List<Integer> ids,List<OcrEvidence.Field> words){
        double x=Double.POSITIVE_INFINITY,y=x,r=0,b=0;
        for(int id:ids){Box v=words.get(id).sourceBox();x=Math.min(x,v.x());y=Math.min(y,v.y());r=Math.max(r,v.x()+v.width());b=Math.max(b,v.y()+v.height());}
        return new Box(x,y,r-x,b-y);
    }
}

