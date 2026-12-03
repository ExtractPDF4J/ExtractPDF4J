"""Optional fixture regeneration: pip install reportlab pillow pymupdf.
The two-page text statement is an unchanged repository fixture.
"""
from reportlab.pdfgen import canvas
from PIL import Image,ImageDraw
import fitz,io,pathlib,json
root=pathlib.Path(__file__).resolve().parent/'app'/'samples'
# Dense ruled invoice, multiline descriptions and two pages.
rows=[]
items=['Cloud compute allocation','Document indexing service','Managed database storage','Application monitoring','Archive retrieval requests','Secure transfer gateway','Batch processing capacity','Technical support package','Network egress allocation','Transaction audit storage','Recovery test environment']
c=canvas.Canvas(str(root/'invoice.pdf'),pagesize=(900,660))
xs=[36,100,490,570,700,864]
for page in range(2):
 c.setFillColorRGB(.05,.16,.23);c.setFont('Helvetica-Bold',22);c.drawString(36,617,'NORTHSTAR SYSTEMS | INVOICE')
 c.setFont('Helvetica',10);c.drawString(36,595,f'SYNTHETIC DOCUMENT • Invoice NS-2026-018 • Page {page+1} of 2')
 top=566;rh=43
 c.setFillColorRGB(.85,.94,.92);c.rect(36,top-rh,828,rh,fill=1,stroke=0)
 for i,h in enumerate(['Line','Description','Qty','Unit price','Total']):c.setFillColorRGB(.05,.16,.23);c.setFont('Helvetica-Bold',11);c.drawString(xs[i]+8,top-26,h)
 for n in range(11):
  idx=page*11+n+1;qty=(idx%5)+1;unit=round(12.75+idx*3.2,2);desc=items[n];total=round(qty*unit,2)
  y=top-(n+2)*rh
  if n%2==0:c.setFillColorRGB(.96,.98,.99);c.rect(36,y,828,rh,fill=1,stroke=0)
  c.setFillColorRGB(.05,.16,.23);c.setFont('Helvetica',11)
  vals=[str(idx),desc,str(qty),f'{unit:.2f}',f'{total:.2f}']
  for i,v in enumerate(vals):c.drawString(xs[i]+8,y+26 if i==1 else y+17,v)
  c.setFont('Helvetica',9);c.drawString(xs[1]+8,y+11,f'Service period: {"October" if page==0 else "November"} 2026 / cost centre C{idx:03}')
  rows.append(vals)
 c.setStrokeColorRGB(.3,.4,.48);c.setLineWidth(.7)
 for x in xs:c.line(x,top,x,top-12*rh)
 for j in range(13):c.line(36,top-j*rh,864,top-j*rh)
 c.showPage()
c.save()
# Image-only transaction table: 18 rows, ruled cells, JPEG compression.
buf=io.BytesIO();c=canvas.Canvas(buf,pagesize=(900,650));xs=[25,170,490,615,740,875];top=626;rh=31
headers=['Date','Description','Debit','Credit','Balance']
c.setFillColorRGB(.88,.93,.93);c.rect(25,top-rh,850,rh,fill=1,stroke=0)
for i,h in enumerate(headers):c.setFillColorRGB(.08,.12,.16);c.setFont('Helvetica-Bold',13);c.drawString(xs[i]+8,top-22,h)
balance=25000;ocr=[]
descs=['Salary credit','City council rates','Supermarket groceries','Online order 408-771','Transfer to savings','Monthly internet bill','Insurance premium','Travel reimbursement','Electricity payment','Medical centre visit','Subscription renewal','Mobile phone bill','School activity fee','Customer refund','Parking permit','Water utility bill','Equipment purchase','Interest payment']
for j,desc in enumerate(descs):
 credit=1250.0 if j in [0,7,13,17] else None;debit=None if credit else round(23.5+j*17.25,2);balance=round(balance+(credit or 0)-(debit or 0),2)
 vals=[f'{j+1:02}/10/2026',desc,'-' if debit is None else f'{debit:.2f}','-' if credit is None else f'{credit:.2f}',f'{balance:.2f}'];ocr.append(vals)
 y=top-(j+2)*rh
 if j%2==0:c.setFillColorRGB(.965,.965,.955);c.rect(25,y,850,rh,fill=1,stroke=0)
 c.setFillColorRGB(.08,.12,.16);c.setFont('Helvetica',12)
 for i,v in enumerate(vals):c.drawString(xs[i]+8,y+11,v)
c.setStrokeColorRGB(.6,.64,.64);c.setLineWidth(.45)
for x in xs:c.line(x,top,x,top-19*rh)
for j in range(20):c.line(25,top-j*rh,875,top-j*rh)
c.save();p=fitz.open(stream=buf.getvalue(),filetype='pdf')[0];pix=p.get_pixmap(matrix=fitz.Matrix(2,2));im=Image.frombytes('RGB',(pix.width,pix.height),pix.samples);jpg=io.BytesIO();im.save(jpg,format='JPEG',quality=76)
doc=fitz.open();page=doc.new_page(width=900,height=650);page.insert_image(page.rect,stream=jpg.getvalue());doc.save(root/'scanned.pdf')
(root/'ground-truth.json').write_text(json.dumps({'invoice':rows,'scanned':ocr},indent=2))
print('Created invoice: 22 multiline items / 2 pages; scan: 18 transactions / image-only')
