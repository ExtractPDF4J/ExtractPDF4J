package com.extractpdf4j.ocr;

import java.util.*;
import java.util.regex.Pattern;

/** Decodes observed standard-length TD1/TD2/TD3 MRZ lines. Never substitutes lookalike characters. */
public final class MrzDecoder {
    private MrzDecoder() {}
    private static final Pattern ALPHABET=Pattern.compile("[A-Z0-9<]+");
    public enum Format { TD1, TD2, TD3 }
    public record Value(String key,String rawValue,int line) {}
    public record Decoded(Format format,List<Value> values,boolean checksumsValid,List<String> failedChecks) {
        public Decoded {values=List.copyOf(values);failedChecks=List.copyOf(failedChecks);}
    }
    public static Optional<Decoded> decode(List<String> lines) {
        int n=lines.size();
        if(n!=2&&n!=3)return Optional.empty();
        String a=lines.get(0),b=lines.get(1);
        if(lines.stream().anyMatch(s->!ALPHABET.matcher(s).matches()))return Optional.empty();
        Format format;
        if(n==3&&lines.stream().allMatch(s->s.length()==30)&&identity(a))format=Format.TD1;
        else if(n==2&&a.length()==36&&b.length()==36&&identity(a))format=Format.TD2;
        else if(n==2&&a.length()==44&&b.length()==44&&a.startsWith("P"))format=Format.TD3;
        else return Optional.empty();
        List<Value> values=new ArrayList<>();
        List<String> failures=new ArrayList<>();
        put(values,"mrz_issuing_country",a.substring(2,5),0);
        if(format==Format.TD1) {
            String document=a.substring(5,14),birth=b.substring(0,6),expiry=b.substring(8,14);
            check(failures,"document",document,a.charAt(14));
            check(failures,"birth",birth,b.charAt(6));
            check(failures,"expiry",expiry,b.charAt(14));
            check(failures,"composite",a.substring(5,30)+b.substring(0,7)+b.substring(8,15)+b.substring(18,29),b.charAt(29));
            put(values,"mrz_document_number",document.replaceFirst("<+$",""),0);
            put(values,"mrz_date_of_birth",birth,1);put(values,"mrz_date_of_expiry",expiry,1);
            put(values,"mrz_sex",b.substring(7,8),1);put(values,"mrz_nationality",b.substring(15,18),1);
            names(values,lines.get(2),2);
        } else {
            String number=b.substring(0,9),birth=b.substring(13,19),expiry=b.substring(21,27);
            check(failures,"document",number,b.charAt(9));check(failures,"birth",birth,b.charAt(19));check(failures,"expiry",expiry,b.charAt(27));
            if(format==Format.TD3) {
                String optional=b.substring(28,42);
                if(!(optional.chars().allMatch(c->c=='<')&&b.charAt(42)=='<'))
                    check(failures,"optional_data",optional,b.charAt(42));
                check(failures,"composite",b.substring(0,10)+b.substring(13,20)+b.substring(21,43),b.charAt(43));
            } else check(failures,"composite",b.substring(0,10)+b.substring(13,20)+b.substring(21,35),b.charAt(35));
            put(values,"mrz_document_number",number.replaceFirst("<+$",""),1);
            put(values,"mrz_nationality",b.substring(10,13),1);put(values,"mrz_date_of_birth",birth,1);
            put(values,"mrz_sex",b.substring(20,21),1);put(values,"mrz_date_of_expiry",expiry,1);
            names(values,a.substring(5),0);
        }
        // Numeric date positions and basic field character constraints matter even when a checksum matches.
        for(Value value:values) {
            if(value.key().startsWith("mrz_date_")&&!value.rawValue().matches("[0-9]{6}"))failures.add(value.key()+"_shape");
            if(value.key().equals("mrz_sex")&&!value.rawValue().matches("[MFX<]"))failures.add("sex_shape");
        }
        return Optional.of(new Decoded(format,values,failures.isEmpty(),failures));
    }
    private static boolean identity(String a) {return !a.isEmpty()&&"IAC".indexOf(a.charAt(0))>=0;}
    private static void names(List<Value> v,String raw,int line) {
        String[] names=raw.split("<<",2);
        put(v,"mrz_surname",names[0].replace('<',' ').strip(),line);
        if(names.length==2)put(v,"mrz_given_names",names[1].replace('<',' ').strip(),line);
    }
    private static void put(List<Value> values,String key,String raw,int line) {if(!raw.isBlank())values.add(new Value(key,raw,line));}
    private static void check(List<String> failures,String key,String text,char expected) {
        int sum=0;int[] weights={7,3,1};
        for(int i=0;i<text.length();i++){char c=text.charAt(i);int val=c=='<'?0:c>='0'&&c<='9'?c-'0':c-'A'+10;sum+=val*weights[i%3];}
        if(expected<'0'||expected>'9'||sum%10!=expected-'0')failures.add(key);
    }
}
