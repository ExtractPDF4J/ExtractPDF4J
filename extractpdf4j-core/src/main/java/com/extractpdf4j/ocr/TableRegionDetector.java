package com.extractpdf4j.ocr;

import java.util.*;

/** Header-anchored financial-table proposals; not a general document-layout model. */
public final class TableRegionDetector {
    private TableRegionDetector() {}
    public static List<OcrEngine.Box> detect(List<OcrEngine.Word> words) {
        List<List<OcrEngine.Word>> lines = lines(words);
        List<OcrEngine.Box> regions = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            List<OcrEngine.Word> header = lines.get(i);
            String text = joined(header).toLowerCase(Locale.ROOT);
            int labels = 0;
            for (String term : List.of("date", "description|details", "debit|withdrawals", "credit|deposits", "balance"))
                if (java.util.regex.Pattern.compile("\\b(?:" + term + ")\\b").matcher(text).find()) labels++;
            if (labels < 3) continue;
            int last = i;
            for (int j = i + 1; j < lines.size(); j++) {
                String value = joined(lines.get(j)).toLowerCase(Locale.ROOT);
                if (value.startsWith("totals at end") || value.startsWith("total withdrawals")) break;
                long amounts = lines.get(j).stream().filter(w -> w.text().matches("[+\\-($]*[\\d,]+\\.\\d{2}[)]?")).count();
                if (amounts >= 2) last = j;
            }
            if (last > i) {
                // Keep nearby trailing description lines; do not clip a wrapped final transaction.
                double descriptionX = header.stream().filter(w -> w.text().matches("(?i)description|details"))
                        .mapToDouble(w -> w.box().x()).findFirst().orElse(Double.POSITIVE_INFINITY);
                for (int extra=0; extra<3 && last+1<lines.size(); extra++) {
                    var previous=lines.get(last); var next=lines.get(last+1);
                    double height=previous.stream().mapToDouble(w -> w.box().height()).max().orElse(0);
                    double gap=next.get(0).box().y()-previous.get(0).box().y();
                    double left=next.stream().mapToDouble(w -> w.box().x()).min().orElse(0);
                    String value=joined(next).toLowerCase(Locale.ROOT);
                    if (gap>Math.max(3,height*2) || left<descriptionX
                            || value.matches("^(?:total|footer|page|statement|closing).*")) break;
                    last++;
                }
                List<OcrEngine.Word> area = new ArrayList<>();
                for (int j=i;j<=last;j++) area.addAll(lines.get(j));
                double x = area.stream().mapToDouble(w->w.box().x()).min().orElse(0);
                double y = area.stream().mapToDouble(w->w.box().y()).min().orElse(0);
                double right = area.stream().mapToDouble(w->w.box().x()+w.box().width()).max().orElse(x);
                double bottom = area.stream().mapToDouble(w->w.box().y()+w.box().height()).max().orElse(y);
                regions.add(new OcrEngine.Box(x,y,right-x,bottom-y)); i=last;
            }
        }
        return List.copyOf(regions);
    }
    static List<List<OcrEngine.Word>> lines(List<OcrEngine.Word> words) {
        List<List<OcrEngine.Word>> lines = new ArrayList<>();
        List<OcrEngine.Word> sorted = words.stream().sorted(Comparator.comparingDouble(w->w.box().y())).toList();
        for (OcrEngine.Word word : sorted) {
            if (lines.isEmpty() || Math.abs(lines.get(lines.size()-1).get(0).box().y()-word.box().y()) > Math.max(3, word.box().height()/2))
                lines.add(new ArrayList<>());
            lines.get(lines.size()-1).add(word);
        }
        for (var line:lines) line.sort(Comparator.comparingDouble(w->w.box().x()));
        return lines;
    }
    private static String joined(List<OcrEngine.Word> line) { return String.join(" ", line.stream().map(OcrEngine.Word::text).toList()); }
}
