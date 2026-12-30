package com.extractpdf4j.ocr;

import java.util.*;
import java.util.regex.Pattern;
import static com.extractpdf4j.ocr.OcrDocument.*;

/** Only permit a single glyph substitution corroborated by a word-level crop.
 * Never repair a code, name or identifier by guessing its intended alphabet. */
final class NumericFieldRecovery {
    private static final Set<String> MONEY=Set.of("total","subtotal","amount_paid","amount_due",
            "discount","shipping","tax","benefit_amount","claim_amount","eligible_amount","patient_contribution");
    private static final Pattern DECIMAL=Pattern.compile(
            "(?:[A-Z]{3} )?[$£€₹]?([0-9OIS]{1,12}(?:,[0-9OIS]{3}){0,3}[.][0-9OIS]{2})");

    private NumericFieldRecovery() {}

    static void apply(List<Field> fields,OcrEvidence evidence,List<Validation> checks) {
        for(int i=0;i<fields.size();i++) {
            Field field=fields.get(i);
            if(!MONEY.contains(field.key()))continue;
            var match=DECIMAL.matcher(field.value());
            if(!match.matches())continue;
            String raw=match.group(1);
            String digits=raw.replace('O','0').replace('I','1').replace('S','5');
            if(raw.equals(digits)||raw.chars().filter(c->c=='O'||c=='I'||c=='S').count()!=1)continue;
            var matches=field.tokenIndices().stream().map(evidence.fields()::get)
                    .filter(t->t.rawText().equals(raw)||t.rawText().equals(field.value())).toList();
            if(matches.size()!=1)continue;
            var token=matches.get(0);
            String value=field.value().substring(0,match.start(1))+digits;
            String target=token.rawText().equals(raw)?digits:value;
            var alternatives=token.observations().stream().skip(1).filter(o->!o.text().isBlank()).toList();
            if(alternatives.isEmpty() || alternatives.stream().anyMatch(o->!o.text().equals(target)) ||
                    alternatives.stream().noneMatch(o->o.confidenceScope()==OcrEngine.ConfidenceScope.WORD
                            && o.confidence()>=85 && o.confidence()>token.confidence()))continue;
            fields.set(i,new Field(field.key(),field.label(),value,field.sourceBox(),field.tokenIndices(),
                    field.minimumOcrConfidence(),true,"numeric_retry"));
            checks.add(new Validation("NUMERIC_RETRY",ValidationStatus.UNVERIFIED,
                    "A crop supports a numeric glyph correction. Verify the original text.",field.tokenIndices()));
        }
    }
}
