package com.extractpdf4j.ocr;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import static com.extractpdf4j.ocr.OcrDocument.*;

/** Observed-only checks for insurance arithmetic and explicit currency distinctions.
 * Does not infer eligibility, insurer rules, clinical meaning, authenticity or legal obligations.
 */
final class OcrDomainValidation {
    private OcrDomainValidation(){}
    private record Amount(BigDecimal number,String unit){}
    private static final Pattern MONEY=Pattern.compile("^([A-Z]{3}\\s*)?([$£€₹])?\\s*(-?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,4})?)\\s*([A-Z]{3})?$");
    private static Amount amount(String raw){
        var m=MONEY.matcher(raw.strip().toUpperCase(Locale.ROOT));if(!m.matches())return null;
        String before=m.group(1)==null?"":m.group(1).strip(),after=m.group(4)==null?"":m.group(4);
        String code=before.isEmpty()?after:before;
        if(!before.isEmpty()&&!after.isEmpty()&&!before.equals(after))return null;
        String symbol=m.group(2)==null?"":m.group(2);
        if(!code.isEmpty()){
            try{java.util.Currency.getInstance(code);}catch(IllegalArgumentException invalid){return null;}
            if(!symbol.isEmpty()){
                boolean consistent=switch(symbol){case "$"->Set.of("USD","NZD","AUD","CAD","SGD","HKD").contains(code);case "£"->code.equals("GBP");case "€"->code.equals("EUR");case "₹"->code.equals("INR");default->false;};
                if(!consistent)return null;
            }
        }
        // Bare dollar is intentionally distinct from named NZD/AUD/USD.
        return new Amount(new BigDecimal(m.group(3).replace(",","")),code.isEmpty()?symbol:code);
    }
    static boolean validAmountSyntax(String text){return amount(text)!=null;}
    static void validate(List<Field> fields,List<Validation> validations){
        var byKey=new HashMap<String,List<Field>>();
        for(var f:fields)byKey.computeIfAbsent(f.key(),key->new ArrayList<>()).add(f);
        // Explicit labels may surround a misread, unsupported or ambiguous
        // amount. Keep it as observed but require review rather than implying
        // that successful label association verified the financial value.
        var monetary=Set.of("subtotal","tax","total","amount_paid","amount_due","discount","shipping",
                "claim_amount","benefit_amount","patient_contribution","deductible","eligible_amount");
        var declared=byKey.getOrDefault("payment_currency",List.of());
        String currency=declared.size()==1?declared.get(0).value().strip().toUpperCase(Locale.ROOT):"";
        for(var f:fields)if(monetary.contains(f.key())){
            Amount a=amount(f.value());
            if(a==null){
                validations.add(new Validation("FINANCIAL_FORMAT_UNVERIFIED",ValidationStatus.UNVERIFIED,
                        "Observed monetary format or currency is not verified; original text retained",f.tokenIndices()));
            }else if(!currency.isEmpty()&&a.unit().length()==3&&!currency.equals(a.unit())){
                validations.add(new Validation("FINANCIAL_CURRENCY_MISMATCH",ValidationStatus.UNVERIFIED,
                        "Observed monetary currency differs from explicit declaration; no conversion inferred",
                        f.tokenIndices()));
            }
        }
        // Explicit eligible amount is compared to itemized benefit plus patient share only
        // when no separate excess/deductible is observed; differing allocations are review, not denial.
        var keys=List.of("eligible_amount","benefit_amount","patient_contribution");
        if(keys.stream().allMatch(k->byKey.getOrDefault(k,List.of()).size()==1)&&!byKey.containsKey("deductible")){
            var parts=keys.stream().map(k->byKey.get(k).get(0)).toList();
            var amounts=parts.stream().map(f->amount(f.value())).toList();
            if(amounts.stream().allMatch(Objects::nonNull)){
                var units=amounts.stream().map(Amount::unit).distinct().toList();
                var ids=parts.stream().flatMap(f->f.tokenIndices().stream()).distinct().toList();
                if(units.size()!=1)validations.add(new Validation("CLAIM_CURRENCY_MISMATCH",ValidationStatus.UNVERIFIED,"Observed amounts use different or ambiguous currency labels; no conversion or reconciliation attempted",ids));
                else{
                    boolean equal=amounts.get(1).number().add(amounts.get(2).number()).compareTo(amounts.get(0).number())==0;
                    validations.add(new Validation("CLAIM_ALLOCATION",equal?ValidationStatus.PASSED:ValidationStatus.UNVERIFIED,
                        equal?"Observed eligible amount equals benefit plus patient contribution; not a coverage determination":"Observed allocation differs; insurer-specific rules or additional charges may explain it",ids));
                }
            }
        }
    }
}
