package com.extractpdf4j.ocr;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import static com.extractpdf4j.ocr.OcrDocument.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/**
 * Conservative fallback for two-column financial line items when semantic grid
 * extraction has no result. Uses observed tokens only, not OCR reading order or
 * generated values. A unique, adjacent run must reconcile to an observed total.
 */
final class OcrSpatialLineItems {
    private static final int TOKEN_BUDGET=2000;
    private static final Pattern MONEY=Pattern.compile("^([A-Z]{3}\\s*)?([$£€₹])?\\s*(-?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,4})?)$");
    private static final Pattern SUMMARY=Pattern.compile("(?i)^(?:sub[ -]?total|total|grand total|amount|balance|tax|gst|vat|discount|rebate|change|cash|payment|paid|outstanding|shipping|freight|deposit|rounding|credit|debit|due)(?:\\b|$)");
    private static final Set<String> ANCHORS=Set.of("subtotal","total","amount_paid");
    private static final Set<String> ADJUSTMENTS=Set.of("tax","discount","shipping","amount_due","patient_contribution","benefit_amount");
    private record Amount(BigDecimal number,String unit) {}
    private record Row(List<Integer> description,List<Integer> amount,Box descriptionBox,Box amountBox,Amount money) {}
    private record Group(List<Row> rows,double lastY) {}

    private OcrSpatialLineItems(){}

    static List<OcrSemanticRecords.Record> extract(Page page){
        Type type=page.classification().type();
        boolean receipt=type==Type.RECEIPT||type==Type.MEDICAL_RECEIPT;
        if(!receipt&&type!=Type.INVOICE)return List.of();
        var evidence=page.evidence();
        var source=evidence.fields();
        if(source.isEmpty()||source.size()>TOKEN_BUDGET||
                source.stream().anyMatch(t->t.granularity()!=Granularity.WORD))return List.of();
        String currency=declaredCurrency(page.fields());
        if(currency==null)return List.of();
        Field anchor=anchor(page.fields(),receipt,currency);
        if(anchor==null||anchor.tokenIndices().isEmpty()||anchor.requiresReview()&&anchor.association().equals("currency_context"))return List.of();
        Amount expected=money(anchor.value(),currency);
        if(expected==null||expected.number().signum()<=0)return List.of();
        // An explicitly marked unique summary can corroborate the unit of
        // unmarked item candidates when the standalone currency field is absent.
        // A conflicting explicit item code is still rejected.
        String itemCurrency=currency.isEmpty()&&expected.unit().length()==3?expected.unit():currency;

        var words=IntStream.range(0,source.size()).mapToObj(i->{
            var t=source.get(i);Box b=evidence.analysisBoxes().isEmpty()?t.sourceBox():evidence.analysisBoxes().get(i);
            return new Word(t.rawText(),t.confidence(),b,0,0,0,i,t.confidenceScope(),t.granularity());
        }).toList();
        double h=OcrDocumentAnalyzer.medianHeight(words);
        words=OcrDocumentAnalyzer.alignReceipt(words,h);
        final var geometry=words;
        if(anchor.tokenIndices().stream().anyMatch(i->i<0||i>=geometry.size()))return List.of();
        double end=anchor.tokenIndices().stream().mapToDouble(i->geometry.get(i).box().y()).min().orElseThrow();
        Set<Integer> fieldTokens=new HashSet<>();
        for(var f:page.fields())fieldTokens.addAll(f.tokenIndices());

        var groups=new ArrayList<Group>();
        var current=new ArrayList<Row>();
        double lastY=0;
        for(var ids:GeometricLayoutEngine.lines(IntStream.range(0,words.size()).boxed().toList(),words)){
            if(Thread.currentThread().isInterrupted())return List.of();
            double y=box(ids,geometry).y();
            if(y>=end-h*.5)break;
            Row candidate=ids.stream().anyMatch(fieldTokens::contains)?null:row(ids,geometry,h,itemCurrency);
            if(candidate==null||(!current.isEmpty()&&
                    (y-lastY>4*h||!aligned(current.get(0),candidate,h)))){
                if(current.size()>=2)groups.add(new Group(List.copyOf(current),lastY));
                current.clear();
            }
            if(candidate!=null){current.add(candidate);lastY=y;}
        }
        if(current.size()>=2)groups.add(new Group(List.copyOf(current),lastY));

        // Require a unique matching group near the observed financial summary.
        // An unrelated or ambiguous row breaks the run. Never pick a subset to force a sum.
        var matches=groups.stream().filter(g->end-g.lastY()<=6*h&&reconciles(g,expected)).toList();
        if(matches.size()!=1)return List.of();
        var group=matches.get(0);
        var ids=new ArrayList<Integer>(anchor.tokenIndices());
        group.rows().forEach(r->ids.addAll(r.amount()));
        var validation=new Validation("SPATIAL_ITEMS_VS_"+anchor.key().toUpperCase(Locale.ROOT),
                ValidationStatus.PASSED,"Observed aligned amounts sum to observed "+anchor.key()+"; association requires review",
                ids.stream().distinct().toList());
        var records=new ArrayList<OcrSemanticRecords.Record>();
        for(var row:group.rows()){
            Map<String,OcrSemanticRecords.Value> values=new LinkedHashMap<>();
            values.put("description",value(row.description(),geometry,source));
            values.put("amount",value(row.amount(),geometry,source));
            records.add(new OcrSemanticRecords.Record(receipt?OcrSemanticRecords.Kind.RECEIPT_LINE:OcrSemanticRecords.Kind.INVOICE_LINE,
                    -1,records.size(),values,true,records.isEmpty()?List.of(validation):List.of()));
        }
        return List.copyOf(records);
    }

    /** Reconcile existing grid and fallback records against explicit summary evidence.
     * Do not claim completeness when no unique compatible anchor exists. */
    static void validateObservedRecords(Page page,List<Validation> validations){
        boolean receipt=Set.of(Type.RECEIPT,Type.MEDICAL_RECEIPT).contains(page.classification().type());
        if(!receipt&&page.classification().type()!=Type.INVOICE)return;
        String declared=declaredCurrency(page.fields());
        if(declared==null)return;
        Field anchor=anchor(page.fields(),receipt,declared);
        if(anchor==null)return;
        Amount expected=money(anchor.value(),declared);
        if(expected==null)return;
        String itemCurrency=declared.isEmpty()&&expected.unit().length()==3?expected.unit():declared;
        var kind=receipt?OcrSemanticRecords.Kind.RECEIPT_LINE:OcrSemanticRecords.Kind.INVOICE_LINE;
        var records=page.records().stream().filter(r->r.kind()==kind).toList();
        if(records.isEmpty())return;
        if(records.stream().map(OcrSemanticRecords.Record::tableIndex).distinct().count()!=1)return;
        BigDecimal sum=BigDecimal.ZERO;
        var ids=new ArrayList<Integer>(anchor.tokenIndices());
        Set<Integer> used=new HashSet<>();
        for(var record:records){
            var value=record.values().get("amount");
            if(value==null||value.tokenIndices().isEmpty()||value.tokenIndices().stream().anyMatch(used::contains))return;
            used.addAll(value.tokenIndices());
            Amount amount=money(value.text(),itemCurrency);
            if(amount==null||!amount.unit().equals(expected.unit()))return;
            sum=sum.add(amount.number());ids.addAll(value.tokenIndices());
        }
        boolean equal=sum.compareTo(expected.number())==0;
        validations.add(new Validation("ITEM_SUM_VS_"+anchor.key().toUpperCase(Locale.ROOT),
                equal?ValidationStatus.PASSED:ValidationStatus.UNVERIFIED,
                equal?"Observed line-item amounts equal observed "+anchor.key()+"; completeness is not independently verified":
                        "Observed line-item amounts differ from "+anchor.key()+"; check adjustments or missing rows",
                ids.stream().distinct().toList()));
    }

    private static boolean aligned(Row a,Row b,double h){
        return Math.abs(a.descriptionBox().x()-b.descriptionBox().x())<=2*h&&
                Math.abs(right(a.amountBox())-right(b.amountBox()))<=1.6*h;
    }

    private static boolean reconciles(Group group,Amount expected){
        BigDecimal sum=BigDecimal.ZERO;
        for(var row:group.rows()){
            if(!row.money().unit().equals(expected.unit()))return false;
            sum=sum.add(row.money().number());
        }
        return sum.compareTo(expected.number())==0;
    }

    private static Field anchor(List<Field> fields,boolean receipt,String currency){
        for(String key:List.of("subtotal","total","amount_paid")){
            var candidates=fields.stream().filter(f->f.key().equals(key)).toList();
            if(candidates.size()>1)return null;
            if(candidates.isEmpty())continue;
            if(!ANCHORS.contains(key)||(!receipt&&key.equals("amount_paid")))return null;
            if(!key.equals("subtotal")){
                // In the absence of a subtotal, an explicit nonzero adjustment
                // makes a direct item sum ambiguous.
                for(var field:fields)if(ADJUSTMENTS.contains(field.key())){
                    Amount a=money(field.value(),currency);
                    if(a==null||a.number().signum()!=0)return null;
                }
            }
            return candidates.get(0);
        }
        return null;
    }

    /** Empty string = no declared currency; null = conflicting or invalid declaration. */
    private static String declaredCurrency(List<Field> fields){
        var codes=fields.stream().filter(f->f.key().equals("payment_currency"))
                .map(f->f.value().strip()).distinct().toList();
        if(codes.isEmpty())return "";
        if(codes.size()!=1)return null;
        try{return Currency.getInstance(codes.get(0)).getCurrencyCode();}
        catch(IllegalArgumentException e){return null;}
    }

    private static Amount money(String raw,String declared){
        var m=MONEY.matcher(raw.strip());
        if(!m.matches())return null;
        String code=m.group(1)==null?"":m.group(1).strip(),symbol=m.group(2)==null?"":m.group(2);
        if(!code.isEmpty())try{Currency.getInstance(code);}catch(IllegalArgumentException e){return null;}
        if(!declared.isEmpty()&&!code.isEmpty()&&!declared.equals(code))return null;
        String unit=code.isEmpty()?declared:code;
        if(!symbol.isEmpty()&&!unit.isEmpty()){
            boolean compatible=switch(symbol){
                case "$" -> Set.of("USD","AUD","NZD","CAD","SGD","HKD").contains(unit);
                case "£" -> unit.equals("GBP");
                case "€" -> unit.equals("EUR");
                case "₹" -> unit.equals("INR");
                default -> false;
            };
            if(!compatible)return null;
        }
        if(unit.isEmpty())unit=symbol;
        BigDecimal numeric=new BigDecimal(m.group(3).replace(",",""));
        if(unit.length()==3){
            int digits=Currency.getInstance(unit).getDefaultFractionDigits();
            if(digits>=0&&numeric.stripTrailingZeros().scale()>digits)return null;
        }
        return new Amount(numeric,unit);
    }

    private static Row row(List<Integer> ids,List<Word> words,double h,String currency){
        if(ids.size()<2||ids.size()>80)return null;
        // Last numeric token can have an adjacent currency code/symbol.
        int split=ids.size()-1;
        String tail=words.get(ids.get(split)).text();
        if(!tail.matches(".*[0-9].*"))return null;
        if(split>1){
            var prefix=words.get(ids.get(split-1));
            var number=words.get(ids.get(split));
            if(prefix.text().matches("[A-Z]{3}|[$£€₹]")&&number.box().x()-right(prefix.box())<=h*.8){
                String proposed=prefix.text()+" "+tail;
                if(money(proposed,currency)!=null){split--;tail=proposed;}
                else if(prefix.text().matches("[$£€₹]")||isCurrency(prefix.text()))return null;
            }
        }
        Amount amount=money(tail,currency);
        if(amount==null)return null;
        // Without any observed currency declaration or marker, require a decimal.
        if(amount.unit().isEmpty()&&!tail.contains("."))return null;
        var description=List.copyOf(ids.subList(0,split));
        var prices=List.copyOf(ids.subList(split,ids.size()));
        String label=text(description,words).strip();
        if(!label.matches(".*\\p{L}.*")||label.contains(":")||SUMMARY.matcher(label).find()||
                description.stream().map(i->words.get(i).text()).anyMatch(t->money(t,currency)!=null))return null;
        Box left=box(description,words),right=box(prices,words);
        if(right.x()-right(left)<h*.8)return null;
        return new Row(description,prices,left,right,amount);
    }

    private static boolean isCurrency(String text){
        try{Currency.getInstance(text);return true;}catch(IllegalArgumentException e){return false;}
    }

    private static OcrSemanticRecords.Value value(List<Integer> ids,List<Word> words,List<OcrEvidence.Field> source){
        return new OcrSemanticRecords.Value(text(ids,words),bounds(ids.stream().map(i->source.get(i).sourceBox()).toList()),ids);
    }
    private static String text(List<Integer> ids,List<Word> words){
        return String.join(" ",ids.stream().map(i->words.get(i).text()).toList());
    }
    private static Box box(List<Integer> ids,List<Word> words){
        return bounds(ids.stream().map(i->words.get(i).box()).toList());
    }
    private static Box bounds(List<Box> boxes){
        double x=Double.POSITIVE_INFINITY,y=x,r=-x,b=-x;
        for(Box box:boxes){x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,right(box));b=Math.max(b,box.y()+box.height());}
        return new Box(x,y,r-x,b-y);
    }
    private static double right(Box box){return box.x()+box.width();}
}
