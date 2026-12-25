#!/usr/bin/env python3
"""Benign local adversarial input/response checks; not a penetration-test certification."""
import argparse
import io
import json
import os
import struct
import zlib
from pypdf import PdfReader,PdfWriter
from probe import fixture,loopback,multipart,request,valid_invoice

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("base_url");p.add_argument("--expect-api-key",action="store_true")
    a=p.parse_args();base=loopback(a.base_url);url=base+"/api/extract/document"
    key=os.environ.get("EXTRACTPDF4J_TEST_API_KEY","")
    png,pdf=fixture();passed=[]
    def check(name,result,codes):
        status,headers,body=result
        assert status in codes,(name,status,body[:200])
        assert headers.get("cache-control")=="no-store",(name,headers)
        assert headers.get("x-content-type-options")=="nosniff",(name,headers)
        assert b"java.lang." not in body and b"StackTrace" not in body
        passed.append(name);print(f"PASS {name}: {status}",flush=True)
        return body
    if a.expect_api_key:
        assert key,"Set EXTRACTPDF4J_TEST_API_KEY in your environment"
        check("missing API key",multipart(url,png),{401})
        check("wrong API key",multipart(url,png,key="incorrect"),{401})
    check("valid image / deceptive filename",multipart(url,png,"fictional.txt",key=key),{200})
    check("unsupported bytes",multipart(url,b"NOT A PDF","fake.pdf",key=key),{422})
    check("malformed PDF",multipart(url,b"%PDF-1.4\ninvalid","bad.pdf",key=key),{422})
    check("invalid DPI",multipart(url,png,key=key,dpi="999999"),{400})
    check("invalid language",multipart(url,png,key=key,language="../../local"),{400})
    check("neural disabled",multipart(url,png,key=key,content="HANDWRITTEN"),{400})
    # Oversized PNG dimensions probed before decode; do not allocate a huge raster.
    def chunk(kind,payload):
        return struct.pack(">I",len(payload))+kind+payload+struct.pack(">I",zlib.crc32(kind+payload)&0xffffffff)
    huge=b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",25000,25000,8,2,0,0,0))+chunk(b"IEND",b"")
    check("oversized raster header",multipart(url,huge,key=key),{422})
    other=PdfWriter();other.add_blank_page(72,72)
    for _ in range(20):other.add_blank_page(72,72)
    buf=io.BytesIO();other.write(buf)
    check("page-count ceiling",multipart(url,buf.getvalue(),"many.pdf",key=key),{422})
    enc=PdfWriter();enc.append(PdfReader(io.BytesIO(pdf)));enc.encrypt("fictional-secret");buf=io.BytesIO();enc.write(buf)
    check("encrypted PDF",multipart(url,buf.getvalue(),"encrypted.pdf",key=key),{422})
    # An inert JavaScript string and an attachment on a fictional sample; no actual attack content.
    writer=PdfWriter();writer.append(PdfReader(io.BytesIO(pdf)))
    # Build a version-independent inert action fixture (pypdf 7 removed add_js).
    from pypdf.generic import DictionaryObject, NameObject, TextStringObject
    writer._root_object[NameObject("/OpenAction")]=DictionaryObject({
        NameObject("/S"):NameObject("/JavaScript"),
        NameObject("/JS"):TextStringObject("/* inert security fixture */")})
    writer.add_attachment("fixture.txt",b"fictional attachment")
    buf=io.BytesIO();writer.write(buf)
    output=check("rasterized searchable PDF",multipart(url,buf.getvalue(),"active.pdf",key=key,format="pdf"),{200})
    reconstructed=PdfReader(io.BytesIO(output));root=reconstructed.trailer["/Root"]
    assert "/OpenAction" not in root and "/AA" not in root and "/AcroForm" not in root and not reconstructed.attachments
    assert "LOAD-7319" in reconstructed.pages[0].extract_text()
    # Verify continued correctness after the rejections.
    output=check("healthy after rejected inputs",multipart(url,png,key=key),{200})
    assert valid_invoice(output)
    print(json.dumps({"status":"passed","checks":passed},indent=2))
if __name__=="__main__":main()
