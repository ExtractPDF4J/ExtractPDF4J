#!/usr/bin/env python3
"""Create local, frozen research-only OmniDocBench diagnostics (not official leaderboard scores).
Original source images, publisher text/geometry/order and HTML topology; no oracle crops.
"""
import argparse, hashlib, json, shutil
from collections import defaultdict
from html.parser import HTMLParser
from pathlib import Path

TEXT={'text_block','title','header','footer','page_number','figure_caption','table_caption','table_footnote',
      'figure_footnote','page_footnote','reference','list_group','code_txt','code_txt_caption'}
def digest(path):
    with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def bbox(poly):
    if len(poly)!=8:raise ValueError('Expected 4-point polygon')
    x=poly[::2];y=poly[1::2]
    return [min(x),min(y),max(x)-min(x),max(y)-min(y)]
class TableHTML(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True);self.row=-1;self.column=0;self.cells=[];self.used=set();self.cell=None;self.tables=0
    def handle_starttag(self,tag,attrs):
        if tag=='table':
            self.tables+=1
            if self.tables>1:raise ValueError('Nested or multiple tables unsupported')
        if tag=='tr':
            self.row+=1;self.column=0
        if tag in ('td','th'):
            if self.cell is not None or self.row<0:raise ValueError('Malformed cell')
            while (self.row,self.column) in self.used:self.column+=1
            attrs=dict(attrs);rs=int(attrs.get('rowspan',1));cs=int(attrs.get('colspan',1))
            if not (1<=rs<=200 and 1<=cs<=200):raise ValueError('Span limit')
            self.cell={'row':self.row,'column':self.column,'rowSpan':rs,'columnSpan':cs,'text':''}
            for r in range(self.row,self.row+rs):
                for c in range(self.column,self.column+cs):
                    if (r,c) in self.used or len(self.used)>=4000:raise ValueError('Invalid cell coverage')
                    self.used.add((r,c))
            self.column+=cs
        if tag=='br' and self.cell is not None:self.cell['text']+=' '
    def handle_data(self,data):
        if self.cell is not None:self.cell['text']+=data
    def handle_endtag(self,tag):
        if tag in ('td','th'):
            if self.cell is None:raise ValueError('Unmatched cell')
            self.cell['text']=' '.join(self.cell['text'].split());self.cells.append(self.cell);self.cell=None
    def result(self):
        if self.cell is not None or not self.cells:raise ValueError('Incomplete table')
        rows=max(r for r,c in self.used)+1;cols=max(c for r,c in self.used)+1
        if len(self.used)!=rows*cols:raise ValueError('Incomplete rectangular topology')
        return rows,cols,self.cells
def convert(page):
    info=page['page_info'];active=[d for d in page['layout_dets'] if not d.get('ignore',False)]
    # This library is not a math/figure OCR engine. Scope metrics to pages
    # with ordered text and HTML tables, not missing formula/mask labels.
    if any(d['category_type'] not in TEXT|{'table','figure'} for d in active):return None
    blocks=[];tables=[];lines=[]
    order=[d for d in active if d['category_type']!='figure']
    if any(not isinstance(d.get('order'),int) for d in order):return None
    if len({d['order'] for d in order})!=len(order):return None
    for d in sorted(order,key=lambda x:x['order']):
        role=d['category_type'];box=bbox(d['poly'])
        if role=='table':
            try:
                parser=TableHTML();parser.feed(d['html']);rows,cols,cells=parser.result()
            except (ValueError,KeyError):return None
            tables.append({'box':box,'rows':rows,'columns':cols,'cells':cells})
            value='\n'.join(' '.join(c['text'] for c in cells if c['row']==r) for r in range(rows))
        else:
            value=d.get('text','')
            if not isinstance(value,str) or not value.strip():return None
        lines.append(value);blocks.append({'box':box,'order':len(blocks),'role':role,'text':value})
    if not blocks:return None
    return {'text':'\n'.join(lines),'layout':{'coordinateSystem':'source-image pixels','blocks':blocks,'tables':tables}}
def select(annotations,per_stratum):
    grouped=defaultdict(list)
    for page in annotations:
        a=page['page_info']['page_attribute']
        if a.get('language')!='english' or 'handwriting' in a.get('special_issue',[]):continue
        v=convert(page)
        if v is None:continue
        # Table/no-table and source type are separate deterministic strata.
        group=(a['data_source'],bool(v['layout']['tables']))
        grouped[group].append((page,v))
    result=[]
    for group,items in sorted(grouped.items()):
        result.extend(sorted(items,key=lambda p:hashlib.sha256(p[0]['page_info']['image_path'].encode()).hexdigest())[:per_stratum])
    return result
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--annotations',type=Path,required=True)
    p.add_argument('--images',type=Path);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--revision',required=True);p.add_argument('--per-stratum',type=int,default=1)
    p.add_argument('--list-only',action='store_true');p.add_argument('--limit',type=int,default=0)
    p.add_argument('--research-only',action='store_true',help='Acknowledge publisher restriction: no commercial use')
    a=p.parse_args()
    if not a.research_only:p.error('OmniDocBench is research-only; explicitly acknowledge terms')
    if not 1<=a.per_stratum<=100 or a.limit<0:p.error('Invalid stratum/limit')
    selected=select(json.loads(a.annotations.read_text()),a.per_stratum)
    if a.limit:selected=selected[:a.limit]
    if a.list_only:
        for page,_ in selected:print(Path(page['page_info']['image_path']).name)
        return
    if a.images is None:p.error('Provide locally provisioned dataset images')
    from PIL import Image
    a.output.mkdir(parents=True,exist_ok=True);cases=[]
    for page,v in selected:
        info=page['page_info'];name=Path(info['image_path']).name;source=a.images/name
        if not source.is_file():raise FileNotFoundError(source)
        with Image.open(source) as im:
            if im.size!=(info['width'],info['height']):raise ValueError('Publisher geometry/image mismatch: '+name)
        dest=a.output/name;shutil.copyfile(source,dest)
        attr=info['page_attribute']
        cases.append({'id':'omni-'+Path(name).stem,'image':name,'sha256':digest(dest),'source_revision':a.revision,
            'source_family':name,'mode':'full-page','dpi':150,'content':'printed','domain':attr['data_source'],'language':'en',
            'rights_basis':'OmniDocBench publisher research-only restriction; do not redistribute','verification':{'status':'publisher-annotated','reviewer':None},**v})
    manifest={'dataset':'OmniDocBench research-only English text/table diagnostic subset','source_revision':a.revision,'annotation_sha256':digest(a.annotations),'cases':cases,
              'selection':'Deterministic per source-type/table-presence; excludes unsupported active formula/mask categories and handwriting; not official metrics'}
    (a.output/'manifest.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
    print('Frozen',len(cases),'research-only pages')
if __name__=='__main__':main()
