"""Local-only test helpers. No external or production load traffic."""
import io
import json
import urllib.request
import urllib.error
import urllib.parse
import uuid
from PIL import Image, ImageDraw, ImageFont

def loopback(url):
    parsed=urllib.parse.urlparse(url)
    if parsed.scheme!="http" or parsed.hostname not in ("127.0.0.1","localhost","::1") or parsed.username or parsed.password:
        raise ValueError("Only an HTTP loopback service is permitted")
    return url.rstrip("/")

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None

def request(url,data=None,headers=None,timeout=150):
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
    req=urllib.request.Request(url,data=data,headers=headers or {})
    try:
        response=opener.open(req,timeout=timeout)
    except urllib.error.HTTPError as error:
        response=error
    with response:
        body=response.read(17*1024*1024)
        return response.status, {k.lower():v for k,v in response.headers.items()},body

def fixture():
    image=Image.new("RGB",(850,490),"white")
    draw=ImageDraw.Draw(image)
    font=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",26)
    for i,line in enumerate(["SYNTHETIC INVOICE","Invoice Number: LOAD-7319","Invoice Date: 2026-12-20","Subtotal: $50.00","GST: $7.50","Total: $57.50"]):
        draw.text((28,24+i*59),line,fill="black",font=font)
    png=io.BytesIO();image.save(png,format="PNG")
    pdf=io.BytesIO();image.save(pdf,format="PDF",resolution=150)
    return png.getvalue(),pdf.getvalue()

def multipart(url,source,filename="fixture.png",key="",**params):
    boundary=uuid.uuid4().hex
    body=[]
    for k,v in {"dpi":"150","format":"json",**params}.items():
        body.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n".encode())
    body.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{filename}\"\r\nContent-Type: application/octet-stream\r\n\r\n".encode()+source+b"\r\n")
    body.append(f"--{boundary}--\r\n".encode())
    headers={"Content-Type":f"multipart/form-data; boundary={boundary}"}
    if key:headers["X-API-Key"]=key
    return request(url,b"".join(body),headers)

def valid_invoice(body):
    doc=json.loads(body)
    values={f["key"]:f["value"] for p in doc["pages"] for f in p["fields"]}
    return values.get("invoice_number")=="LOAD-7319" and values.get("total")=="$57.50"
