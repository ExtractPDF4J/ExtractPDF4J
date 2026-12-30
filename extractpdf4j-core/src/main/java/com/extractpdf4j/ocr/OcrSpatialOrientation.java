package com.extractpdf4j.ocr;

import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/**
 * Infer an upright analysis frame from reliable OCR line direction. No
 * re-recognition, text replacement, filename or document-template rules.
 * Only horizontal-writing alphabetic scripts vote. Sparse, mixed or
 * contradictory geometry abstains; an upright result is not an OSD claim.
 */
public final class OcrSpatialOrientation {
    private OcrSpatialOrientation(){}
    public record Proposal(int clockwiseQuarterTurns,int supportingPairs,int eligiblePairs,int supportingLines) {
        public Proposal {
            if(clockwiseQuarterTurns<0||clockwiseQuarterTurns>3||supportingPairs<0||
                    eligiblePairs<supportingPairs||supportingLines<0)throw new IllegalArgumentException("Invalid orientation evidence");
        }
    }
    private record Line(int block,int paragraph,int line){}
    private record Direction(boolean rtl){}
    private static final Set<Character.UnicodeScript> HORIZONTAL_SCRIPTS=Set.of(Character.UnicodeScript.LATIN,Character.UnicodeScript.CYRILLIC,
                    Character.UnicodeScript.GREEK,Character.UnicodeScript.ARABIC,
                    Character.UnicodeScript.HEBREW,Character.UnicodeScript.DEVANAGARI,
                    Character.UnicodeScript.BENGALI,Character.UnicodeScript.GURMUKHI,
                    Character.UnicodeScript.GUJARATI,Character.UnicodeScript.TAMIL,
                    Character.UnicodeScript.TELUGU,Character.UnicodeScript.KANNADA,
                    Character.UnicodeScript.MALAYALAM,Character.UnicodeScript.THAI);
    public static Optional<Proposal> propose(List<Word> words){
        if(words.size()<6||words.size()>20_000)return Optional.empty();
        var lines=new LinkedHashMap<Line,List<Word>>();
        var eligible=new ArrayList<Word>();int reliableAlphabetic=0;
        // Do not infer reading direction from page margins or tall single
        // characters. Real engine line IDs and ordered word indices matter.
        for(var w:words){
            if(w.line()<=0||w.granularity()!=Granularity.WORD||w.confidenceScope()!=ConfidenceScope.WORD||
                    w.confidence()<65||w.box().width()<=0||w.box().height()<=0)continue;
            if(w.text().codePoints().filter(Character::isLetter).limit(2).count()>=2)reliableAlphabetic++;
            if(direction(w.text()).isPresent())eligible.add(w);
            lines.computeIfAbsent(new Line(w.block(),w.paragraph(),w.line()),k->new ArrayList<>()).add(w);
        }
        int[] votes=new int[4],lineVotes=new int[4];int total=0;
        List<Set<Word>> endpoints=new ArrayList<>();
        for(int i=0;i<4;i++)endpoints.add(Collections.newSetFromMap(new IdentityHashMap<Word,Boolean>()));
        for(var line:lines.values()){
            if(line.size()<2)continue;
            // Tesseract and compatible providers identify word order within a
            // line; duplicate/missing indices cannot support a directional vote.
            if(line.stream().map(Word::index).distinct().count()!=line.size())continue;
            line.sort(Comparator.comparingInt(Word::index));
            int[] counts=new int[4];
            for(int i=1;i<line.size();i++){
                Word a=line.get(i-1),b=line.get(i);
                var ad=direction(a.text());var bd=direction(b.text());
                if(ad.isEmpty()||bd.isEmpty()||ad.get().rtl()!=bd.get().rtl())continue;
                int turn=vote(a.box(),b.box(),ad.get().rtl());
                if(turn<0)continue;
                counts[turn]++;votes[turn]++;total++;endpoints.get(turn).add(a);endpoints.get(turn).add(b);
            }
            int winner=winner(counts),n=Arrays.stream(counts).sum();
            if(n>0&&counts[winner]*4>=n*3)lineVotes[winner]++;
        }
        int best=winner(votes);
        if(total<4||votes[best]*5<total*4||lineVotes[best]<2)return Optional.empty();
        if(best!=0){
            // A rotated sidebar cannot authorize turning a page whose
            // other strong text is upright, single-word or another script.
            if(eligible.size()*5<reliableAlphabetic*3||endpoints.get(best).size()*2<eligible.size())return Optional.empty();
            if(best%2==1){
                long tall=eligible.stream().filter(w->w.box().height()>=w.box().width()*1.3).count();
                if(tall*5<eligible.size()*3)return Optional.empty();
            }
        }
        return Optional.of(new Proposal(best,votes[best],total,lineVotes[best]));
    }
    private static int winner(int[] a){int w=0;for(int i=1;i<a.length;i++)if(a[i]>a[w])w=i;return w;}
    private static int vote(Box a,Box b,boolean rtl){
        double dx=b.x()+b.width()/2-a.x()-a.width()/2,dy=b.y()+b.height()/2-a.y()-a.height()/2;
        // A pair must be aligned across the perpendicular dimension and have
        // genuine movement along the writing direction. Very distant pairs
        // are allowed within an engine line only if their cross-axis overlap
        // agrees; overlapping words or conflicting positions do not vote.
        double xOverlap=overlap(a.x(),a.x()+a.width(),b.x(),b.x()+b.width());
        double yOverlap=overlap(a.y(),a.y()+a.height(),b.y(),b.y()+b.height());
        if(rtl){dx=-dx;dy=-dy;}
        if(Math.abs(dx)>=Math.abs(dy)*2.5&&Math.abs(dx)>=Math.min(a.width(),b.width())*.45&&
                yOverlap>=Math.min(a.height(),b.height())*.55)
            return dx>0?0:2;
        if(Math.abs(dy)>=Math.abs(dx)*2.5&&Math.abs(dy)>=Math.min(a.height(),b.height())*.45&&
                xOverlap>=Math.min(a.width(),b.width())*.55)
            return dy>0?3:1;
        return -1;
    }
    private static double overlap(double a,double b,double c,double d){return Math.max(0,Math.min(b,d)-Math.max(a,c));}
    private static Optional<Direction> direction(String text){
        int left=0,right=0;
        for(int c:text.codePoints().toArray()){
            if(!Character.isLetter(c))continue;
            var script=Character.UnicodeScript.of(c);
            // These scripts are used with a conventional horizontal reading
            // direction. Han/Kana/Hangul/Mongolian or mixed scripts are not
            // silently treated as sideways Western text.
            if(!HORIZONTAL_SCRIPTS.contains(script))return Optional.empty();
            byte d=Character.getDirectionality(c);
            if(d==Character.DIRECTIONALITY_LEFT_TO_RIGHT)left++;
            else if(d==Character.DIRECTIONALITY_RIGHT_TO_LEFT||d==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)right++;
        }
        if(left+right<2||left>0&&right>0)return Optional.empty();
        return Optional.of(new Direction(right>left));
    }
    /** Exact right-angle rotation in pixel-edge coordinates (not pixel centres). */
    static Box rotate(Box b,int width,int height,int turns){
        return switch(turns){
            case 0 -> b;
            case 1 -> new Box(height-b.y()-b.height(),b.x(),b.height(),b.width());
            case 2 -> new Box(width-b.x()-b.width(),height-b.y()-b.height(),b.width(),b.height());
            case 3 -> new Box(b.y(),width-b.x()-b.width(),b.height(),b.width());
            default -> throw new IllegalArgumentException("Invalid quarter turns");
        };
    }
    static Result rotate(Result result,int width,int height,int turns){
        return new Result(result.engine(),result.words().stream().map(w->new Word(w.text(),w.confidence(),
                rotate(w.box(),width,height,turns),w.block(),w.paragraph(),w.line(),w.index(),w.confidenceScope(),w.granularity())).toList());
    }
}
