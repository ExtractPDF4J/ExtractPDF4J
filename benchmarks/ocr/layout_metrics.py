"""Geometry/structure metrics with missing detections and extra cells counted explicitly."""
from benchmark import canonical


def iou(a, b):
    x = max(a[0], b[0]); y = max(a[1], b[1])
    intersection = max(0, min(a[0]+a[2], b[0]+b[2])-x) * max(0, min(a[1]+a[3], b[1]+b[3])-y)
    union = a[2]*a[3]+b[2]*b[3]-intersection
    return intersection/union if union > 0 else 0


def match(expected, actual, threshold):
    candidates = sorted(((iou(e['box'], a['box']), i, j) for i, e in enumerate(expected)
                         for j, a in enumerate(actual)), reverse=True)
    pairs = []; used_e = set(); used_a = set()
    for score, i, j in candidates:
        if score >= threshold and i not in used_e and j not in used_a:
            pairs.append((i,j,score)); used_e.add(i); used_a.add(j)
    return pairs


def cell_key(cell):
    return cell['row'], cell['column'], cell.get('rowSpan',1), cell.get('columnSpan',1)


def evaluate_layout(cases, documents):
    labelled = [c for c in cases if 'layout' in c]
    if not labelled:
        return None
    expected_tables = detected_tables = matched_tables = 0
    expected_cells = predicted_cells = correct_cells = span_matches = exact_tables = 0
    order_pairs = correct_order = expected_blocks = matched_blocks = 0
    box_scores = []
    for case in labelled:
        gold = case['layout']; predicted = documents.get(case['id'], {}).get('layout', {})
        if predicted and predicted.get('coordinateSystem') != gold.get('coordinateSystem'):
            raise ValueError('Layout coordinate systems differ: ' + case['id'])
        gt, actual = gold.get('tables', []), predicted.get('tables', [])
        expected_tables += len(gt); detected_tables += len(actual)
        expected_cells += sum(len(t.get('cells', [])) for t in gt)
        predicted_cells += sum(len(t.get('cells', [])) for t in actual)
        for i,j,score in match(gt,actual,.5):
            matched_tables += 1
            target, result = gt[i],actual[j]
            g = {cell_key(c):c for c in target.get('cells', [])}
            p = {cell_key(c):c for c in result.get('cells', [])}
            exact = target['rows']==result['rows'] and target['columns']==result['columns'] and set(g)==set(p) and len(p)==len(result.get('cells', []))
            for key, cell in g.items():
                if key not in p:
                    exact = False; continue
                span_matches += 1
                same = canonical(cell['text']) == canonical(p[key]['text'])
                correct_cells += same; exact &= same
                if 'box' in cell and 'box' in p[key]:
                    box_scores.append(iou(cell['box'],p[key]['box']))
            exact_tables += exact
        gb, ab = gold.get('blocks', []), predicted.get('blocks', [])
        pairs = match(gb, ab, .3); mapping = {i:j for i,j,_ in pairs}
        expected_blocks += len(gb); matched_blocks += len(pairs)
        for a in range(len(gb)):
            for b in range(a+1, len(gb)):
                order_pairs += 1
                if a in mapping and b in mapping:
                    correct_order += ab[mapping[a]].get('order',mapping[a]) < ab[mapping[b]].get('order',mapping[b])
    return {'labelled_cases':len(labelled), 'table_precision':matched_tables/detected_tables if detected_tables else 0,
            'table_recall':matched_tables/expected_tables if expected_tables else None,
            'cell_text_precision':correct_cells/predicted_cells if predicted_cells else 0,
            'cell_text_recall':correct_cells/expected_cells if expected_cells else None,
            'cell_span_recall':span_matches/expected_cells if expected_cells else None,
            'table_exact_accuracy':exact_tables/expected_tables if expected_tables else None,
            'mean_matched_cell_box_iou':sum(box_scores)/len(box_scores) if box_scores else None,
            'reading_order_pair_accuracy':correct_order/order_pairs if order_pairs else None,
            'reading_order_block_recall':matched_blocks/expected_blocks if expected_blocks else None,
            'expected_cells':expected_cells,'predicted_cells':predicted_cells}
