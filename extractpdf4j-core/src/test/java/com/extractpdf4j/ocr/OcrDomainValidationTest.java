package com.extractpdf4j.ocr;

import java.util.*;
import org.junit.jupiter.api.Test;
import static com.extractpdf4j.ocr.OcrDocument.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrDomainValidationTest {
    static Field field(String key,String value,int i){return new Field(key,key,value,new OcrEngine.Box(1,i*20,60,12),List.of(i),99,false,"inline");}
    @Test void checksSameExplicitCurrencyAndNeverConverts(){
        var v=new ArrayList<Validation>();
        OcrDomainValidation.validate(List.of(field("eligible_amount","NZD 100.00",0),field("benefit_amount","NZD $80.00",1),field("patient_contribution","20.00 NZD",2)),v);
        assertEquals(1,v.size());assertEquals(ValidationStatus.PASSED,v.get(0).status());assertEquals(List.of(0,1,2),v.get(0).tokenIndices());
        v.clear();OcrDomainValidation.validate(List.of(field("eligible_amount","NZD 100.00",0),field("benefit_amount","AUD 80.00",1),field("patient_contribution","$20.00",2)),v);
        assertEquals("CLAIM_CURRENCY_MISMATCH",v.get(0).code());assertEquals(ValidationStatus.UNVERIFIED,v.get(0).status());
        v.clear();OcrDomainValidation.validate(List.of(field("eligible_amount","$100.00",0),field("benefit_amount","$70.00",1),field("patient_contribution","$20.00",2)),v);
        assertEquals(ValidationStatus.UNVERIFIED,v.get(0).status());
    }
}
