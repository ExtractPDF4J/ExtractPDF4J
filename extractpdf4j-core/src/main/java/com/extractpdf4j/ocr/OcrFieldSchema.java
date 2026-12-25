package com.extractpdf4j.ocr;

import java.util.*;

/** Optional consumer contract: required semantic keys must be present somewhere in the selected document. */
public record OcrFieldSchema(Set<String> requiredKeys,Set<String> uniqueKeys) {
    public OcrFieldSchema {
        requiredKeys=Set.copyOf(requiredKeys);uniqueKeys=Set.copyOf(uniqueKeys);
        if(java.util.stream.Stream.concat(requiredKeys.stream(),uniqueKeys.stream()).anyMatch(String::isBlank))
            throw new IllegalArgumentException("Blank schema key");
    }
    public static OcrFieldSchema none(){return new OcrFieldSchema(Set.of(),Set.of());}
    public List<OcrDocument.DocumentIssue> validate(List<OcrDocument.Page> pages) {
        Map<String,List<OcrDocument.FieldRef>> found=new HashMap<>();Map<String,Set<String>> values=new HashMap<>();
        for(var page:pages)for(var field:page.fields())if(!field.value().isBlank()) {
            found.computeIfAbsent(field.key(),k->new ArrayList<>()).add(new OcrDocument.FieldRef(page.number(),field.key(),field.tokenIndices()));
            values.computeIfAbsent(field.key(),k->new HashSet<>()).add(field.value().strip());
        }
        List<OcrDocument.DocumentIssue> issues=new ArrayList<>();
        for(String key:requiredKeys.stream().sorted().toList())if(!found.containsKey(key))
            issues.add(new OcrDocument.DocumentIssue("REQUIRED_FIELD_MISSING","Required field "+key+" not observed in selected pages",List.of()));
        for(String key:uniqueKeys.stream().sorted().toList())if(values.getOrDefault(key,Set.of()).size()>1)
            issues.add(new OcrDocument.DocumentIssue("UNIQUE_FIELD_CONFLICT","Field "+key+" has conflicting observed values",found.get(key)));
        return List.copyOf(issues);
    }
}
