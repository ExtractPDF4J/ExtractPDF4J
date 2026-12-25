#!/usr/bin/env python3
"""Generate original synthetic layout fixtures; generated labels remain unreviewed."""
from pathlib import Path
import hashlib
import json
from PIL import Image,ImageDraw,ImageFont

root=Path(__file__).resolve().parent/'layout-cases';root.mkdir(exist_ok=True)
font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',30)
image=Image.new('RGB',(1200,1000),'white');draw=ImageDraw.Draw(image)
draw.text((80,50),'EXTRACTION QUALITY TEST',font=font,fill='black')
draw.text((80,105),'Original fictional test data',font=font,fill='black')
xs=[80,240,780,900,1120];ys=[200,290,390,510,610,710]
for y in ys:draw.line((xs[0],y,xs[-1],y),fill='black',width=3)
for x in xs:draw.line((x,ys[0],x,ys[-1] if x in [80,900,1120] else 610),fill='black',width=3)
values=[['Item','Description','Qty','Amount'],['Tea','Green leaf','2','12.50'],['Coffee','Roasted beans\nSingle origin','1','4.00'],['Milk','','3','6.00'],['Total','','','22.50']]
cells=[]
for r,row in enumerate(values):
    for c,text in enumerate(row):
        if r==4 and c in [1,2]:continue
        span=3 if r==4 and c==0 else 1
        box=[xs[c],ys[r],xs[c+span]-xs[c],ys[r+1]-ys[r]]
        if text:draw.multiline_text((xs[c]+14,ys[r]+20),text,font=font,fill='black',spacing=6)
        cells.append({'row':r,'column':c,'rowSpan':1,'columnSpan':span,'text':text,'box':box})
x2=[80,300,520];y2=[790,860,930]
for y in y2:draw.line((x2[0],y,x2[-1],y),fill='black',width=3)
for x in x2:draw.line((x,y2[0],x,y2[-1]),fill='black',width=3)
small=[]
for r,row in enumerate([['Field','Value'],['Color','Blue']]):
    for c,text in enumerate(row):
        draw.text((x2[c]+12,y2[r]+18),text,font=font,fill='black')
        small.append({'row':r,'column':c,'rowSpan':1,'columnSpan':1,'text':text,'box':[x2[c],y2[r],x2[c+1]-x2[c],y2[r+1]-y2[r]]})
tables=[{'box':[80,200,1040,510],'rows':5,'columns':4,'cells':cells},{'box':[80,790,440,140],'rows':2,'columns':2,'cells':small}]


def transform(from_points,to_points):
    a=[]
    for (x,y),(u,v) in zip(from_points,to_points):
        a.extend([[x,y,1,0,0,0,-u*x,-u*y,u],[0,0,0,x,y,1,-v*x,-v*y,v]])
    for c in range(8):
        pivot=max(range(c,8),key=lambda r:abs(a[r][c]));a[c],a[pivot]=a[pivot],a[c]
        scale=a[c][c];a[c]=[v/scale for v in a[c]]
        for r in range(8):
            if r!=c:
                f=a[r][c];a[r]=[v-f*w for v,w in zip(a[r],a[c])]
    return [a[i][8] for i in range(8)]


def map_box(box,m):
    x,y,w,h=box;points=[]
    for px,py in [(x,y),(x+w,y),(x+w,y+h),(x,y+h)]:
        d=m[6]*px+m[7]*py+1;points.append(((m[0]*px+m[1]*py+m[2])/d,(m[3]*px+m[4]*py+m[5])/d))
    left=min(p[0] for p in points);top=min(p[1] for p in points)
    return [left,top,max(p[0] for p in points)-left,max(p[1] for p in points)-top]

corners=[(130,120),(1280,60),(1200,1110),(80,1030)]
plain=[(0,0),(1200,0),(1200,1000),(0,1000)]
forward=transform(plain,corners);inverse=transform(corners,plain)
photo=image.transform((1400,1200),Image.Transform.PERSPECTIVE,inverse,Image.Resampling.BICUBIC,fillcolor=(210,210,210))
# Controlled illumination gradient, not a claim to reproduce real camera noise.
pixels=photo.load()
for y in range(photo.height):
    for x in range(photo.width):
        shade=.72+.28*x/photo.width;pixels[x,y]=tuple(round(v*shade) for v in pixels[x,y])
cases=[]
for name,picture,geometry in [('ruled-clean',image,None),('ruled-perspective-shadow',photo,forward)]:
    path=root/(name+'.png');picture.save(path);picture.save(root/(name+'.pdf'),resolution=150)
    expected=[]
    for table in tables:
        expected.append({**table,'box':map_box(table['box'],geometry) if geometry else table['box'],
            'cells':[{**cell,'box':map_box(cell['box'],geometry) if geometry else cell['box']} for cell in table['cells']]})
    case={'id':name,'image':'layout-cases/'+path.name,'pdf':'layout-cases/'+name+'.pdf','dpi':150,
          'sha256':hashlib.sha256(path.read_bytes()).hexdigest(),'pdf_sha256':hashlib.sha256((root/(name+'.pdf')).read_bytes()).hexdigest(),'input_kind':'image-pdf','mode':'full-page','content':'printed',
          'text':'EXTRACTION QUALITY TEST\nOriginal fictional test data\n'+'\n'.join('\t'.join(row) for row in values)+'\nField Value\nColor Blue',
          'layout':{'coordinateSystem':'source-image pixels','tables':expected},
          'verification':{'status':'unreviewed','reviewer':None},'note':'Original synthetic regression fixture; independently review before accuracy claims.'}
    if geometry:case['document_corners']=corners
    cases.append(case)
columns=Image.new('RGB',(1200,1000),'white');pen=ImageDraw.Draw(columns)
paragraphs=[((80,50),'DOCUMENT READING ORDER VERIFICATION'),
            ((80,200),'Left column starts here.\nRead this paragraph first.\nKeep its lines together.\nThen visit the right column.'),
            ((700,220),'Right column starts here.\nThis paragraph follows the left.\nGeometry determines the order.\nDo not alternate the columns.')]
blocks=[]
for index,(position,text) in enumerate(paragraphs):
    pen.multiline_text(position,text,font=font,fill='black',spacing=20)
    box=pen.multiline_textbbox(position,text,font=font,spacing=20)
    blocks.append({'box':[box[0],box[1],box[2]-box[0],box[3]-box[1]],'order':index})
path=root/'two-column.png';columns.save(path);columns.save(root/'two-column.pdf',resolution=150)
cases.append({'id':'two-column','image':'layout-cases/two-column.png','pdf':'layout-cases/two-column.pdf','dpi':150,
    'sha256':hashlib.sha256(path.read_bytes()).hexdigest(),'pdf_sha256':hashlib.sha256((root/'two-column.pdf').read_bytes()).hexdigest(),
    'input_kind':'image-pdf','mode':'full-page','content':'printed','text':'\n'.join(text for _,text in paragraphs),
    'layout':{'coordinateSystem':'source-image pixels','tables':[],'blocks':blocks},
    'verification':{'status':'unreviewed','reviewer':None},'note':'Synthetic reading-order regression; not independently verified accuracy evidence.'})
(root.parent/'layout-manifest.json').write_text(json.dumps({'dataset':'synthetic-layout-smoke-v1','cases':cases},indent=2)+'\n')
print('Generated three synthetic layout fixtures, including merged cells, perspective/shadow and reading order.')
