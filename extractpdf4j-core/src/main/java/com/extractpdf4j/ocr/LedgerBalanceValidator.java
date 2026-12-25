package com.extractpdf4j.ocr;

import java.math.BigDecimal;
import java.util.*;

/** Configured decimal-dot ledger: next balance = previous + credit - debit. No locale/schema guessing. */
public final class LedgerBalanceValidator implements OcrTableValidator {
    private final int debit,credit,balance,firstRow;
    public LedgerBalanceValidator(int debit,int credit,int balance,int firstRow) {
        if(debit<0||credit<0||balance<0||firstRow<0||debit==credit||debit==balance||credit==balance)throw new IllegalArgumentException("Distinct zero-based ledger columns and a first data row are required");
        this.debit=debit;this.credit=credit;this.balance=balance;this.firstRow=firstRow;
    }
    public List<Issue> validate(OcrLayout.Grid table) {
        List<Issue> issues=new ArrayList<>();
        if(Math.max(debit,Math.max(credit,balance))>=table.columns())return List.of(new Issue(-1,-1,"LEDGER_SCHEMA_MISMATCH","Configured ledger columns are outside the detected table"));
        var values=table.asTable();BigDecimal previous=null;
        for(int r=firstRow;r<table.rows();r++) {
            BigDecimal b=amount(values.cell(r,balance),false),d=amount(values.cell(r,debit),true),c=amount(values.cell(r,credit),true);
            if(b==null){issues.add(new Issue(r,balance,"INVALID_BALANCE","Balance is missing or does not match the configured decimal-dot money format"));previous=null;continue;}
            if(d==null)issues.add(new Issue(r,debit,"INVALID_DEBIT","Debit does not match the configured money format"));
            if(c==null)issues.add(new Issue(r,credit,"INVALID_CREDIT","Credit does not match the configured money format"));
            if(previous!=null&&d!=null&&c!=null&&previous.add(c).subtract(d).compareTo(b)!=0) {
                for(int col:new int[]{debit,credit,balance})issues.add(new Issue(r,col,"BALANCE_MISMATCH","Recognized amounts do not reconcile; review this row and the preceding balance"));
                if(r>firstRow)issues.add(new Issue(r-1,balance,"BALANCE_MISMATCH","Preceding balance participates in an unresolved reconciliation mismatch"));
            }previous=b;
        }return List.copyOf(issues);
    }
    private static BigDecimal amount(String text,boolean zeroAllowed) {
        String s=text.trim();if(zeroAllowed&&(s.isEmpty()||s.equals("-")))return BigDecimal.ZERO;
        boolean negative=s.startsWith("(")&&s.endsWith(")");if(negative){s=s.substring(1,s.length()-1);if(s.startsWith("-")||s.startsWith("+"))return null;}
        if(!s.matches("[+-]?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)\\.[0-9]{2}"))return null;
        try{BigDecimal n=new BigDecimal(s.replace(",",""));return negative?n.negate():n;}catch(NumberFormatException e){return null;}
    }
}
