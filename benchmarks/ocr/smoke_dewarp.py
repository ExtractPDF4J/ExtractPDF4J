from PIL import Image,ImageDraw,ImageFont
import argparse,subprocess,json,tempfile
from pathlib import Path
parser=argparse.ArgumentParser(description="Paired synthetic curved-page OCR development fixture")
parser.add_argument("--font",default="/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf")
parser.add_argument("command",nargs=argparse.REMAINDER)
args=parser.parse_args()
command=args.command[1:] if args.command[:1]==["--"] else args.command
if not command:parser.error("Supply CLI command after --")
expected={"invoice_number":"SYN-88731","patient_name":"FICTIONAL PERSON","provider":"TEST MEDICAL GROUP","consultation_date":"2026-12-20","receipt_number":"TEST-12345","subtotal":"$50.00","tax":"$7.50","total":"$57.50","amount_paid":"$57.50","account_number":"TEST-123","billing_period":"DECEMBER","invoice_date":"2026-12-20","customer_name":"TEST PERSON"}

# Vary line spacing and use long printed rows: common curved-book-page case, not arbitrary perspective.
with tempfile.TemporaryDirectory() as td:
 p=Path(td)
 im=Image.new('RGB',(1050,800),'white');d=ImageDraw.Draw(im)
 font=ImageFont.truetype(args.font,19)
 rows=[90,134,180,235,275,337,390,451,507,585,655]
 lines=[
 'INVOICE  SYNTHETIC HEALTH SERVICES           DOCUMENT FOR OCR DEVELOPMENT',
 'Invoice Number: SYN-88731                    Reference: DEV-FIXTURE-0001',
 'Patient Name: FICTIONAL PERSON              Provider: TEST MEDICAL GROUP',
 'Consultation Date: 2026-12-20                Receipt Number: TEST-12345',
 '----------------------------------------------------------',
 'Subtotal: $50.00                            Billing Period: DECEMBER',
 'Tax: $7.50                                   Invoice Date: 2026-12-20',
 'Total: $57.50                                Total Paid: $57.50',
 'Account Number: TEST-123                     Customer Name: TEST PERSON',
 'This is a fictional synthetic printed OCR curvature regression document.',
 'THE DOCUMENT CONTAINS NO REAL PERSONAL MEDICAL OR FINANCIAL INFORMATION.']
 for y,line in zip(rows,lines):
  # Fixed width text crosses strips; preserve full row in generated image.
  d.text((15,y),line,fill='black',font=font)
 out=Image.new("RGB",im.size,"white")
 for x in range(im.width):
  t=(x-im.width/2)/(im.width/2);shift=round(38*t*t+5*t)
  out.paste(im.crop((x,0,x+1,im.height)),(x,shift))
 path=p/'curved.png';out.save(path)
 for enabled in [False,True]:
  output=p/('on.json' if enabled else 'off.json')
  cmd=[*command,str(path),'--mode','OCR','--out',str(output),'--dpi','150','--ocr-no-recovery','--ocr-no-artifacts','--ocr','cli']
  if enabled:cmd+=['--ocr-dewarp']
  run=subprocess.run(cmd,capture_output=True,text=True)
  if run.returncode:raise RuntimeError(run.stdout+run.stderr)
  doc=json.loads(output.read_text())
  page=doc["pages"][0]
  fields={f["key"]:f["value"] for f in page["fields"]}
  matched=[key for key,value in expected.items() if fields.get(key)==value]
  print(json.dumps({"dewarp":enabled,"exact":len(matched),"expected":len(expected),"missed":sorted(set(expected)-set(matched)),"independent_accuracy_claim":False}),flush=True)
