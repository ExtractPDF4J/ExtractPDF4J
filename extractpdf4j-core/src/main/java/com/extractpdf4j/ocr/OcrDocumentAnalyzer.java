package com.extractpdf4j.ocr;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static com.extractpdf4j.ocr.OcrDocument.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/**
 * Conservative template-independent baseline for document classification, field discovery and
 * validation. Uses only observed text and positions; it is not a trained semantic model.
 */
public final class OcrDocumentAnalyzer {
    private final Map<String,String> aliases;
    private final Pattern knownLabel;
    private final Pattern explicitLabel;
    private static final Pattern GENERIC = Pattern.compile("^([\\p{L}][\\p{L}\\p{M}\\p{N} ._()/&'-]{0,59}?)\\s*:\\s*(.*)$");
    private static final Pattern MONEY = Pattern.compile("(?:(?:NZD|AUD|USD|GBP|EUR|INR)\\s*)?[$£€₹]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{2})?)");
    private record Line(List<Integer> ids, Box box, String text) {}
    private record Label(String text,String key,String value,boolean approximate) {Label(String text,String key,String value){this(text,key,value,false);}}

    public OcrDocumentAnalyzer() { this(Map.of()); }
    /** Custom labels map to canonical keys without replacing the original label or value. */
    public OcrDocumentAnalyzer(Map<String,String> additionalAliases) {
        Map<String,String> map = new LinkedHashMap<>();
        add(map,"passport_number","passport no","passport number","passport no.","document number");
        add(map,"surname","surname","family name","last name");
        add(map,"given_names","given name","given names","first name","forenames");
        add(map,"nationality","nationality","citizenship");
        add(map,"date_of_birth","date of birth","dob","birth date");
        add(map,"sex","sex","gender");
        add(map,"place_of_birth","place of birth");
        add(map,"place_of_issue","place of issue");
        add(map,"date_of_issue","date of issue","issue date");
        add(map,"date_of_expiry","date of expiry","expiry date","expiration date");
        add(map,"identity_number","identity number","identity card number","id number");
        add(map,"licence_number","licence number","license number","driver licence number");
        add(map,"patient_name","patient name","name of patient","patient");
        add(map,"provider","doctor","practitioner","healthcare provider","provider name","physician","provider");
        add(map,"provider_number","provider number","provider id");
        add(map,"consultation_date","consultation date","service date","visit date");
        add(map,"diagnosis","diagnosis","clinical diagnosis");
        add(map,"medication","medication","medicine","drug");
        add(map,"dosage","dosage","dose","strength");
        add(map,"frequency","frequency","instructions","directions");
        add(map,"claim_number","claim number","claim no","claim id");
        add(map,"policy_number","policy number","policy no","policy id");
        add(map,"invoice_number","invoice number","invoice no","invoice #");
        add(map,"invoice_date","invoice date");
        add(map,"transaction_date","transaction date");
        add(map,"reference_number","reference number","reference no","reference id");
        add(map,"organisation","organisation name","organization name","merchant name","supplier name");
        add(map,"receipt_number","receipt number","receipt no","receipt id","receipt #");
        add(map,"customer_name","customer name","customer","bill to","client name");
        add(map,"account_number","account number","account no");
        add(map,"billing_period","billing period");
        add(map,"subtotal","subtotal","sub total","net amount");
        add(map,"tax","tax","gst","vat","sales tax");
        add(map,"total","grand total","invoice total","total amount","total charge","total");
        add(map,"amount_paid","total paid","amount paid","amount received","payment total");
        add(map,"amount_due","amount due","balance due","outstanding balance","total due");
        add(map,"address","address","residential address");
        add(map,"date","date","fecha","तारीख","তারিখ");
        add(map,"patient_name","nombre del paciente","nom du patient","patientenname","रोगी का नाम","मरीज का नाम","রোগীর নাম");
        add(map,"provider","médico","médecin","arzt","चिकित्सक","ডাক্তার");
        add(map,"date_of_birth","fecha de nacimiento","date de naissance","geburtsdatum","जन्म तिथि","জন্ম তারিখ");
        add(map,"surname","apellido","nom de famille","nachname","उपनाम","পদবি");
        add(map,"given_names","nombre","prénom","vorname","दिया गया नाम");
        add(map,"passport_number","número de pasaporte","numéro de passeport","पासपोर्ट संख्या","পাসপোর্ট নম্বর");
        add(map,"nationality","nacionalidad","nationalité","राष्ट्रीयता","জাতীয়তা");
        add(map,"total","importe total","montant total","कुल राशि","মোট");
        add(map,"amount_paid","importe pagado","montant payé","भुगतान राशि");
        add(map,"discount","discount","rebate");add(map,"shipping","shipping","delivery charge","freight");
        add(map,"route","route","administration route");add(map,"duration","duration","treatment duration");
        add(map,"strength","drug strength");add(map,"instructions","patient instructions");
        add(map,"insurance_provider","insurer","insurance company");add(map,"claim_amount","claimed amount","claim amount");
        add(map,"provider_number","provider number","provider id","practitioner registration");
        add(map,"medical_record_number","medical record number","mrn","patient id");
        add(map,"specimen","specimen","sample type");add(map,"collection_date","collection date","specimen date");
        add(map,"patient_name","اسم المريض","患者姓名","रोगी का नाम","রোগীর নাম");
        add(map,"date_of_birth","تاريخ الميلاد","出生日期","जन्म दिनांक");
        add(map,"passport_number","رقم جواز السفر","护照号码","पासपोर्ट नंबर");
        add(map,"identity_number","national id number","personal identification number","رقم الهوية","身份证号码");
        add(map,"licence_number","driving licence number","driving license number","licence no","license no");
        add(map,"patient_identifier","nhi number","national health index","medicare number","health identifier");
        add(map,"facility","hospital","clinic","facility name","hospital name","clinic name");
        add(map,"admission_date","admission date","date admitted");
        add(map,"discharge_date","discharge date","date discharged");
        add(map,"member_number","member number","membership number","insured member number");
        add(map,"insured_name","insured name","policyholder","policy holder");
        add(map,"claim_date","claim date","date of claim");add(map,"benefit_amount","benefit amount","approved benefit","insurer payment","insurance paid");
        add(map,"patient_contribution","patient contribution","patient responsibility","copay","co-pay","co payment","co-payment","out of pocket");
        add(map,"deductible","deductible","excess amount","insurance excess");
        add(map,"eligible_amount","eligible amount","covered amount","approved charge");
        add(map,"service_code","service code","procedure code","item code","medicare item number");
        add(map,"provider_registration","registration number","medical registration number");
        add(map,"referral_number","referral number","referral id");
        add(map,"specimen_identifier","specimen id","accession number","sample id");
        add(map,"collection_time","collection time","specimen collection time");
        add(map,"payment_currency","currency","payment currency","billing currency");
        add(map,"payment_method","payment method","method of payment","payment type");
        add(map,"tax_period","tax period","tax year","financial year");
        add(map,"termination_clause","termination clause");add(map,"confidentiality_clause","confidentiality clause");
        add(map,"liability_clause","limitation of liability","liability clause");
        add(map,"dispute_resolution","dispute resolution","arbitration clause");
        add(map,"tax_identifier","tax file number","tax identification number","ird number","gst number","abn","vat number");
        add(map,"bank_identifier","iban");add(map,"swift_code","swift code","bic");
        add(map,"contract_number","contract number","agreement number");add(map,"effective_date","effective date","commencement date");
        add(map,"termination_date","termination date","end date");add(map,"governing_law","governing law","jurisdiction");
        add(map,"party_a","party a","first party");add(map,"party_b","party b","second party");
        add(map,"issuer","issuing authority","issued by");add(map,"licence_class","licence class","license class");
        add(map,"invoice_number","número de factura","numéro de facture","rechnungsnummer","رقم الفاتورة");
        add(map,"receipt_number","número de recibo","numéro de reçu","quittungsnummer","رقم الإيصال");
        add(map,"total","المجموع","الإجمالي","合计");add(map,"tax","ضريبة","增值税");
        additionalAliases.forEach((label,key)-> {
            if (label==null || label.isBlank() || key==null || key.isBlank()) throw new IllegalArgumentException("Blank field alias");
            map.put(label.strip().toLowerCase(Locale.ROOT),key);
        });
        aliases=Map.copyOf(map);
        String alternatives=map.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote).collect(Collectors.joining("|"));
        explicitLabel=Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}])("+alternatives+")\\s*:",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
        knownLabel=Pattern.compile("^("+alternatives+")(?=\\s|:|$)\\s*:?\\s*(.*)$", Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    }
    private static void add(Map<String,String> m,String key,String... labels) {
        for(String label:labels)m.put(label,key);
    }

    private static final class DefaultAliases {static final Map<String,String> VALUES=new OcrDocumentAnalyzer().aliases;}
    /** Exact built-in label mapping only; no visual folding, approximate alias or inferred value. */
    public static boolean exactDefaultAlias(String label,String key){
        return label!=null&&key!=null&&key.equals(DefaultAliases.VALUES.get(label.strip().toLowerCase(Locale.ROOT)));
    }

    /** Canonical role for an exact observed label; never a fuzzy OCR repair. */
    public static Optional<String> canonicalDefaultAlias(String label){
        return label==null?Optional.empty():Optional.ofNullable(DefaultAliases.VALUES.get(label.strip().toLowerCase(Locale.ROOT)));
    }

    public Page analyze(OcrEvidence original) {
        List<OcrEvidence.Field> source=original.fields();
        List<Word> observed=IntStream.range(0,source.size()).mapToObj(i->{
            var f=source.get(i);
            Box box=original.analysisBoxes().isEmpty()?f.sourceBox():original.analysisBoxes().get(i);
            return new Word(f.rawText(),f.confidence(),box,0,0,0,0,f.confidenceScope(),f.granularity());
        }).toList();
        double height=medianHeight(observed);
        boolean receipt=observed.stream().anyMatch(w->w.text().matches("(?i).*\\breceipt\\b.*"));
        List<Word> words=receipt ? alignReceipt(observed,height) : observed;
        boolean handwriting=original.engine().equals("trocr")&&words.stream().allMatch(w->w.granularity()==Granularity.LINE);
        // Provider lines are already ordered in upright orientation, while their
        // evidence boxes are in source coordinates. Do not join arbitrary rotated
        // lines or infer a spatial value in a different coordinate frame.
        List<Line> sourceLines=handwriting?IntStream.range(0,words.size()).mapToObj(i->
            new Line(List.of(i),words.get(i).box(),words.get(i).text())).toList():lines(words,height);
        List<Line> lines=sourceLines.stream().flatMap(l->splitInlineLabels(l,words).stream()).toList();
        // Suppress form-like aligned grids, not actual tabular cells. Original tokens remain in evidence.
        Set<OcrLayout.Grid> rejected=new HashSet<>();
        for(var grid:original.layout().tables()) {
            if(grid.kind()!=OcrLayout.Kind.BORDERLESS_TABLE || grid.columns()!=2) continue;
            long labels=grid.cells().stream().filter(c->c.column()==0).filter(c->{
                var l=label(c.text().strip());return l!=null && (l.value().isBlank() || c.text().contains(":"));
            }).count();
            if(labels>=2 && labels*2>=grid.rows())rejected.add(grid);
        }
        List<OcrLayout.Grid> tables=original.layout().tables().stream().filter(t->!rejected.contains(t)).toList();
        List<OcrLayout.Block> blocks=original.layout().blocks().stream().map(b->rejected.stream().anyMatch(t->t.box().equals(b.box()))
                ?new OcrLayout.Block(OcrLayout.Kind.TEXT,b.box(),b.text(),b.tokenIndices(),b.readingOrder()):b).toList();
        List<String> warnings=new ArrayList<>(original.warnings());
        if(!rejected.isEmpty())warnings.add("Form-like borderless grid retained as text, not a table");
        OcrLayout.Grid inferred=null;
        if(receipt && !handwriting && tables.isEmpty()) {
            var analysis=words.stream().map(Word::box).toList();
            // Exclude long line-art artifacts only from the grid hypothesis.
            var gridLines=lines.stream().map(l->{
                var ids=l.ids().stream().filter(i->{
                    Word w=words.get(i);
                    return w.box().width()<height*2 || !w.text().matches("[|—–_=-]+");
                }).toList();
                return ids.isEmpty()?null:line(ids,words,analysis);
            }).filter(Objects::nonNull).toList();
            var recovered=receiptGrid(gridLines,source,height);
            if(recovered!=null) {
                inferred=recovered;
                tables=List.of(recovered);
                warnings.add("Receipt rows inferred from aligned tokens, verify against source");
            }
        }
        final var retained=tables;
        var evidence=new OcrEvidence(original.page(),original.dpi(),original.engine(),source,
                tables.stream().map(OcrLayout.Grid::box).toList(),warnings,new OcrLayout(blocks,tables,original.layout().warnings(),retainedNested(retained,original.layout().nestedTables())),original.analysisBoxes());
        List<Field> fields=new ArrayList<>();
        double contentWidth=words.isEmpty()?0:bounds(IntStream.range(0,words.size()).boxed().toList(),
                words.stream().map(Word::box).toList()).width();
        Set<Integer> consumed=new HashSet<>();
        Set<Integer> tableTokens=tables.stream().flatMap(t->t.cells().stream()).flatMap(c->c.tokenIndices().stream()).collect(Collectors.toSet());
        for(int i=0;i<lines.size();i++) {
            Line line=lines.get(i);
            if(line.ids().stream().anyMatch(consumed::contains) || line.ids().stream().anyMatch(tableTokens::contains))continue;
            Label label=label(line.text());
            if(label==null)continue;
            if(!label.value().isBlank()) {
                fields.add(field(label,label.value(),line.ids(),"inline",source,!line.text().contains(":")));
                continue;
            }
            // Handwriting has no independent word geometry and may be rotated.
            // Inline observed values remain review-required; cross-line guesses are not emitted.
            if(handwriting)continue;
            // Prefer an unambiguous same-row value before looking below.
            // A value can start slightly higher than its label after recognition.
            List<Line> sameRow=new ArrayList<>(),below=new ArrayList<>();
            int first=i;
            while(first>0&&line.box().y()-lines.get(first-1).box().y()<=height*2)first--;
            for(int j=first;j<lines.size();j++) {
                if(j==i)continue;
                Line candidate=lines.get(j);Box a=line.box(),b=candidate.box();
                if(b.y()-a.y()>height*3)break;
                if(candidate.ids().stream().anyMatch(consumed::contains)||candidate.ids().stream().anyMatch(tableTokens::contains)||label(candidate.text())!=null)continue;
                double centerDifference=Math.abs((a.y()+a.height()/2)-(b.y()+b.height()/2));
                double verticalOverlap=Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y());
                boolean aligned=centerDifference<=height*.65&&verticalOverlap>=Math.min(a.height(),b.height())*.35;
                // Explicit delimiters permit wider form fields such as payment totals;
                // an unlabelled phrase retains the previous tighter distance limit.
                double gapLimit=height*(line.text().endsWith(":")?30:15);
                boolean rtl=OcrTextOrder.rtl(line.text());
                double gap=rtl?a.x()-b.x()-b.width():b.x()-a.x()-a.width();
                boolean distant=gap>gapLimit;
                if(aligned&&distant&&line.text().endsWith(":")&&supportsDistantValue(label.key(),candidate.text())&&
                        !interveningLabel(lines,first,line,candidate,height,rtl)){
                    gapLimit=Math.max(gapLimit,contentWidth*.95);
                }
                if(aligned&&gap>=0&&gap<=gapLimit)sameRow.add(candidate);
                else if(b.y()>=a.y()+a.height()*.65&&b.y()-a.y()-a.height()<=height*1.6
                        &&Math.abs(b.x()-a.x())<=height*1.5)below.add(candidate);
            }
            List<Line> candidates=sameRow.isEmpty()?below:sameRow;
            if(candidates.size()==1) {
                Line candidate=candidates.get(0);
                var ids=new ArrayList<>(line.ids());ids.addAll(candidate.ids());
                fields.add(field(label,candidate.text(),ids,"spatial",source,true));
                consumed.addAll(ids);
            }
        }
        List<Validation> validations=new ArrayList<>();
        NumericFieldRecovery.apply(fields,original,validations);
        if(receipt) normalizeBalance(fields,validations);
        validateMrz(words, source, fields, validations);
        reconcile(fields,validations);
        if(inferred!=null) checkReceipt(inferred,fields,validations);
        OcrDomainValidation.validate(fields,validations);
        validateDates(fields,validations);
        for(Field f:fields)if(f.key().equals("bank_identifier")){
            String iban=f.value().replaceAll("\\s+","").toUpperCase(Locale.ROOT);
            boolean valid=OcrEntityExtractor.ibanChecksum(iban);
            validations.add(new Validation("IBAN_CHECKSUM",valid?ValidationStatus.PASSED:ValidationStatus.FAILED,
                    valid?"Observed IBAN checksum agrees; bank account existence is not verified":"Observed IBAN checksum mismatch; verify source",f.tokenIndices()));
        }
        String rawText=readingText(evidence,words);
        Classification classification=classify(rawText,fields,validations);
        // A provider heading is an observed but unlabelled candidate. Do not
        // invent a provider from general prose or override an explicit field.
        if(classification.type()==Type.MEDICAL_RECEIPT&&fields.stream().noneMatch(f->Set.of("provider","facility").contains(f.key()))){
            var headings=lines.stream().limit(4).filter(l->l.text().matches("(?i).*\\b(?:clinic|hospital|medical cent(?:re|er)|health cent(?:re|er)|medical practice)$"))
                    .filter(l->l.ids().size()>1&&label(l.text())==null).toList();
            if(headings.size()==1){
                var heading=headings.get(0);
                fields.add(field(new Label("","provider",""),heading.text(),heading.ids(),"heading_candidate",source,true));
            }
        }
        if(inferred==null){
            var provisional=new Page(original.page(),classification,rawText,fields,validations,evidence);
            OcrSpatialLineItems.validateObservedRecords(provisional,validations);
        }
        // Failed/unverified relationships mark affected fields as well as the page.
        Set<Integer> reviewTokens=validations.stream().filter(v->v.status()!=ValidationStatus.PASSED)
                .flatMap(v->v.tokenIndices().stream()).collect(Collectors.toSet());
        fields=fields.stream().map(f->f.tokenIndices().stream().anyMatch(reviewTokens::contains)&&!f.requiresReview()
                ?new Field(f.key(),f.label(),f.value(),f.sourceBox(),f.tokenIndices(),f.minimumOcrConfidence(),true,f.association()):f).toList();
        return new Page(original.page(),classification,rawText,fields,validations,evidence);
    }

    /** Preserve only nested grids reachable through a unique retained owner.
     * Deep topology remains a proposal; no child creates another primary table. */
    private static List<OcrLayout.NestedGrid> retainedNested(List<OcrLayout.Grid> primary,List<OcrLayout.NestedGrid> candidates){
        var reachable=new ArrayList<>(primary);var result=new ArrayList<OcrLayout.NestedGrid>();
        for(int depth=0;depth<3;depth++){
            var level=new ArrayList<OcrLayout.Grid>();
            for(var n:candidates)if(!result.contains(n)&&reachable.stream().flatMap(t->t.box().equals(n.parentTable())?t.cells().stream():java.util.stream.Stream.empty())
                    .filter(c->c.box().equals(n.parentCell())&&c.tokenIndices().containsAll(n.grid().cells().stream().flatMap(z->z.tokenIndices().stream()).toList())).count()==1){
                if(reachable.stream().anyMatch(t->t.box().equals(n.grid().box())))continue;
                result.add(n);level.add(n.grid());
            }
            if(level.isEmpty())break;reachable.addAll(level);
        }
        return List.copyOf(result);
    }

    // Widen the search only for explicit labels with independently
    // recognizable value syntax. Arbitrary prose is not a distant value.
    private boolean supportsDistantValue(String key,String value){
        if(!aliases.containsValue(key))return false;
        if(key.equals("payment_currency")){
            try{Currency.getInstance(value.strip().toUpperCase(Locale.ROOT));return true;}
            catch(IllegalArgumentException e){return false;}
        }
        if(DATE_KEYS.contains(key))return value.matches("[0-9]{1,4}[-./][0-9]{1,2}[-./][0-9]{1,4}");
        if(Set.of("total","subtotal","tax","amount_paid","amount_due","discount","shipping",
                "claim_amount","benefit_amount","eligible_amount","patient_contribution","deductible").contains(key))
            return OcrDomainValidation.validAmountSyntax(value);
        if(key.endsWith("_number")||key.endsWith("_identifier"))
            return value.length()<=80&&value.matches("(?=.*[0-9])[A-Za-z0-9-]+");
        if(key.equals("payment_method"))return value.matches("(?i)cash|card|credit card|debit card|transfer|bank transfer|eftpos|cheque|check");
        return false;
    }

    private boolean interveningLabel(List<Line> lines,int first,Line from,Line to,double h,boolean rtl){
        double left=rtl?to.box().x()+to.box().width():from.box().x()+from.box().width();
        double right=rtl?from.box().x():to.box().x();
        double center=from.box().y()+from.box().height()/2;
        for(int i=first;i<lines.size();i++){
            Line l=lines.get(i);
            if(l.box().y()-from.box().y()>2*h)break;
            if(l!=from&&l!=to&&l.box().x()>=left&&l.box().x()<right&&
                    Math.abs(l.box().y()+l.box().height()/2-center)<=h*.7&&label(l.text())!=null)return true;
        }
        return false;
    }

    // Estimate residual skew from nearby word pairs. Use only a consistent
    // majority and keep the original boxes for all returned evidence.
    static List<Word> alignReceipt(List<Word> words,double h) {
        if(words.stream().anyMatch(w->w.granularity()!=Granularity.WORD))return words;
        List<Double> slopes=new ArrayList<>();
        for(int i=0;i<words.size();i++) {
            Box a=words.get(i).box();
            for(int j=i+1;j<Math.min(words.size(),i+5);j++) {
                Box b=words.get(j).box();
                double gap=b.x()-a.x()-a.width();
                double dx=gap+(a.width()+b.width())/2;
                if(gap<0 || gap>h || dx<h*2 || Math.min(a.height(),b.height())<h*.5)continue;
                double slope=(b.y()-a.y()+(b.height()-a.height())/2)/dx;
                if(Math.abs(slope)<=.22)slopes.add(slope);
            }
        }
        if(slopes.size()<5)return words;
        Collections.sort(slopes);
        double slope=slopes.get(slopes.size()/2);
        if(Math.abs(slope)<.025 || slopes.stream().filter(v->Math.abs(v-slope)<.045).count()*3<slopes.size()*2)return words;
        return words.stream().map(w->{
            Box b=w.box();
            Box aligned=new Box(b.x(),b.y()-slope*(b.x()+b.width()/2),b.width(),b.height());
            return new Word(w.text(),w.confidence(),aligned,w.block(),w.paragraph(),w.line(),w.index(),w.confidenceScope(),w.granularity());
        }).toList();
    }

    private static final Pattern ITEM_PRICE=Pattern.compile("(?:[A-Z]{3}\\s+)?[$£€₹]?[0-9]+(?:,[0-9]{3})*\\.[0-9]{2}");

    private OcrLayout.Grid receiptGrid(List<Line> lines,List<OcrEvidence.Field> source,double h) {
        var boxes=source.stream().map(OcrEvidence.Field::sourceBox).toList();
        List<OcrLayout.Cell> cells=new ArrayList<>();
        List<Integer> ids=new ArrayList<>();
        double left=0,right=0,last=0;
        for(int i=0;i<lines.size();) {
            Line start=lines.get(i++);
            List<Line> row=new ArrayList<>(List.of(start));
            while(i<lines.size() && lines.get(i).box().y()-start.box().y()<h*.75)row.add(lines.get(i++));
            if(row.size()!=2) {
                if(!cells.isEmpty())break;
                continue;
            }
            row.sort(Comparator.comparingDouble(l->l.box().x()));
            Line a=row.get(0), b=row.get(1);
            double edge=b.box().x()+b.box().width();
            if(cells.isEmpty()) {
                if(!OcrSemanticRecords.normalize(a.text()).matches("description|item|service|procedure") ||
                        !OcrSemanticRecords.normalize(b.text()).matches("amount|charge|line total"))continue;
                left=a.box().x();
                right=edge;
            } else if(start.box().y()-last>5*h || Math.abs(a.box().x()-left)>2*h ||
                    Math.abs(edge-right)>2*h || label(a.text())!=null ||
                    !a.text().matches(".*\\p{L}.*") || !ITEM_PRICE.matcher(b.text()).matches())break;
            last=start.box().y();
            for(Line l:row) {
                ids.addAll(l.ids());
                cells.add(new OcrLayout.Cell(cells.size()/2,cells.size()%2,1,1,bounds(l.ids(),boxes),l.text(),l.ids()));
            }
        }
        return cells.size()>4000 || cells.size()<6?null:new OcrLayout.Grid(OcrLayout.Kind.BORDERLESS_TABLE,bounds(ids,boxes),
                cells.size()/2,2,cells,List.of("Inferred receipt rows"));
    }

    // Correct only an invalid currency code backed by two independent labels.
    // Raw tokens remain in evidence and the normalized field requires review.
    private static void normalizeBalance(List<Field> fields,List<Validation> validations) {
        var codes=fields.stream().filter(f->f.key().equals("payment_currency")).toList();
        var paid=fields.stream().filter(f->f.key().equals("amount_paid")).toList();
        if(codes.size()!=1||paid.size()!=1)return;
        String code=codes.get(0).value();
        if(!code.matches("[A-Z]{3}")||!paid.get(0).value().startsWith(code+" ")||
                !MONEY.matcher(paid.get(0).value()).matches())return;
        try {Currency.getInstance(code);}catch(IllegalArgumentException invalidDeclaration){return;}
        for(int i=0;i<fields.size();i++) {
            Field f=fields.get(i);
            if(!f.key().equals("amount_due")||!f.value().matches("[a-zA-Z0-9]{3} [0-9]+[.][0-9]{2}"))continue;
            String observed=f.value().substring(0,3).toUpperCase(Locale.ROOT);
            if(IntStream.range(0,3).filter(j->observed.charAt(j)!=code.charAt(j)).count()!=1)continue;
            try {Currency.getInstance(observed);continue;}catch(IllegalArgumentException invalidCode) {
                var ids=new ArrayList<>(f.tokenIndices());
                ids.addAll(codes.get(0).tokenIndices());
                ids.addAll(paid.get(0).tokenIndices());
                fields.set(i,new Field(f.key(),f.label(),code+f.value().substring(3),f.sourceBox(),
                        f.tokenIndices(),f.minimumOcrConfidence(),true,"currency_context"));
                validations.add(new Validation("CURRENCY_CONTEXT",ValidationStatus.UNVERIFIED,
                        "Verify normalized currency against original OCR tokens",ids));
            }
        }
    }

    private static void checkReceipt(OcrLayout.Grid grid,List<Field> fields,List<Validation> validations) {
        var paid=fields.stream().filter(f->f.key().equals("amount_paid")).toList();
        if(paid.size()!=1) {
            validations.add(new Validation("RECEIPT_ITEMS_VS_PAID",ValidationStatus.UNVERIFIED,
                    "No unique paid amount for comparison",grid.cells().stream().flatMap(c->c.tokenIndices().stream()).toList()));
            return;
        }
        var ids=new ArrayList<>(paid.get(0).tokenIndices());
        var total=java.math.BigDecimal.ZERO;
        String currency=null;
        for(var cell:grid.cells())if(cell.row()>0 && cell.column()==1) {
            var m=MONEY.matcher(cell.text());
            if(!m.matches())return;
            String prefix=cell.text().substring(0,m.start(1)).strip();
            if(currency!=null && !currency.equals(prefix))return;
            currency=prefix;
            total=total.add(new java.math.BigDecimal(m.group(1).replace(",","")));
            ids.addAll(cell.tokenIndices());
        }
        String value=paid.get(0).value();
        var m=MONEY.matcher(value);
        if(!m.matches())return;
        String prefix=value.substring(0,m.start(1)).strip();
        if(!prefix.equals(currency)) {
            var declared=fields.stream().filter(f->f.key().equals("payment_currency")).toList();
            if(!"".equals(currency)||declared.size()!=1||!declared.get(0).value().equals(prefix))return;
            ids.addAll(declared.get(0).tokenIndices());
        }
        boolean equal=total.compareTo(new java.math.BigDecimal(m.group(1).replace(",","")))==0;
        validations.add(new Validation("RECEIPT_ITEMS_VS_PAID",equal?ValidationStatus.PASSED:ValidationStatus.UNVERIFIED,
                equal?"Observed items sum to amount paid":"Check payment, adjustments and missing items",ids));
    }

    private List<Line> splitInlineLabels(Line line,List<Word> words) {
        var matcher=explicitLabel.matcher(line.text());
        List<Integer> offsets=new ArrayList<>();
        while(matcher.find())offsets.add(matcher.start());
        if(offsets.size()<2 || offsets.get(0)!=0)return List.of(line);
        offsets.add(line.text().length());
        List<Line> out=new ArrayList<>();
        for(int k=0;k+1<offsets.size();k++) {
            int start=offsets.get(k),end=offsets.get(k+1),position=0;
            List<Integer> ids=new ArrayList<>();
            for(int i:line.ids()) {
                int next=position+words.get(i).text().length();
                if(position<end && next>start)ids.add(i);
                position=next+1;
            }
            if(!ids.isEmpty())out.add(new Line(List.copyOf(ids),line.box(),line.text().substring(start,end).strip()));
        }
        return out.isEmpty()?List.of(line):out;
    }

    private Label label(String raw) {
        String text=raw.strip();
        // Strip a leading OCR punctuation artifact only when what follows maps to a known label.
        String dequoted=text.replaceFirst("^[‘’“”\"']+\\s*","");
        if(!dequoted.equals(text)){
            var m=GENERIC.matcher(dequoted);
            if(m.matches()){
                var observed=m.group(1).strip();String key=knownOrVisualAlias(observed);
                if(key!=null)return new Label(text.substring(0,text.indexOf(':')).strip(),key,m.group(2).strip(),true);
            }
        }
        var generic=GENERIC.matcher(text);
        if(generic.matches()) {
            String l=generic.group(1).strip();
            String key=aliases.get(l.toLowerCase(Locale.ROOT));
            boolean approximate=false;
            if(key==null){key=knownOrVisualAlias(l);approximate=key!=null;}
            if(key==null)key=slug(l);
            if(!key.isBlank())return new Label(l,key,generic.group(2).strip(),approximate);
        }
        var known=knownLabel.matcher(text);
        if(known.matches()) {
            String l=known.group(1);
            String key=aliases.get(l.toLowerCase(Locale.ROOT)), value=known.group(2).strip();
            // Headings such as "Tax invoice" are not implicit amounts.
            if(!value.isBlank() && Set.of("tax","subtotal","total","amount_paid","amount_due","discount","shipping").contains(key)
                    && !MONEY.matcher(value).matches())return null;
            return new Label(l,key,value);
        }
        return null;
    }
    // Restrict approximate matching to common OCR glyph confusions on longer explicit labels.
    // Never rewrite observed values or change an unfamiliar label to a merely similar domain term.
    private String knownOrVisualAlias(String observed){
        String normalized=observed.toLowerCase(Locale.ROOT);
        if(aliases.containsKey(normalized))return aliases.get(normalized);
        if(normalized.length()<8)return null;
        String folded=visualFold(normalized);
        var matches=aliases.entrySet().stream().filter(e->e.getKey().length()>=8&&visualFold(e.getKey()).equals(folded)).map(Map.Entry::getValue).distinct().toList();
        return matches.size()==1?matches.get(0):null;
    }
    private static String visualFold(String s){return s.replace("rn","m").replace("vv","w").replace("cl","d");}
    private static String slug(String label) {
        return label.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+","_").replaceAll("^_+|_+$","");
    }
    private static Field field(Label label,String value,List<Integer> ids,String association,List<OcrEvidence.Field> source,boolean review) {
        var tokens=ids.stream().distinct().toList();
        double confidence=tokens.stream().mapToDouble(i->source.get(i).confidence()).min().orElse(-1);
        boolean uncertain=review || label.approximate() || tokens.stream().anyMatch(i->source.get(i).status()==OcrEvidence.Status.REVIEW_REQUIRED
                || source.get(i).confidenceScope()!=ConfidenceScope.WORD);
        return new Field(label.key(),label.text(),value,bounds(IntStream.range(0,tokens.size()).boxed().toList(),tokens.stream().map(i->source.get(i).sourceBox()).toList()),tokens,confidence,uncertain,association);
    }
    private static List<Line> lines(List<Word> words,double height) {
        List<Line> out=new ArrayList<>();
        List<Box> boxes=words.stream().map(Word::box).toList();
        for(var row:GeometricLayoutEngine.lines(IntStream.range(0,words.size()).boxed().toList(),words)) {
            List<Integer> run=new ArrayList<>();double right=-Double.MAX_VALUE;
            for(int i:row) {
                Box b=words.get(i).box();
                if(!run.isEmpty()&&b.x()-right>height*2.2){out.add(line(run,words,boxes));run.clear();}
                run.add(i);right=Math.max(right,b.x()+b.width());
            }
            if(!run.isEmpty())out.add(line(run,words,boxes));
        }
        out.sort(Comparator.comparingDouble((Line l)->l.box().y()).thenComparingDouble(l->l.box().x()));
        // Same-height RTL runs are emitted from right to left. Preserve left-to-right physical table geometry.
        for(int i=0;i<out.size();){
            int j=i+1;while(j<out.size()&&Math.abs(out.get(j).box().y()-out.get(i).box().y())<=height*.4)j++;
            var row=out.subList(i,j);if(OcrTextOrder.rtl(row.stream().map(Line::text).collect(Collectors.joining(" "))))row.sort(Comparator.comparingDouble((Line l)->l.box().x()).reversed());
            i=j;
        }
        return out;
    }
    private static Line line(List<Integer> ids,List<Word> words,List<Box> boxes) {
        var logical=OcrTextOrder.logical(ids,words);
        return new Line(logical,bounds(ids,boxes),
                logical.stream().map(i->words.get(i).text()).collect(Collectors.joining(" ")).strip());
    }
    private static Box bounds(List<Integer> ids,List<Box> boxes) {
        double x=Double.POSITIVE_INFINITY,y=x,r=-x,b=-x;
        for(int i:ids){Box box=boxes.get(i);x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());}
        return new Box(x,y,r-x,b-y);
    }
    static double medianHeight(List<Word> words) {
        var h=words.stream().mapToDouble(w->w.box().height()).filter(v->v>0).sorted().toArray();
        return h.length==0?10:Math.max(1,h[h.length/2]);
    }
    private static String readingText(OcrEvidence evidence,List<Word> words) {
        List<String> text=new ArrayList<>();Set<Integer> covered=new HashSet<>();
        for(var b:evidence.layout().blocks().stream().sorted(Comparator.comparingInt(OcrLayout.Block::readingOrder)).toList()) {
            text.add(b.text());covered.addAll(b.tokenIndices());
        }
        var remaining=IntStream.range(0,words.size()).filter(i->!covered.contains(i)).boxed().toList();
        for(var line:GeometricLayoutEngine.lines(remaining,words))text.add(OcrTextOrder.logical(line,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" ")));
        return String.join("\n",text);
    }
    private static Classification classify(String text,List<Field> fields,List<Validation> validations) {
        String t=text.toLowerCase(Locale.ROOT);
        Set<String> keys=fields.stream().map(Field::key).collect(Collectors.toSet());
        if(validations.stream().anyMatch(v->v.code().equals("MRZ_TD3")) || (keys.contains("passport_number")&&(t.contains("passport")||keys.contains("nationality")||keys.contains("date_of_birth")||keys.contains("date_of_expiry"))))
            return new Classification(Type.PASSPORT,List.of("Passport label or MRZ observed"));
        if(validations.stream().anyMatch(v->Set.of("MRZ_TD1","MRZ_TD2").contains(v.code())) || keys.contains("identity_number") || keys.contains("licence_number"))return new Classification(Type.IDENTITY_DOCUMENT,List.of("Licence number label"));
        if(keys.contains("claim_number")||keys.contains("policy_number")&&t.contains("claim"))return new Classification(Type.INSURANCE_CLAIM,List.of("Claim/policy labels"));
        if((t.contains("reference range")||t.contains("reference interval")||t.contains("normal range"))&&(t.contains("result")||t.contains("laboratory")))return new Classification(Type.LAB_REPORT,List.of("Reference range and result/laboratory labels"));
        if((t.contains("laboratory report")||t.contains("lab report"))&&keys.contains("patient_name")
                &&(keys.contains("specimen")||keys.contains("medical_record_number")||keys.contains("specimen_identifier"))
                &&t.contains("result")&&(t.contains("unit")||t.contains("reference")))
            return new Classification(Type.LAB_REPORT,List.of("Observed laboratory report, patient/specimen and result labels"));
        if(keys.contains("patient_name")&&(t.contains("receipt")||t.contains("hospital bill")||t.contains("reçu")||t.contains("recibo")||keys.contains("amount_paid")||keys.contains("invoice_number")||keys.contains("receipt_number")))return new Classification(Type.MEDICAL_RECEIPT,List.of("Patient and payment labels"));
        if(t.contains("prescription")||keys.contains("medication")&&keys.contains("dosage")&&keys.contains("frequency"))return new Classification(Type.PRESCRIPTION,List.of("Prescription or medication/dose/instructions labels"));
        if(keys.contains("diagnosis")&&keys.contains("patient_name")||t.contains("clinical notes")||keys.contains("patient_name")&&(keys.contains("admission_date")||keys.contains("discharge_date")))return new Classification(Type.MEDICAL_RECORD,List.of("Clinical notes or patient and diagnosis labels"));
        if(t.contains("statement") && (t.contains("opening balance") || t.contains("closing balance"))
                && t.lines().map(OcrSemanticRecords::normalize).anyMatch(line->
                    line.matches("date (description|details|transaction|particulars) (debit credit|credit debit) balance")))
            return new Classification(Type.BANK_STATEMENT,List.of("Statement heading, transaction columns and balance label"));
        if(t.contains("bank statement")||t.contains("opening balance")&&t.contains("closing balance"))return new Classification(Type.BANK_STATEMENT,List.of("Statement or balance labels"));
        if(keys.contains("billing_period")&&(t.contains("electricity")||t.contains("water")||t.contains("gas")))return new Classification(Type.UTILITY_BILL,List.of("Billing period and utility terminology"));
        if(t.contains("tax return")||t.contains("tax assessment"))return new Classification(Type.TAX_DOCUMENT,List.of("Tax return/assessment terminology"));
        if(t.contains("agreement")&&t.contains("parties")||keys.contains("contract_number")&&(keys.contains("effective_date")||keys.contains("party_a"))||keys.containsAll(Set.of("party_a","party_b","governing_law")))return new Classification(Type.LEGAL_DOCUMENT,List.of("Agreement and parties terminology"));
        if(keys.contains("invoice_number")||t.contains("tax invoice")||keys.contains("total")&&(t.contains("factura")||t.contains("rechnung")||t.contains("facture")))return new Classification(Type.INVOICE,List.of("Invoice label"));
        if(keys.containsAll(Set.of("receipt_number","payment_method")) &&
                validations.stream().anyMatch(v->v.code().equals("RECEIPT_ITEMS_VS_PAID")))
            return new Classification(Type.RECEIPT,List.of("Receipt identifier, payment method and item rows"));
        if((t.contains("receipt")||keys.contains("receipt_number"))&&keys.contains("amount_paid"))return new Classification(Type.RECEIPT,List.of("Receipt and payment labels"));
        return new Classification(fields.size()>=2?Type.FORM:Type.UNKNOWN,List.of());
    }
    private static void validateMrz(List<Word> words,List<OcrEvidence.Field> source,List<Field> fields,List<Validation> validations) {
        var rows=GeometricLayoutEngine.lines(IntStream.range(0,words.size()).boxed().toList(),words);
        for(int i=0;i<rows.size();i++) {
            String first=joined(rows.get(i),words);
            // Restrict proposals to long MRZ-like lines with filler markers, not any all-capital text.
            if(first.length()<25||first.length()>48||(first.length()!=30&&first.chars().filter(c->c=='<').count()<2)
                    ||!first.matches("[PIAC][A-Z0-9<].*"))continue;
            int n=first.length()==30?3:2;
            int end=Math.min(rows.size(),i+n);
            var lineIds=rows.subList(i,end);
            var raw=lineIds.stream().map(ids->joined(ids,words)).toList();
            var ids=lineIds.stream().flatMap(List::stream).distinct().toList();
            var decoded=MrzDecoder.decode(raw);
            if(decoded.isEmpty()) {
                validations.add(new Validation("MRZ_CANDIDATE",ValidationStatus.UNVERIFIED,
                        "Possible MRZ has unexpected length or characters; raw OCR retained",ids));
                continue;
            }
            var result=decoded.get();boolean valid=result.checksumsValid();
            validations.add(new Validation("MRZ_"+result.format(),valid?ValidationStatus.PASSED:ValidationStatus.FAILED,
                    valid?"Observed MRZ check digits agree (not proof of authenticity)":"MRZ failed checks: "+String.join(", ",result.failedChecks()),ids));
            var before=List.copyOf(fields);
            for(var value:result.values()) {
                Field f=field(new Label(value.key(),value.key(),""),value.rawValue(),lineIds.get(value.line()),"mrz",source,!valid);
                fields.add(f);
                if(value.key().equals("mrz_document_number"))for(Field visual:before) {
                    if(!Set.of("passport_number","licence_number","identity_number").contains(visual.key()))continue;
                    var compare=new ArrayList<>(visual.tokenIndices());compare.addAll(f.tokenIndices());
                    validations.add(new Validation("MRZ_VISUAL_NUMBER",!valid?ValidationStatus.UNVERIFIED:
                            visual.value().strip().equals(value.rawValue())?ValidationStatus.PASSED:ValidationStatus.FAILED,
                            "Observed visual/MRZ document number comparison",compare));
                }
                if(Set.of("mrz_surname","mrz_given_names").contains(value.key()))for(Field visual:before) {
                    if(!visual.key().equals(value.key().substring(4)))continue;
                    var compare=new ArrayList<>(visual.tokenIndices());compare.addAll(f.tokenIndices());
                    // Compare conservative normalized Latin strings; transliteration/truncation requires review.
                    boolean equal=mrzName(visual.value()).equals(mrzName(value.rawValue()));
                    validations.add(new Validation("MRZ_VISUAL_NAME",valid&&equal?ValidationStatus.PASSED:ValidationStatus.UNVERIFIED,
                            "Observed name comparison; transliteration, abbreviation or OCR discrepancy requires review",compare));
                }
            }
            i+=n-1;
        }
    }
    private static String mrzName(String value) {
        return java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replaceAll("[^A-Z]","");
    }
    private static String joined(List<Integer> ids,List<Word> words) {
        return ids.stream().map(i->words.get(i).text()).collect(Collectors.joining()).replaceAll("\\s+","");
    }
    private static final Set<String> DATE_KEYS=Set.of("date","date_of_birth","date_of_issue","date_of_expiry","invoice_date","consultation_date","transaction_date","admission_date","discharge_date","collection_date","claim_date","effective_date","termination_date");
    private static void validateDates(List<Field> fields,List<Validation> validations) {
        Map<String,List<Field>> grouped=fields.stream().collect(Collectors.groupingBy(Field::key));
        for(var f:fields)if(DATE_KEYS.contains(f.key())) {
            var dates=possibleDates(f.value());
            if(dates.size()!=1)validations.add(new Validation("DATE_FORMAT",ValidationStatus.UNVERIFIED,
                    dates.isEmpty()?"Date format or calendar date could not be validated; raw value retained":"Ambiguous day/month order; raw value retained",f.tokenIndices()));
        }
        for(var pair:List.of(List.of("date_of_birth","date_of_issue"),List.of("date_of_issue","date_of_expiry"),List.of("admission_date","discharge_date"),List.of("effective_date","termination_date"))) {
            var l=grouped.getOrDefault(pair.get(0),List.of());var r=grouped.getOrDefault(pair.get(1),List.of());
            if(l.size()!=1||r.size()!=1)continue;
            var a=possibleDates(l.get(0).value());var b=possibleDates(r.get(0).value());
            if(a.size()!=1||b.size()!=1)continue;
            var ids=new ArrayList<>(l.get(0).tokenIndices());ids.addAll(r.get(0).tokenIndices());
            boolean valid=!a.iterator().next().isAfter(b.iterator().next());
            validations.add(new Validation("DATE_CHRONOLOGY",valid?ValidationStatus.PASSED:ValidationStatus.FAILED,
                    valid?"Observed dates are in chronological order":"Observed dates appear out of order; review source",ids));
        }
        for(var pair:List.of(List.of("date_of_birth","mrz_date_of_birth"),List.of("date_of_expiry","mrz_date_of_expiry"))) {
            var visual=grouped.getOrDefault(pair.get(0),List.of());var mrz=grouped.getOrDefault(pair.get(1),List.of());
            if(visual.size()!=1||mrz.size()!=1)continue;
            var dates=possibleDates(visual.get(0).value());if(dates.size()!=1)continue;
            var date=dates.iterator().next();
            String yy=String.format(Locale.ROOT,"%02d%02d%02d",date.getYear()%100,date.getMonthValue(),date.getDayOfMonth());
            var ids=new ArrayList<>(visual.get(0).tokenIndices());ids.addAll(mrz.get(0).tokenIndices());
            boolean valid=yy.equals(mrz.get(0).value());
            validations.add(new Validation("MRZ_VISUAL_DATE",mrz.get(0).requiresReview()?ValidationStatus.UNVERIFIED:valid?ValidationStatus.PASSED:ValidationStatus.FAILED,
                    "Comparison of observed visual and MRZ date; no inferred century",ids));
        }
    }
    private static Set<java.time.LocalDate> possibleDates(String value) {
        Set<java.time.LocalDate> out=new HashSet<>();
        try {out.add(java.time.LocalDate.parse(value));return out;}catch(java.time.DateTimeException ignored){}
        var m=Pattern.compile("^(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})$").matcher(value);
        if(!m.matches())return out;
        int a=Integer.parseInt(m.group(1)),b=Integer.parseInt(m.group(2)),y=Integer.parseInt(m.group(3));
        try {out.add(java.time.LocalDate.of(y,b,a));}catch(java.time.DateTimeException ignored){}
        try {out.add(java.time.LocalDate.of(y,a,b));}catch(java.time.DateTimeException ignored){}
        return out;
    }
    private static void reconcile(List<Field> fields,List<Validation> validations) {
        Map<String,List<Field>> grouped=fields.stream().collect(Collectors.groupingBy(Field::key));
        if(!List.of("subtotal","tax","total").stream().allMatch(k->grouped.getOrDefault(k,List.of()).size()==1))return;
        var parts=new ArrayList<>(List.of(grouped.get("subtotal").get(0),grouped.get("tax").get(0),grouped.get("total").get(0)));
        for(String key:List.of("discount","shipping")) {
            var f=grouped.getOrDefault(key,List.of());
            if(f.size()>1)return;
            if(f.size()==1)parts.add(f.get(0));
        }
        List<java.math.BigDecimal> amounts=new ArrayList<>();
        // Only reconcile explicitly marked, same-currency or unmarked decimal amounts.
        Set<String> currency=new HashSet<>();
        for(var f:parts) {
            var m=MONEY.matcher(f.value().strip());if(!m.matches())return;
            currency.add(f.value().substring(0,m.start(1)).strip());
            amounts.add(new java.math.BigDecimal(m.group(1).replace(",","")));
        }
        if(currency.size()!=1)return;
        var expected=amounts.get(0).add(amounts.get(1));
        for(int i=3;i<parts.size();i++)expected=parts.get(i).key().equals("discount")?expected.subtract(amounts.get(i)):expected.add(amounts.get(i));
        boolean equal=expected.compareTo(amounts.get(2))==0;
        validations.add(new Validation(parts.size()==3?"SUBTOTAL_PLUS_TAX":"ADJUSTED_INVOICE_TOTAL",equal?ValidationStatus.PASSED:ValidationStatus.FAILED,
                equal?"Observed subtotal plus tax and explicit adjustments equal observed total":"Observed subtotal, tax and explicit adjustments differ from total; review source",
                parts.stream().flatMap(f->f.tokenIndices().stream()).distinct().toList()));
    }
}

