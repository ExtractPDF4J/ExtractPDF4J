"""Fail closed on the five Phase 4 *developer* feature gates.
Not an acceptance evaluator. No frozen data, no modified earlier metric.
Passes only with adequate labelled evidence and the unchanged strict counts.
"""
import argparse,json
from pathlib import Path

def ratio(matched,denominator):
    return denominator>0 and 0<=matched<=denominator and matched*100>=95*denominator

def paired(counts,matched,pred,truth):
    return ratio(counts.get(matched,0),counts.get(pred,0)) and ratio(counts.get(matched,0),counts.get(truth,0))

def gate(directory):
    def read(name):
        j=json.loads((directory/(name+".json")).read_text())
        if j.get("split")!="dev" or j.get("acceptance_candidate") is not False:raise ValueError("Only developer reports")
        return j
    total=read("combined-dev");c=total["modes"]["candidate"];s=c["semantic"]["counts"];g=c["strict"]["counts"];t=c["structural"]["counts"]
    stress=read("calibration-dev")["modes"]["candidate"];ss=stress["semantic"]["counts"];st=stress["structural"]["counts"];sg=stress["strict"]["counts"]
    cal=read("calibration")
    subsets={k:read(k)["modes"]["candidate"] for k in ("original-dev","spatial-dev","completion-dev","semantic-dev","hybrid-dev","gap-dev")}
    def get_cases(names,corpus):return [r for r in subsets[corpus]["cases"] if r["case"] in names]
    def sum_counts(rows,key):
        from collections import Counter
        return sum((Counter(r[key]) for r in rows),Counter())
    rotation=get_cases({"supply-90","supply-180"},"spatial-dev")
    lab=get_cases({"lab"},"original-dev")
    nested=subsets["completion-dev"]["structural"]["counts"]
    legacy=[r for k,v in subsets.items() if k!="gap-dev" for r in v["cases"]]
    def exact_rows(rows):
        a=sum_counts(rows,"strict");b=sum_counts(rows,"extra")
        return paired(a,"grounded_complete_records","complete_records","record_truth") and paired(b,"strict_cell_exact","strict_cell_pred","strict_cell_truth") and not a.get("unsupported_values",0)
    common=(total["documents"]==42 and len(legacy)==33 and exact_rows(legacy) and
            paired(s,"business_record_match","business_record_pred","business_record_truth") and
            paired(t,"strict_cell_exact","strict_cell_pred","strict_cell_truth") and
            not g.get("unsupported_values",0) and all(not s[k] for k in ("derived_invalid","confidence_invalid","open_schema_invalid","logical_record_invalid","record_continuation_invalid")))
    negative=get_cases({"ambiguous-labels"},"gap-dev")
    dimensions=("OCR_RECOGNITION","SPATIAL_RECONSTRUCTION","ENTITY_CLASSIFICATION","LABEL_VALUE_ASSOCIATION","RECORD_COMPLETENESS","CROSS_PAGE_RELATIONSHIP","SEMANTIC_INTERPRETATION")
    gates={
        "common_regression":common,
        "unfamiliar_document":s["open_schema_truth"]>=16 and paired(s,"open_schema_match","open_schema_pred","open_schema_truth") and len(negative)==1 and negative[0]["semantic"]["open_schema_pred"]==0,
        "cross_page":s["record_continuation_truth"]>=5 and s["logical_record_truth"]>=4 and paired(s,"record_continuation_match","record_continuation_pred","record_continuation_truth") and paired(s,"logical_record_match","logical_record_pred","logical_record_truth") and ss["record_continuation_truth"]>=75 and paired(ss,"record_continuation_match","record_continuation_pred","record_continuation_truth") and paired(ss,"logical_record_match","logical_record_pred","logical_record_truth") and paired(ss,"business_record_match","business_record_pred","business_record_truth") and paired(st,"strict_cell_exact","strict_cell_pred","strict_cell_truth") and not sg.get("unsupported_values",0) and not ss["record_continuation_invalid"] and not ss["logical_record_invalid"],
        "complex_rotation":len(rotation)==2 and exact_rows(rotation),
        "scientific_and_nested":len(lab)==1 and exact_rows(lab) and nested["nested_cell_truth"]>=4 and paired(nested,"nested_cell_exact","nested_cell_pred","nested_cell_truth"),
        "calibration":set(cal["dimensions"])==set(dimensions) and all(v["labelled"]>=20 and v["families"]>=2 and v["covered"]<=v["labelled"] and v["coverage"]>=.95 and v["ece"] is not None and v["ece"]<=.05 and (v["raw_brier_same_score_available"][0] is None or v["calibrated_brier_score_available"]<=v["raw_brier_same_score_available"][0]+1e-12) for v in cal["dimensions"].values()),
    }
    return {"split":"dev","acceptance_candidate":False,"gates":gates,"passed":all(gates.values()),
            "unchanged_page_local_record_recall":g["grounded_complete_records"]/g["record_truth"],
            "canonical_field_recall":s["field_match"]/s["field_truth"],
            "classification_accuracy":s["classification_match"]/s["classification_truth"]}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("reports",type=Path);a=p.parse_args()
    r=gate(a.reports);print(json.dumps(r,indent=2));raise SystemExit(0 if r["passed"] else 1)
